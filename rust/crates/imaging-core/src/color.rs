//! Đổi qua lại giữa sRGB, ánh sáng tuyến tính và OKLab.

pub(crate) fn srgb_to_linear(value: f32) -> f32 {
    if value <= 0.04045 {
        value / 12.92
    } else {
        ((value + 0.055) / 1.055).powf(2.4)
    }
}

pub(crate) fn linear_to_srgb(value: f32) -> f32 {
    if value <= 0.003_130_8 {
        value * 12.92
    } else {
        1.055 * value.powf(1.0 / 2.4) - 0.055
    }
}

pub(crate) fn luma([r, g, b]: [f32; 3]) -> f32 {
    0.2126 * r + 0.7152 * g + 0.0722 * b
}

pub(crate) fn smoothstep(from: f32, to: f32, x: f32) -> f32 {
    let t = ((x - from) / (to - from)).clamp(0.0, 1.0);
    t * t * (3.0 - 2.0 * t)
}

pub(crate) fn mix(a: f32, b: f32, t: f32) -> f32 {
    a + (b - a) * t
}

/// sRGB tuyến tính sang OKLab.
pub(crate) fn linear_to_oklab([r, g, b]: [f32; 3]) -> [f32; 3] {
    let l = (0.412_221_46 * r + 0.536_332_55 * g + 0.051_445_995 * b).cbrt();
    let m = (0.211_903_5 * r + 0.680_699_5 * g + 0.107_396_96 * b).cbrt();
    let s = (0.088_302_46 * r + 0.281_718_85 * g + 0.629_978_7 * b).cbrt();
    [
        0.210_454_26 * l + 0.793_617_8 * m - 0.004_072_047 * s,
        1.977_998_5 * l - 2.428_592_2 * m + 0.450_593_7 * s,
        0.025_904_037 * l + 0.782_771_77 * m - 0.808_675_77 * s,
    ]
}

fn oklab_to_linear([l, a, b]: [f32; 3]) -> [f32; 3] {
    let x = (l + 0.396_337_78 * a + 0.215_803_76 * b).powi(3);
    let y = (l - 0.105_561_346 * a - 0.063_854_17 * b).powi(3);
    let z = (l - 0.089_484_18 * a - 1.291_485_5 * b).powi(3);
    [
        4.076_741_7 * x - 3.307_711_6 * y + 0.230_969_94 * z,
        -1.268_438 * x + 2.609_757_4 * y - 0.341_319_38 * z,
        -0.004_196_086_3 * x - 0.703_418_6 * y + 1.707_614_7 * z,
    ]
}

/// OKLab sang sRGB tuyến tính. Màu nằm ngoài sRGB được bớt bão hòa, giữ nguyên sắc độ.
pub(crate) fn oklab_to_linear_in_gamut([l, a, b]: [f32; 3]) -> [f32; 3] {
    let fits = |color: &[f32; 3]| color.iter().all(|v| (-0.0005..1.0005).contains(v));
    let color = oklab_to_linear([l, a, b]);
    if fits(&color) {
        return color;
    }
    let (mut low, mut high) = (0.0f32, 1.0f32);
    for _ in 0..7 {
        let scale = (low + high) / 2.0;
        if fits(&oklab_to_linear([l, a * scale, b * scale])) {
            low = scale;
        } else {
            high = scale;
        }
    }
    oklab_to_linear([l, a * low, b * low])
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn oklab_round_trip_keeps_the_color() {
        for color in [
            [0.0, 0.0, 0.0],
            [1.0, 1.0, 1.0],
            [0.2, 0.5, 0.05],
            [0.9, 0.1, 0.4],
        ] {
            let back = oklab_to_linear_in_gamut(linear_to_oklab(color));
            for (before, after) in color.iter().zip(back) {
                assert!((before - after).abs() < 1e-3, "{color:?} -> {back:?}");
            }
        }
    }

    #[test]
    fn colors_outside_srgb_lose_saturation_instead_of_clipping() {
        let color = oklab_to_linear_in_gamut([0.6, 0.4, 0.2]);
        assert!(
            color.iter().all(|v| (-0.001..1.001).contains(v)),
            "{color:?}"
        );
    }
}
