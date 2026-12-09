//! Keeps the running downloads and answers the app's requests:
//! start, stop, remove, snapshot, limit, globalLimit, probe.

use mdm_engine::download::{ConnStatus, State};
use mdm_engine::hosts::HostLimits;
use mdm_engine::limiter::Limiter;
use mdm_engine::verify::Hash;
use mdm_engine::{Destination, Download, Error, NetKind, Options, Proxy, Request};
use mdm_torrent::{Config, Phase, Source, Torrents};
use reqwest::header::{HeaderMap, HeaderName, HeaderValue};
use serde_json::{Value, json};
use std::collections::HashMap;
use std::path::{Path, PathBuf};
use std::sync::{Arc, Mutex};
use std::time::Duration;
use url::Url;

/// How long a magnet's file list may take to arrive from peers.
const METADATA_WAIT: Duration = Duration::from_secs(180);
/// How long a stopped download may take to finish writing before it is removed.
const SETTLE: Duration = Duration::from_secs(10);

#[derive(Default)]
struct TorrentState {
    hash: Option<String>,
    path: Option<PathBuf>,
    error: Option<String>,
}

struct TorrentJob {
    state: Arc<Mutex<TorrentState>>,
    task: tokio::task::JoinHandle<()>,
}

enum Job {
    File(Download),
    Torrent(TorrentJob),
}

pub struct Bridge {
    runtime: tokio::runtime::Runtime,
    torrent_dir: PathBuf,
    global: Arc<Limiter>,
    global_rate: Mutex<Option<u64>>,
    hosts: Arc<HostLimits>,
    jobs: Mutex<HashMap<String, Job>>,
    torrents: Arc<tokio::sync::OnceCell<Torrents>>,
}

fn field<'a>(v: &'a Value, key: &str) -> &'a str {
    v.get(key).and_then(Value::as_str).unwrap_or("")
}

fn number(v: &Value, key: &str) -> u64 {
    v.get(key).and_then(Value::as_u64).unwrap_or(0)
}

fn rate(bps: u64) -> Option<u64> {
    (bps > 0).then_some(bps)
}

fn headers_of(v: &Value) -> Result<HeaderMap, String> {
    let mut map = HeaderMap::new();
    if let Some(object) = v.get("headers").and_then(Value::as_object) {
        for (name, value) in object {
            let name = HeaderName::from_bytes(name.as_bytes())
                .map_err(|_| format!("bad header name: {name}"))?;
            let value = HeaderValue::from_str(value.as_str().unwrap_or(""))
                .map_err(|_| format!("bad value for header {name}"))?;
            map.insert(name, value);
        }
    }
    Ok(map)
}

/// A job's id is used in file names: letters, digits and dashes only.
fn id_of(v: &Value) -> Result<String, String> {
    let id = field(v, "id");
    let fine = !id.is_empty() && id.chars().all(|c| c.is_ascii_alphanumeric() || c == '-');
    fine.then(|| id.to_owned())
        .ok_or_else(|| "bad id".to_owned())
}

/// Whether a failure may pass by itself, so the app's retry is worth it.
fn retryable(e: &Error) -> bool {
    match e {
        Error::Http(h) => h.is_connect() || h.is_timeout() || h.is_request() || h.is_body(),
        Error::Net { kind, .. } => *kind != NetKind::Tls,
        Error::ShortBody | Error::Throttled(..) => true,
        Error::Status(s) => s.is_server_error() || matches!(s.as_u16(), 408 | 429),
        Error::FtpReply { code, .. } => matches!(code, 421 | 425 | 426 | 450 | 451),
        _ => false,
    }
}

impl Bridge {
    pub fn new(data_dir: PathBuf) -> Result<Bridge, String> {
        // Android's shared storage can't replace a file atomically, so resume states live in the
        // app's own storage (mdm_engine::state::keep_states_in). Once per process.
        let states = data_dir.join("states");
        if mdm_engine::state::states_dir().is_none() {
            mdm_engine::state::keep_states_in(states).map_err(|e| e.to_string())?;
        }
        let torrent_dir = data_dir.join("torrents");
        std::fs::create_dir_all(&torrent_dir).map_err(|e| e.to_string())?;
        Ok(Bridge {
            runtime: tokio::runtime::Builder::new_multi_thread()
                .enable_all()
                .build()
                .map_err(|e| e.to_string())?,
            torrent_dir,
            global: Arc::new(Limiter::new(None)),
            global_rate: Mutex::new(None),
            hosts: Arc::default(),
            jobs: Mutex::new(HashMap::new()),
            torrents: Arc::new(tokio::sync::OnceCell::new()),
        })
    }

