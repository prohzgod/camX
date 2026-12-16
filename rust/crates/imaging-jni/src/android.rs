use std::panic::{AssertUnwindSafe, catch_unwind};
use std::slice;

use imaging_core::{
    Adjustments, Crop, Geometry, ImageError, LensFilter, Look, LookStyle, Lut, RgbaImage,
    RgbaImageMut, Tweaks, render,
};
use jni::JNIEnv;
use jni::objects::{JByteArray, JClass, JFloatArray, JObject, JString};
use jni::sys::{jbyteArray, jfloatArray, jint};
use ndk::bitmap::{Bitmap, BitmapFormat};

// Giữ khớp với ImagingException.kt.
const OK: jint = 0;
const ERR_UNSUPPORTED_BITMAP: jint = 1;
const ERR_INVALID_LAYOUT: jint = 2;
const ERR_INVALID_PARAMETER: jint = 3;
const ERR_PANIC: jint = 4;

/// Trả về LUT của một bộ lọc, hoặc null nếu tham số sai.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_alfred_camx_imaging_NativeImaging_bakeLook(
    mut env: JNIEnv<'_>,
    _class: JClass<'_>,
    id: JString<'_>,
    tweaks: JFloatArray<'_>,
    size: jint,
) -> jbyteArray {
    bytes_or_null(&mut env, |env| {
        let recipe = find_look(env, &id)?.recipe(&read_tweaks(env, &tweaks)?);
        let size = usize::try_from(size).map_err(|_| ERR_INVALID_PARAMETER)?;
        let lut = Lut::bake(&recipe, size).map_err(|error| error_code(&error))?;
        Ok(lut.into_bytes())
    })
}

/// Trả về `[lượng hạt, cỡ hạt, quầng sáng]` của một bộ lọc, hoặc null nếu tham số sai.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_alfred_camx_imaging_NativeImaging_lookTexture(
    mut env: JNIEnv<'_>,
    _class: JClass<'_>,
    id: JString<'_>,
    tweaks: JFloatArray<'_>,
) -> jfloatArray {
    let result = guarded(|| {
        let recipe = find_look(&mut env, &id)?.recipe(&read_tweaks(&env, &tweaks)?);
        let texture = [recipe.grain, recipe.grain_size, recipe.halation];
        let array = env.new_float_array(3).map_err(|_| ERR_INVALID_PARAMETER)?;
        env.set_float_array_region(&array, 0, &texture)
            .map_err(|_| ERR_INVALID_PARAMETER)?;
        Ok(array.into_raw())
    });
    result.unwrap_or(std::ptr::null_mut())
}

