use crate::{BYTES_PER_PIXEL, ImageError, RgbaImageMut};

/// Tăng hoặc giảm sáng theo EV. +1 EV gấp đôi lượng sáng, tính trong không gian tuyến tính.
///
/// Giả định ảnh đục (alpha = 255), đúng với mọi ảnh chụp từ camera. Kênh alpha giữ nguyên.
pub fn adjust_exposure(image: &mut RgbaImageMut<'_>, ev: f32) -> Result<(), ImageError> {
    if !ev.is_finite() {
        return Err(ImageError::InvalidParameter);
    }
    if ev == 0.0 {
        return Ok(());
    }
    let table = exposure_table(ev);
    for row in image.rows_mut() {
        for pixel in row.chunks_exact_mut(BYTES_PER_PIXEL) {
            for channel in &mut pixel[..3] {
                *channel = table[usize::from(*channel)];
            }
        }
    }
    Ok(())
}

fn exposure_table(ev: f32) -> [u8; 256] {
    let gain = ev.exp2();
    std::array::from_fn(|value| {
        let linear = srgb_to_linear(value as f32 / 255.0) * gain;
        (linear_to_srgb(linear.min(1.0)) * 255.0).round() as u8
    })
}

fn srgb_to_linear(value: f32) -> f32 {
    if value <= 0.04045 {
        value / 12.92
    } else {
        ((value + 0.055) / 1.055).powf(2.4)
    }
}

fn linear_to_srgb(value: f32) -> f32 {
    if value <= 0.003_130_8 {
        value * 12.92
    } else {
        1.055 * value.powf(1.0 / 2.4) - 0.055
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn exposed(pixels: &[u8], ev: f32) -> Vec<u8> {
        let mut data = pixels.to_vec();
        let width = data.len() / BYTES_PER_PIXEL;
        let stride = data.len();
        let mut image = RgbaImageMut::new(&mut data, width, 1, stride).unwrap();
        adjust_exposure(&mut image, ev).unwrap();
        data
    }

    #[test]
    fn one_stop_doubles_linear_light() {
        // sRGB 100 là 0,1274 tuyến tính; gấp đôi thành 0,2549, tức sRGB 138.
        assert_eq!(exposed(&[100, 0, 255, 255], 1.0), [138, 0, 255, 255]);
    }

    #[test]
    fn near_zero_ev_is_identity_for_every_value() {
        let pixels: Vec<u8> = (0..=255u8).flat_map(|v| [v, v, v, 255]).collect();
        assert_eq!(exposed(&pixels, 0.0), pixels);
        assert_eq!(exposed(&pixels, 1e-6), pixels);
    }

    #[test]
    fn alpha_and_row_padding_are_untouched() {
        let mut data = [50, 50, 50, 7, 9, 9, 9, 9, 50, 50, 50, 7, 9, 9, 9, 9];
        let mut image = RgbaImageMut::new(&mut data, 1, 2, 8).unwrap();
        adjust_exposure(&mut image, 2.0).unwrap();
        for row in data.chunks_exact(8) {
            assert!(row[0] > 50);
            assert_eq!(row[3], 7);
            assert_eq!(row[4..], [9; 4]);
        }
    }

    #[test]
    fn rejects_non_finite_ev() {
        let mut data = [0u8; 4];
        let mut image = RgbaImageMut::new(&mut data, 1, 1, 4).unwrap();
        for ev in [f32::NAN, f32::INFINITY] {
            assert_eq!(
                adjust_exposure(&mut image, ev),
                Err(ImageError::InvalidParameter)
            );
        }
    }
}
