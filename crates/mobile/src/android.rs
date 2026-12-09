//! `io.github.hald2020aa.mdm.NativeEngine`'s two native methods.

use crate::bridge::Bridge;
use jni::objects::{JClass, JObject, JString};
use std::path::PathBuf;
use std::sync::OnceLock;

static BRIDGE: OnceLock<Bridge> = OnceLock::new();

fn text(env: &mut jni::Env, s: &JString) -> jni::errors::Result<String> {
    if s.is_null() {
        return Ok(String::new());
    }
    s.try_to_string(env)
}

/// Once per process: Android's certificate checks for HTTPS, and the folders for resume states
/// and torrent data. Answers "" or why it failed.
#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_hald2020aa_mdm_NativeEngine_nativeInit<'local>(
    mut env: jni::EnvUnowned<'local>,
    _class: JClass<'local>,
    context: JObject<'local>,
    data_dir: JString<'local>,
) -> JString<'local> {
    env.with_env(|env| -> jni::errors::Result<JString<'local>> {
        let dir = PathBuf::from(text(env, &data_dir)?);
        if let Err(e) = rustls_platform_verifier::android::init_with_env(env, context) {
            return env.new_string(format!("certificate checks: {e}"));
        }
        if BRIDGE.get().is_none() {
            match Bridge::new(dir) {
                Ok(bridge) => {
                    let _ = BRIDGE.set(bridge);
                }
                Err(e) => return env.new_string(e),
            }
        }
        env.new_string("")
    })
    .resolve::<jni::errors::ThrowRuntimeExAndDefault>()
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_hald2020aa_mdm_NativeEngine_nativeCall<'local>(
    mut env: jni::EnvUnowned<'local>,
    _class: JClass<'local>,
    request: JString<'local>,
) -> JString<'local> {
    env.with_env(|env| -> jni::errors::Result<JString<'local>> {
        let request = text(env, &request)?;
        let answer = match BRIDGE.get() {
            Some(bridge) => bridge.call(&request),
            None => r#"{"error":"the engine is not started"}"#.to_owned(),
        };
        env.new_string(answer)
    })
    .resolve::<jni::errors::ThrowRuntimeExAndDefault>()
}