    /// Must not be called from inside the bridge's own runtime.
    pub fn call(&self, request: &str) -> String {
        let answer = serde_json::from_str::<Value>(request)
            .map_err(|e| e.to_string())
            .and_then(|v| match field(&v, "op") {
                "start" => self.start(&v),
                "stop" => self.stop(&v),
                "remove" => self.remove(&v),
                "snapshot" => self.snapshot(&v),
                "limit" => self.limit(&v),
                "globalLimit" => self.global_limit(&v),
                "probe" => self.probe(&v),
                other => Err(format!("unknown request: {other}")),
            });
        match answer {
            Ok(v) => v.to_string(),
            Err(e) => json!({ "error": e }).to_string(),
        }
    }

    fn options(&self, v: &Value) -> Result<Options, String> {
        let mut o = Options {
            max_connections: number(v, "connections").clamp(1, 32) as u32,
            speed_limit: rate(number(v, "speedLimit")),
            global: Some(self.global.clone()),
            host_limits: Some(self.hosts.clone()),
            ..Options::default()
        };
        let timeout = number(v, "connectTimeout");
        if timeout > 0 {
            o.connect_timeout = Duration::from_secs(timeout);
        }
        let agent = field(v, "userAgent");
        if !agent.is_empty() {
            o.speak_as(agent.to_owned());
        }
        let checksum = field(v, "checksum");
        if !checksum.is_empty() {
            o.checksum = Some(Hash::parse(checksum).ok_or("the checksum is not valid")?);
        }
        let proxy = field(v, "proxy");
        if !proxy.is_empty() {
            let mut url = Url::parse(proxy).map_err(|e| format!("proxy: {e}"))?;
            let login = (!url.username().is_empty()).then(|| {
                (
                    url.username().to_owned(),
                    url.password().unwrap_or("").to_owned(),
                )
            });
            let _ = url.set_username("");
            let _ = url.set_password(None);
            o.proxy = Proxy::Manual {
                url: url.to_string().trim_end_matches('/').to_owned(),
                login,
                http: true,
                https: true,
            };
        }
        Ok(o)
    }

    fn start(&self, v: &Value) -> Result<Value, String> {
        let id = id_of(v)?;
        let _inside = self.runtime.enter();
        let job = if field(v, "kind") == "TORRENT" {
            self.start_torrent(&id, v)?
        } else {
            self.start_file(v)?
        };
        let old = self.jobs.lock().unwrap().insert(id, job);
        if let Some(Job::File(old)) = old {
            old.cancel();
        }
        Ok(json!({ "ok": true }))
    }

    fn start_file(&self, v: &Value) -> Result<Job, String> {
        let url = Url::parse(field(v, "url")).map_err(|e| format!("bad address: {e}"))?;
        if !mdm_engine::supported(&url) {
            return Err("this kind of address is not supported".to_owned());
        }
        let headers = headers_of(v)?;
        let options = self.options(v)?;
        let folder = PathBuf::from(field(v, "folder"));
        std::fs::create_dir_all(&folder).map_err(|e| format!("{}: {e}", folder.display()))?;
        let known = field(v, "filePath");
        let download = if !known.is_empty() {
            let dest = PathBuf::from(known);
            let state = mdm_engine::state::state_path(&dest);
            let request = Request {
                url,
                headers,
                dest: Destination::File(dest),
            };
            Download::resume_or_start(state, request, options, None, number(v, "downloaded"))
        } else {
            let name = field(v, "fileName");
            let named = v.get("userNamed").and_then(Value::as_bool).unwrap_or(false);
            let dest = if named && !name.is_empty() {
                Destination::Free(folder.join(mdm_engine::naming::sanitize(name)))
            } else {
                Destination::Dir(folder)
            };
            Download::start(Request { url, headers, dest }, options)
        };
        Ok(Job::File(download))
    }

