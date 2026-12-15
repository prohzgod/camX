//! Cầu nối JNI mỏng giữa `com.alfred.camx.imaging.NativeImaging` và `imaging-core`.

#[cfg(target_os = "android")]
mod android;
