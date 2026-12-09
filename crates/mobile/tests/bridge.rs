//! The bridge against the lab server: the same requests the Android app sends, with the finished
//! files compared byte for byte.

use mdm_labserver::{Config, Faults, LabServer, content};
use mdmmobile::bridge::Bridge;
use serde_json::{Value, json};
use std::path::Path;
use std::time::{Duration, Instant};

/// One bridge per process (the engine keeps its states folder once), and the server's runtime.
fn setup() -> &'static (Bridge, tokio::runtime::Runtime) {
    static ONCE: std::sync::OnceLock<(Bridge, tokio::runtime::Runtime)> =
        std::sync::OnceLock::new();
    ONCE.get_or_init(|| {
        let data = tempfile::tempdir().unwrap().keep();
        (
            Bridge::new(data).unwrap(),
            tokio::runtime::Runtime::new().unwrap(),
        )
    })
}

fn server(faults: &str) -> LabServer {
    setup()
        .1
        .block_on(LabServer::start(Config {
            faults: Faults::parse(faults).unwrap(),
            ..Config::default()
        }))
        .unwrap()
}

fn call(request: Value) -> Value {
    serde_json::from_str(&setup().0.call(&request.to_string())).unwrap()
}

fn start(id: &str, url: &str, folder: &Path, extra: Value) {
    let mut request = json!({
        "op": "start", "id": id, "kind": "FILE", "url": url,
        "folder": folder.to_string_lossy(), "connections": 8,
    });
    for (k, v) in extra.as_object().unwrap() {
        request[k] = v.clone();
    }
    assert_eq!(call(request), json!({ "ok": true }));
}

fn wait(id: &str, done: impl Fn(&Value) -> bool) -> Value {
    let until = Instant::now() + Duration::from_secs(90);
    loop {
        let s = call(json!({ "op": "snapshot", "id": id }));
        if done(&s) {
            return s;
        }
        assert!(Instant::now() < until, "timed out, last: {s}");
        std::thread::sleep(Duration::from_millis(20));
    }
}

fn finished(s: &Value) -> bool {
    matches!(s["state"].as_str(), Some("DONE" | "FAILED"))
}

fn verify(s: &Value, seed: u64, size: usize) {
    assert_eq!(s["state"], "DONE", "{s}");
    let got = std::fs::read(s["filePath"].as_str().unwrap()).unwrap();
    let mut want = vec![0; size];
    content::fill(seed, 0, &mut want);
    assert_eq!(got.len(), size);
    assert!(got == want, "the content differs");
}

#[test]
fn small_file() {
    let (s, dir) = (server(""), tempfile::tempdir().unwrap());
    start(
        "small",
        &s.url("/gen/64K/a.bin?seed=1"),
        dir.path(),
        json!({}),
    );
    verify(&wait("small", finished), 1, 64 << 10);
}

#[test]
fn large_file_on_several_connections() {
    let (s, dir) = (server("rate=4M"), tempfile::tempdir().unwrap());
    start(
        "large",
        &s.url("/gen/32M/b.bin?seed=2"),
        dir.path(),
        json!({}),
    );
    let seen = wait("large", |v| {
        v["connections"].as_array().is_some_and(|c| c.len() > 1) || finished(v)
    });
    assert!(seen["connections"].as_array().unwrap().len() > 1, "{seen}");
    verify(&wait("large", finished), 2, 32 << 20);
}

#[test]
fn pause_then_resume_from_the_saved_state() {
    let (s, dir) = (server("rate=1M"), tempfile::tempdir().unwrap());
    let url = s.url("/gen/24M/c.bin?seed=3");
    start("pause", &url, dir.path(), json!({ "connections": 4 }));
    let some = wait("pause", |v| v["downloaded"].as_u64().unwrap_or(0) > 2 << 20);
    call(json!({ "op": "stop", "id": "pause" }));
    wait("pause", |v| v["state"] == "STOPPED");
    let path = some["filePath"].as_str().unwrap().to_owned();
    assert!(
        !Path::new(&path).exists(),
        "an unfinished file must not take the final name"
    );
    start(
        "pause",
        &url,
        dir.path(),
        json!({ "filePath": path, "connections": 4 }),
    );
    verify(&wait("pause", finished), 3, 24 << 20);
}

#[test]
fn a_server_without_ranges_gets_one_connection() {
    let (s, dir) = (server("no_range=true"), tempfile::tempdir().unwrap());
    start(
        "plain",
        &s.url("/gen/4M/d.bin?seed=4"),
        dir.path(),
        json!({}),
    );
    let end = wait("plain", finished);
    verify(&end, 4, 4 << 20);
    assert_ne!(end["resumable"], json!(true));
}

#[test]
fn a_missing_file_fails_for_good() {
    let (s, dir) = (server(""), tempfile::tempdir().unwrap());
    start("missing", &s.url("/nothing/here"), dir.path(), json!({}));
    let end = wait("missing", finished);
    assert_eq!(end["state"], "FAILED");
    assert_eq!(end["retryable"], json!(false), "{end}");
}

#[test]
fn nobody_listening_is_worth_a_retry() {
    let dir = tempfile::tempdir().unwrap();
    start("refused", "http://127.0.0.1:1/x", dir.path(), json!({}));
    let end = wait("refused", finished);
    assert_eq!(end["state"], "FAILED");
    assert_eq!(end["retryable"], json!(true), "{end}");
}

#[test]
fn several_at_once_and_a_checksum() {
    let (s, dir) = (server(""), tempfile::tempdir().unwrap());
    start("one", &s.url("/gen/2M/e.bin?seed=5"), dir.path(), json!({}));
    start("two", &s.url("/gen/2M/f.bin?seed=6"), dir.path(), json!({}));
    start(
        "wrong",
        &s.url("/gen/1M/g.bin?seed=7"),
        dir.path(),
        json!({ "checksum": "md5:00000000000000000000000000000000" }),
    );
    verify(&wait("one", finished), 5, 2 << 20);
    verify(&wait("two", finished), 6, 2 << 20);
    assert_eq!(wait("wrong", finished)["state"], "FAILED");
}

#[test]
fn removing_deletes_the_partial_data() {
    let (s, dir) = (server("rate=1M"), tempfile::tempdir().unwrap());
    start(
        "gone",
        &s.url("/gen/16M/h.bin?seed=8"),
        dir.path(),
        json!({ "connections": 2 }),
    );
    let some = wait("gone", |v| v["downloaded"].as_u64().unwrap_or(0) > 1 << 20);
    let path = some["filePath"].as_str().unwrap();
    call(json!({ "op": "remove", "id": "gone", "kind": "FILE", "filePath": path }));
    assert_eq!(std::fs::read_dir(dir.path()).unwrap().count(), 0);
}

#[test]
fn probing_names_and_sizes_an_address() {
    let s = server("");
    let info =
        call(json!({ "op": "probe", "url": s.url("/gen/3M/named.iso?seed=9"), "connections": 1 }));
    assert_eq!(info["fileName"], "named.iso", "{info}");
    assert_eq!(info["size"], json!(3 << 20));
}

#[test]
fn bad_requests_are_answered_not_crashed() {
    assert!(call(json!({ "op": "start", "id": "../x" }))["error"].is_string());
    assert!(call(json!({ "op": "dance" }))["error"].is_string());
    let bad = serde_json::from_str::<Value>(&setup().0.call("not json")).unwrap();
    assert!(bad["error"].is_string());
}