    fn torrent_config(&self) -> Config {
        let mut config = Config::new(self.torrent_dir.join("session"));
        config.require_authorization = false;
        // Both need multicast, which Android only gives with extra permissions.
        config.upnp = false;
        config.lsd = false;
        config
    }

    fn start_torrent(&self, id: &str, v: &Value) -> Result<Job, String> {
        let state = Arc::new(Mutex::new(TorrentState::default()));
        let shared = state.clone();
        let cell = self.torrents.clone();
        let config = self.torrent_config();
        let limit = *self.global_rate.lock().unwrap();
        let own_limit = rate(number(v, "speedLimit"));
        let source = field(v, "url").to_owned();
        let folder = PathBuf::from(field(v, "folder"));
        std::fs::create_dir_all(&folder).map_err(|e| format!("{}: {e}", folder.display()))?;
        let base = self.torrent_dir.join(id);
        let task = self.runtime.spawn(async move {
            let result = run_torrent(&cell, config, &source, &folder, &base, &shared).await;
            match (result, cell.get()) {
                (Ok(hash), Some(session)) => {
                    session.set_download_limit(limit);
                    let _ = session.set_torrent_limits(&hash, own_limit, None);
                }
                (Err(e), _) => shared.lock().unwrap().error = Some(e),
                _ => {}
            }
        });
        Ok(Job::Torrent(TorrentJob { state, task }))
    }

    fn stop(&self, v: &Value) -> Result<Value, String> {
        let id = id_of(v)?;
        let jobs = self.jobs.lock().unwrap();
        match jobs.get(&id) {
            // The job stays: a new start waits for it to finish writing.
            Some(Job::File(download)) => download.cancel(),
            Some(Job::Torrent(job)) => {
                job.task.abort();
                let hash = job.state.lock().unwrap().hash.clone();
                if let (Some(session), Some(hash)) = (self.torrents.get(), hash) {
                    let _ = self.runtime.block_on(async {
                        tokio::time::timeout(SETTLE, session.pause(&hash)).await
                    });
                }
            }
            None => {}
        }
        Ok(json!({ "ok": true }))
    }

    fn remove(&self, v: &Value) -> Result<Value, String> {
        let id = id_of(v)?;
        let delete_file = v
            .get("deleteFile")
            .and_then(Value::as_bool)
            .unwrap_or(false);
        let completed = v.get("completed").and_then(Value::as_bool).unwrap_or(false);
        let job = self.jobs.lock().unwrap().remove(&id);
        if field(v, "kind") == "TORRENT" {
            if let Some(Job::Torrent(job)) = job {
                job.task.abort();
            }
            return self.remove_torrent(&id, delete_file || !completed);
        }
        if let Some(Job::File(download)) = job {
            download.cancel();
            let _ = self
                .runtime
                .block_on(async { tokio::time::timeout(SETTLE, download.wait()).await });
        }
        let known = field(v, "filePath");
        if !known.is_empty() {
            let dest = Path::new(known);
            let _ = std::fs::remove_file(mdm_engine::state::state_path(dest));
            let _ = std::fs::remove_file(mdm_engine::naming::part_path(dest));
            // The file at the destination is this download's only once it has completed.
            if delete_file && completed {
                let _ = std::fs::remove_file(dest);
            }
        }
        Ok(json!({ "ok": true }))
    }

    fn remove_torrent(&self, id: &str, delete_files: bool) -> Result<Value, String> {
        let base = self.torrent_dir.join(id);
        let hash = std::fs::read_to_string(base.with_extension("hash")).ok();
        if let Some(hash) = hash {
            let config = self.torrent_config();
            self.runtime.block_on(async {
                let session = session(&self.torrents, config).await?;
                if session.has(&hash) {
                    session
                        .remove(&hash, delete_files)
                        .await
                        .map_err(|e| e.to_string())?;
                }
                Ok::<_, String>(())
            })?;
        }
        for extension in ["hash", "torrent"] {
            let _ = std::fs::remove_file(base.with_extension(extension));
        }
        Ok(json!({ "ok": true }))
    }

