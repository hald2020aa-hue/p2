//! The Android app's one door into the engines: JSON requests in, JSON answers out.
//! `bridge` is plain Rust (tested on the build machine); `android` is the JNI shell around it.

pub mod bridge;

#[cfg(target_os = "android")]
mod android;
