use std::panic::{AssertUnwindSafe, catch_unwind};
use std::slice;

use imaging_core::{ImageError, RgbaImageMut, adjust_exposure};
use jni::JNIEnv;
use jni::objects::{JClass, JObject};
use jni::sys::{jfloat, jint};
use ndk::bitmap::{Bitmap, BitmapFormat};

// Giữ khớp với ImagingException.kt.
const OK: jint = 0;
const ERR_UNSUPPORTED_BITMAP: jint = 1;
const ERR_INVALID_LAYOUT: jint = 2;
const ERR_INVALID_PARAMETER: jint = 3;
const ERR_PANIC: jint = 4;

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_alfred_camx_imaging_NativeImaging_adjustExposure(
    env: JNIEnv<'_>,
    _class: JClass<'_>,
    bitmap: JObject<'_>,
    ev: jfloat,
) -> jint {
    // SAFETY: JVM cấp `env` và `bitmap` hợp lệ trong suốt lời gọi, và kiểu Bitmap được
    // chữ ký Kotlin đảm bảo.
    let bitmap = unsafe { Bitmap::from_jni(env.get_raw(), bitmap.as_raw()) };
    run(|| with_pixels(&bitmap, |image| adjust_exposure(image, ev)))
}

/// Panic đi qua ranh giới JNI sẽ làm app văng, nên phải đổi thành mã lỗi tại đây.
fn run(operation: impl FnOnce() -> Result<(), jint>) -> jint {
    match catch_unwind(AssertUnwindSafe(operation)) {
        Ok(Ok(())) => OK,
        Ok(Err(code)) => code,
        Err(_) => ERR_PANIC,
    }
}

fn with_pixels(
    bitmap: &Bitmap,
    operation: impl FnOnce(&mut RgbaImageMut<'_>) -> Result<(), ImageError>,
) -> Result<(), jint> {
    let info = bitmap.info().map_err(|_| ERR_UNSUPPORTED_BITMAP)?;
    if info.format() != BitmapFormat::RGBA_8888 {
        return Err(ERR_UNSUPPORTED_BITMAP);
    }
    let (width, height, stride) = (
        info.width() as usize,
        info.height() as usize,
        info.stride() as usize,
    );
    let length = stride.checked_mul(height).ok_or(ERR_INVALID_LAYOUT)?;

    let pixels = LockedPixels::lock(bitmap)?;
    // SAFETY: Bitmap đang khóa nên vùng nhớ `stride * height` byte còn hiệu lực cho tới khi
    // `pixels` bị drop. Phía Kotlin không được dùng Bitmap này song song ở luồng khác.
    let data = unsafe { slice::from_raw_parts_mut(pixels.address, length) };
    let mut image =
        RgbaImageMut::new(data, width, height, stride).map_err(|error| error_code(&error))?;
    operation(&mut image).map_err(|error| error_code(&error))
}

fn error_code(error: &ImageError) -> jint {
    match error {
        ImageError::InvalidLayout => ERR_INVALID_LAYOUT,
        ImageError::InvalidParameter => ERR_INVALID_PARAMETER,
    }
}

/// Mở khóa Bitmap khi ra khỏi scope, kể cả khi có panic.
struct LockedPixels<'a> {
    bitmap: &'a Bitmap,
    address: *mut u8,
}

impl<'a> LockedPixels<'a> {
    fn lock(bitmap: &'a Bitmap) -> Result<Self, jint> {
        let address = bitmap
            .lock_pixels()
            .map_err(|_| ERR_UNSUPPORTED_BITMAP)?
            .cast::<u8>();
        if address.is_null() {
            return Err(ERR_UNSUPPORTED_BITMAP);
        }
        Ok(Self { bitmap, address })
    }
}

impl Drop for LockedPixels<'_> {
    fn drop(&mut self) {
        let _ = self.bitmap.unlock_pixels();
    }
}