    fn snapshot(&self, v: &Value) -> Result<Value, String> {
        let id = id_of(v)?;
        let jobs = self.jobs.lock().unwrap();
        match jobs.get(&id) {
            Some(Job::File(download)) => Ok(file_snapshot(download)),
            Some(Job::Torrent(job)) => Ok(self.torrent_snapshot(job)),
            None => Ok(json!({ "state": "STOPPED" })),
        }
    }

    fn torrent_snapshot(&self, job: &TorrentJob) -> Value {
        let state = job.state.lock().unwrap();
        if let Some(error) = &state.error {
            return json!({ "state": "FAILED", "error": error, "retryable": true });
        }
        let (Some(session), Some(hash)) = (self.torrents.get(), &state.hash) else {
            return json!({ "state": "STARTING" });
        };
        let path = state
            .path
            .as_ref()
            .map(|p| p.to_string_lossy().into_owned());
        match session.stats(hash) {
            Err(e) => json!({ "state": "FAILED", "error": e.to_string() }),
            Ok(stats) => {
                let name = match stats.phase {
                    Phase::Checking => "VERIFYING",
                    Phase::Downloading => "DOWNLOADING",
                    Phase::Finished => "DONE",
                    Phase::Paused => "STARTING",
                    Phase::Error => "FAILED",
                };
                if stats.phase == Phase::Finished {
                    // The app doesn't seed in the background.
                    let cell = self.torrents.clone();
                    let hash = hash.clone();
                    self.runtime.spawn(async move {
                        if let Some(session) = cell.get() {
                            let _ = session.pause(&hash).await;
                        }
                    });
                }
                json!({
                    "state": name,
                    "size": stats.total,
                    "downloaded": stats.done,
                    "filePath": path,
                    "resumable": true,
                    "peers": stats.peers_live,
                    "error": stats.error,
                })
            }
        }
    }

    fn limit(&self, v: &Value) -> Result<Value, String> {
        let id = id_of(v)?;
        let limit = rate(number(v, "bps"));
        match self.jobs.lock().unwrap().get(&id) {
            Some(Job::File(download)) => download.set_speed_limit(limit),
            Some(Job::Torrent(job)) => {
                let hash = job.state.lock().unwrap().hash.clone();
                if let (Some(session), Some(hash)) = (self.torrents.get(), hash) {
                    let _inside = self.runtime.enter();
                    session
                        .set_torrent_limits(&hash, limit, None)
                        .map_err(|e| e.to_string())?;
                }
            }
            None => {}
        }
        Ok(json!({ "ok": true }))
    }

    /// File downloads share one limiter; torrents share their session's. Each of the two groups
    /// is held to the limit.
    fn global_limit(&self, v: &Value) -> Result<Value, String> {
        let limit = rate(number(v, "bps"));
        self.global.set(limit);
        *self.global_rate.lock().unwrap() = limit;
        if let Some(session) = self.torrents.get() {
            let _inside = self.runtime.enter();
            session.set_download_limit(limit);
        }
        Ok(json!({ "ok": true }))
    }

    /// The name and size of what an address holds, before it is added. Blocks until answered.
    fn probe(&self, v: &Value) -> Result<Value, String> {
        let url = Url::parse(field(v, "url")).map_err(|e| format!("bad address: {e}"))?;
        let headers = headers_of(v)?;
        let options = self.options(v)?;
        let info = self
            .runtime
            .block_on(mdm_engine::probe(url, headers, &options))
            .map_err(|e| e.to_string())?;
        Ok(json!({
            "fileName": info.file_name,
            "size": info.size,
            "webPage": info.web_page,
        }))
    }
}