/// Đọc tệp `.cube`, trả về LUT, hoặc null nếu tệp không hợp lệ.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_alfred_camx_imaging_NativeImaging_parseCube(
    mut env: JNIEnv<'_>,
    _class: JClass<'_>,
    file: JByteArray<'_>,
) -> jbyteArray {
    bytes_or_null(&mut env, |env| {
        let bytes = env
            .convert_byte_array(&file)
            .map_err(|_| ERR_INVALID_PARAMETER)?;
        let lut = Lut::parse_cube(&String::from_utf8_lossy(&bytes))
            .map_err(|error| error_code(&error))?;
        Ok(lut.into_bytes())
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_alfred_camx_imaging_NativeImaging_render(
    env: JNIEnv<'_>,
    _class: JClass<'_>,
    source: JObject<'_>,
    target: JObject<'_>,
    geometry: JFloatArray<'_>,
    adjustments: JFloatArray<'_>,
    lut: JByteArray<'_>,
    style: JFloatArray<'_>,
) -> jint {
    // Panic đi qua ranh giới JNI sẽ làm app văng, nên phải đổi thành mã lỗi tại đây.
    let result = guarded(|| {
        // Một Bitmap không thể vừa đọc vừa ghi.
        if env.is_same_object(&source, &target).unwrap_or(true) {
            return Err(ERR_INVALID_PARAMETER);
        }
        let geometry = read_geometry(&env, &geometry)?;
        let adjustments = read_adjustments(&env, &adjustments)?;
        let lut = if lut.is_null() {
            None
        } else {
            let bytes = env
                .convert_byte_array(&lut)
                .map_err(|_| ERR_INVALID_PARAMETER)?;
            Some(Lut::from_bytes(bytes).map_err(|error| error_code(&error))?)
        };
        let [amount, grain, grain_size, halation] = read_floats(&env, &style)?;
        let style = LookStyle {
            lut: lut.as_ref(),
            amount,
            grain,
            grain_size,
            halation,
        };

        // SAFETY: JVM cấp `env`, `source` và `target` hợp lệ trong suốt lời gọi, và kiểu Bitmap
        // được chữ ký Kotlin đảm bảo.
        let (source, target) = unsafe {
            (
                Bitmap::from_jni(env.get_raw(), source.as_raw()),
                Bitmap::from_jni(env.get_raw(), target.as_raw()),
            )
        };
        let source = LockedPixels::lock(&source)?;
        let target = LockedPixels::lock(&target)?;
        // SAFETY: hai Bitmap khác nhau và đang khóa, nên mỗi vùng nhớ `length` byte còn hiệu lực cho
        // tới khi bị drop. Phía Kotlin không được đụng vào chúng ở luồng khác trong lúc này.
        let (read, write) = unsafe {
            (
                slice::from_raw_parts(source.address, source.length),
                slice::from_raw_parts_mut(target.address, target.length),
            )
        };
        let image = RgbaImage::new(read, source.width, source.height, source.stride)
            .map_err(|error| error_code(&error))?;
        let mut out = RgbaImageMut::new(write, target.width, target.height, target.stride)
            .map_err(|error| error_code(&error))?;
        render(&image, &mut out, &geometry, &adjustments, &style)
            .map_err(|error| error_code(&error))
    });
    result.map_or_else(|code| code, |()| OK)
}

fn guarded<T>(operation: impl FnOnce() -> Result<T, jint>) -> Result<T, jint> {
    catch_unwind(AssertUnwindSafe(operation)).unwrap_or(Err(ERR_PANIC))
}

fn bytes_or_null<'a>(
    env: &mut JNIEnv<'a>,
    operation: impl FnOnce(&mut JNIEnv<'a>) -> Result<Vec<u8>, jint>,
) -> jbyteArray {
    let result = guarded(|| {
        let bytes = operation(env)?;
        env.byte_array_from_slice(&bytes)
            .map_err(|_| ERR_INVALID_PARAMETER)
    });
    result.map_or(std::ptr::null_mut(), |array| array.into_raw())
}

fn find_look(env: &mut JNIEnv<'_>, id: &JString<'_>) -> Result<&'static Look, jint> {
    let id: String = env
        .get_string(id)
        .map_err(|_| ERR_INVALID_PARAMETER)?
        .into();
    Look::find(&id).ok_or(ERR_INVALID_PARAMETER)
}

fn read_floats<const N: usize>(
    env: &JNIEnv<'_>,
    array: &JFloatArray<'_>,
) -> Result<[f32; N], jint> {
    let mut values = [0.0; N];
    let length = env
        .get_array_length(array)
        .map_err(|_| ERR_INVALID_PARAMETER)?;
    if usize::try_from(length) != Ok(N) {
        return Err(ERR_INVALID_PARAMETER);
    }
    env.get_float_array_region(array, 0, &mut values)
        .map_err(|_| ERR_INVALID_PARAMETER)?;
    Ok(values)
}

/// Thứ tự khớp với `LookTweaks.toFloats` trong Kotlin. NaN nghĩa là giữ theo bộ lọc.
fn read_tweaks(env: &JNIEnv<'_>, array: &JFloatArray<'_>) -> Result<Tweaks, jint> {
    let values = read_floats::<36>(env, array)?;
    let own = |value: f32| (!value.is_nan()).then_some(value);
    let band = |start: usize| std::array::from_fn(|i| values[start + i]);
    Ok(Tweaks {
        contrast: values[0],
        midtones: values[1],
        fade: values[2],
        saturation: values[3],
        shadow_hue: values[4],
        shadow_tint: values[5],
        highlight_hue: values[6],
        highlight_tint: values[7],
        lens_filter: LensFilter::from_index(values[8] as usize).ok_or(ERR_INVALID_PARAMETER)?,
        grain: own(values[9]),
        grain_size: own(values[10]),
        halation: own(values[11]),
        hue_shift: band(12),
        hue_saturation: band(20),
        hue_lightness: band(28),
    })
}

/// Thứ tự khớp với `Geometry.toFloats` trong Kotlin.
fn read_geometry(env: &JNIEnv<'_>, array: &JFloatArray<'_>) -> Result<Geometry, jint> {
    let [turns, flip_h, flip_v, angle, x, y, width, height] = read_floats(env, array)?;
    Ok(Geometry {
        quarter_turns: turns as u32,
        flip_horizontal: flip_h != 0.0,
        flip_vertical: flip_v != 0.0,
        angle,
        crop: Crop {
            x,
            y,
            width,
            height,
        },
    })
}

/// Thứ tự khớp với `Adjustments.toFloats` trong Kotlin.
fn read_adjustments(env: &JNIEnv<'_>, array: &JFloatArray<'_>) -> Result<Adjustments, jint> {
    let values = read_floats::<12>(env, array)?;
    Ok(Adjustments {
        brightness: values[0],
        contrast: values[1],
        highlights: values[2],
        shadows: values[3],
        warmth: values[4],
        tint: values[5],
        saturation: values[6],
        vibrance: values[7],
        sharpness: values[8],
        clarity: values[9],
        grain: values[10],
        vignette: values[11],
    })
}

fn error_code(error: &ImageError) -> jint {
    match error {
        ImageError::InvalidLayout => ERR_INVALID_LAYOUT,
        ImageError::InvalidParameter => ERR_INVALID_PARAMETER,
    }
}

/// Vùng nhớ của một Bitmap, tự mở khóa khi ra khỏi scope, kể cả khi có panic.
struct LockedPixels<'a> {
    bitmap: &'a Bitmap,
    address: *mut u8,
    width: usize,
    height: usize,
    stride: usize,
    length: usize,
}

impl<'a> LockedPixels<'a> {
    fn lock(bitmap: &'a Bitmap) -> Result<Self, jint> {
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
        let address = bitmap
            .lock_pixels()
            .map_err(|_| ERR_UNSUPPORTED_BITMAP)?
            .cast::<u8>();
        if address.is_null() {
            return Err(ERR_UNSUPPORTED_BITMAP);
        }
        Ok(Self {
            bitmap,
            address,
            width,
            height,
            stride,
            length,
        })
    }
}

impl Drop for LockedPixels<'_> {
    fn drop(&mut self) {
        let _ = self.bitmap.unlock_pixels();
    }
}