fn file_snapshot(download: &Download) -> Value {
    let s = download.snapshot();
    let state = match s.state {
        State::Probing => "STARTING",
        State::Downloading => "DOWNLOADING",
        State::Verifying | State::Merging | State::Completing => "VERIFYING",
        State::Stopping => "STOPPING",
        State::Done => "DONE",
        State::Failed => "FAILED",
        State::Cancelled => "STOPPED",
    };
    let segments: Vec<Value> = s
        .segments
        .iter()
        .map(|g| json!([g.start, g.cursor, g.end]))
        .collect();
    let connections: Vec<Value> = s
        .connections
        .iter()
        .map(|c| {
            let status = match c.status {
                ConnStatus::Connecting => "CONNECTING",
                ConnStatus::Receiving => "RECEIVING",
                ConnStatus::Retrying(_) => "RETRYING",
                ConnStatus::Finished | ConnStatus::Retired { .. } => "FINISHED",
                ConnStatus::Failed(_) => "FAILED",
            };
            json!({ "id": c.id, "downloaded": c.downloaded, "speed": c.speed, "state": status })
        })
        .collect();
    json!({
        "state": state,
        "size": s.size,
        "downloaded": s.downloaded,
        "filePath": s.file.as_ref().map(|p| p.to_string_lossy().into_owned()),
        "resumable": s.resumable,
        "segments": segments,
        "connections": connections,
        "error": s.error,
        "retryable": s.failure.as_ref().is_some_and(retryable),
        "warning": s.checksum_warning.map(|a| format!("{} differs from the server's", a.name())),
    })
}

/// The torrent session, started on first use. Torrents it restores by itself are paused: the
/// app's queue decides what runs.
async fn session(
    cell: &tokio::sync::OnceCell<Torrents>,
    config: Config,
) -> Result<&Torrents, String> {
    cell.get_or_try_init(|| async {
        let session = Torrents::start(config).await.map_err(|e| e.to_string())?;
        for hash in session.hashes() {
            let _ = session.pause(&hash).await;
        }
        Ok(session)
    })
    .await
}

/// Adds the torrent, or resumes it when the session still has it. `base` is where this job's
/// .torrent and info hash are kept.
async fn run_torrent(
    cell: &tokio::sync::OnceCell<Torrents>,
    config: Config,
    source: &str,
    folder: &Path,
    base: &Path,
    state: &Mutex<TorrentState>,
) -> Result<String, String> {
    let session = session(cell, config).await?;
    let hash_file = base.with_extension("hash");
    let torrent_file = base.with_extension("torrent");
    let torrent = std::fs::read(&torrent_file).ok();
    let (meta, bytes) = match torrent {
        Some(bytes) => (None, bytes),
        None => {
            let from = match Source::magnet(source) {
                Some(magnet) => magnet,
                None => Source::File(
                    mdm_torrent::read_file(Path::new(source)).map_err(|e| e.to_string())?,
                ),
            };
            let meta = session
                .metadata(&from, METADATA_WAIT, None)
                .await
                .map_err(|e| e.to_string())?;
            std::fs::write(&torrent_file, &meta.torrent).map_err(|e| e.to_string())?;
            let bytes = meta.torrent.clone();
            (Some(meta), bytes)
        }
    };
    // Where its files are: kept beside the hash for the next start.
    let path_file = base.with_extension("path");
    let (output, shown) = match &meta {
        Some(meta) => {
            let output = meta.folder_in(folder);
            let files: Vec<_> = meta.files.iter().filter(|f| !f.padding).collect();
            let shown = match files.as_slice() {
                [only] => output.join(&only.path),
                _ => output.clone(),
            };
            let both = format!("{}\n{}", output.display(), shown.display());
            std::fs::write(&path_file, both).map_err(|e| e.to_string())?;
            (output, shown)
        }
        None => {
            let kept = std::fs::read_to_string(&path_file).map_err(|e| e.to_string())?;
            let mut lines = kept.lines().map(PathBuf::from);
            match (lines.next(), lines.next()) {
                (Some(output), Some(shown)) => (output, shown),
                _ => return Err("the torrent's folder is not known".to_owned()),
            }
        }
    };
    let known = std::fs::read_to_string(&hash_file)
        .ok()
        .filter(|h| session.has(h));
    let hash = match known {
        Some(hash) => {
            session.resume(&hash).await.map_err(|e| e.to_string())?;
            hash
        }
        None => {
            let peers = meta.map(|m| m.peers).unwrap_or_default();
            let hash = session
                .add(&bytes, &output, None, peers, false)
                .await
                .map_err(|e| e.to_string())?;
            std::fs::write(&hash_file, &hash).map_err(|e| e.to_string())?;
            hash
        }
    };
    let mut s = state.lock().unwrap();
    s.hash = Some(hash.clone());
    s.path = Some(shown);
    Ok(hash)
}
