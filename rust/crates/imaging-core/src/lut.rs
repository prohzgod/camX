//! Bảng màu 3D: dựng từ công thức, đọc từ tệp `.cube`, và tra màu.

use crate::ImageError;
use crate::color::{
    linear_to_oklab, linear_to_srgb, mix, oklab_to_linear_in_gamut, smoothstep, srgb_to_linear,
};
use crate::looks::{HUES, Recipe, ToneCurve};

const MAX_SIZE: usize = 65;

/// Bảng màu RGB 8-bit, đỏ chạy nhanh nhất rồi tới lục, lam.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Lut {
    size: usize,
    data: Vec<u8>,
}

impl Lut {
    /// Nhận lại dữ liệu từ [`Lut::into_bytes`]. Cỡ bảng suy ra từ độ dài.
    pub fn from_bytes(data: Vec<u8>) -> Result<Self, ImageError> {
        (2..=MAX_SIZE)
            .find(|size| size.pow(3) * 3 == data.len())
            .map(|size| Self { size, data })
            .ok_or(ImageError::InvalidParameter)
    }

    pub fn into_bytes(self) -> Vec<u8> {
        self.data
    }

    pub fn bake(recipe: &Recipe, size: usize) -> Result<Self, ImageError> {
        if !(2..=MAX_SIZE).contains(&size) || !recipe.is_finite() {
            return Err(ImageError::InvalidParameter);
        }
        let level = |index: usize| index as f32 / (size - 1) as f32;
        let mut data = Vec::with_capacity(size.pow(3) * 3);
        for b in 0..size {
            for g in 0..size {
                for r in 0..size {
                    let color = apply_recipe(recipe, [level(r), level(g), level(b)]);
                    data.extend(color.map(|v| (v * 255.0).round() as u8));
                }
            }
        }
        Ok(Self { size, data })
    }

    /// Đọc LUT 3D dạng `.cube`. Giá trị ngoài 0..1 bị kẹp lại.
    pub fn parse_cube(text: &str) -> Result<Self, ImageError> {
        let mut size = 0;
        let mut data = Vec::new();
        for line in text.lines().map(str::trim) {
            let mut words = line.split_ascii_whitespace();
            let Some(first) = words.next() else { continue };
            if first.eq_ignore_ascii_case("LUT_3D_SIZE") {
                size = words.next().and_then(|w| w.parse().ok()).unwrap_or(0);
                if !(2..=MAX_SIZE).contains(&size) {
                    return Err(ImageError::InvalidParameter);
                }
            } else if first.starts_with(|c: char| c.is_ascii_digit() || "+-.".contains(c)) {
                for word in std::iter::once(first).chain(words).take(3) {
                    let value: f32 = word.parse().map_err(|_| ImageError::InvalidParameter)?;
                    if !value.is_finite() {
                        return Err(ImageError::InvalidParameter);
                    }
                    data.push((value.clamp(0.0, 1.0) * 255.0).round() as u8);
                }
            }
        }
        if size == 0 || data.len() != size.pow(3) * 3 {
            return Err(ImageError::InvalidParameter);
        }
        Ok(Self { size, data })
    }

    /// Tra màu bằng nội suy tứ diện: nhanh hơn nội suy 8 góc và giữ màu xám đúng là xám.
    pub(crate) fn lookup(&self, color: [f32; 3]) -> [f32; 3] {
        let last = self.size - 1;
        let mut base = [0usize; 3];
        let mut rest = [0f32; 3];
        for channel in 0..3 {
            let position = color[channel] * last as f32;
            base[channel] = (position as usize).min(last - 1);
            rest[channel] = position - base[channel] as f32;
        }
        let steps = [3, self.size * 3, self.size * self.size * 3];
        let origin: usize = base.iter().zip(steps).map(|(b, step)| b * step).sum();

        // Đi từ góc gốc tới góc đối diện, mỗi bước theo kênh có phần dư lớn nhất còn lại.
        let mut order = [0usize, 1, 2];
        if rest[order[0]] < rest[order[1]] {
            order.swap(0, 1);
        }
        if rest[order[1]] < rest[order[2]] {
            order.swap(1, 2);
        }
        if rest[order[0]] < rest[order[1]] {
            order.swap(0, 1);
        }
        let first = origin + steps[order[0]];
        let second = first + steps[order[1]];
        let third = second + steps[order[2]];
        let weights = [
            1.0 - rest[order[0]],
            rest[order[0]] - rest[order[1]],
            rest[order[1]] - rest[order[2]],
            rest[order[2]],
        ];
        std::array::from_fn(|channel| {
            let at = |index: usize| f32::from(self.data[index + channel]);
            (at(origin) * weights[0]
                + at(first) * weights[1]
                + at(second) * weights[2]
                + at(third) * weights[3])
                / 255.0
        })
    }
}

fn apply_recipe(recipe: &Recipe, color: [f32; 3]) -> [f32; 3] {
    let toned = match recipe.mono {
        Some(weights) => {
            let total: f32 = weights.iter().sum();
            let light: f32 = (0..3).map(|i| srgb_to_linear(color[i]) * weights[i]).sum();
            let gray = linear_to_srgb((light / total).clamp(0.0, 1.0));
            [tone(gray, &recipe.tone); 3]
        }
        None => color.map(|v| tone(v, &recipe.tone)),
    };
    let [mut l, mut a, mut b] = linear_to_oklab(toned.map(srgb_to_linear));
    if recipe.mono.is_some() {
        (a, b) = (0.0, 0.0);
    } else {
        let mut chroma = a.hypot(b);
        if chroma > 1e-4 {
            let mut hue = b.atan2(a).to_degrees().rem_euclid(360.0);
            // Màu gần xám có sắc độ không đáng tin, nên chỉnh nhẹ dần.
            let weight = smoothstep(0.0, 0.05, chroma);
            let saturation =
                recipe.saturation * (1.0 + by_hue(hue, &recipe.hue_saturation) * weight);
            l += by_hue(hue, &recipe.hue_lightness) * weight * (chroma / 0.12).min(1.4);
            hue += by_hue(hue, &recipe.hue_shift) * weight;
            l -= recipe.density * chroma * chroma * 4.0;
            chroma *= saturation.max(0.0);
            (b, a) = hue.to_radians().sin_cos();
            (a, b) = (a * chroma, b * chroma);
        }
    }
    let shadow = (1.0 - l).max(0.0).powf(1.2) * (l * 5.0).clamp(0.0, 1.0) * 1.3;
    let highlight = l.max(0.0).powf(1.5) * (1.0 - l.powi(10) * 0.7);
    for (tints, weight) in [
        (&recipe.shadow_tints, shadow),
        (&recipe.highlight_tints, highlight),
    ] {
        for tint in tints {
            let (sin, cos) = tint.hue.to_radians().sin_cos();
            a += cos * tint.amount * weight;
            b += sin * tint.amount * weight;
        }
    }
    oklab_to_linear_in_gamut([l.clamp(0.0, 1.0), a, b])
        .map(|v| linear_to_srgb(v.max(0.0)).clamp(0.0, 1.0))
}

fn tone(x: f32, curve: &ToneCurve) -> f32 {
    let x = x.powf((-2.2 * curve.midtones).exp2());
    let contrast = mix(
        curve.shadow_contrast,
        curve.highlight_contrast,
        smoothstep(0.2, 0.8, x),
    );
    let x = (x + contrast * 1.7 * x * (1.0 - x) * (2.0 * x - 1.0)).clamp(0.0, 1.0);
    curve.black + (curve.white - curve.black) * x
}

/// Nội suy giá trị của 8 dải màu tại một sắc độ bất kỳ.
fn by_hue(hue: f32, values: &[f32; 8]) -> f32 {
    let hue = if hue < HUES[0] { hue + 360.0 } else { hue };
    for index in 0..8 {
        let next = (index + 1) % 8;
        let end = if next == 0 {
            HUES[0] + 360.0
        } else {
            HUES[next]
        };
        if hue < end {
            return mix(
                values[index],
                values[next],
                smoothstep(HUES[index], end, hue),
            );
        }
    }
    values[0]
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::looks::{LOOKS, Tweaks};

    fn neutral(size: usize) -> Lut {
        Lut::bake(&Recipe::neutral(), size).unwrap()
    }

    #[test]
    fn neutral_recipe_changes_nothing() {
        let lut = neutral(33);
        for color in [
            [0.0, 0.0, 0.0],
            [1.0, 1.0, 1.0],
            [0.3, 0.7, 0.2],
            [0.9, 0.1, 0.6],
        ] {
            for (before, after) in color.iter().zip(lut.lookup(color)) {
                assert!((before - after).abs() < 1.5 / 255.0, "{color:?}");
            }
        }
    }

    #[test]
    fn every_look_bakes_and_gray_ramps_never_go_backwards() {
        for look in LOOKS {
            let lut = Lut::bake(&look.recipe(&Tweaks::default()), 17).unwrap();
            let mut previous = -1.0;
            for step in 0..=64 {
                let v = step as f32 / 64.0;
                let light = crate::color::luma(lut.lookup([v; 3]));
                assert!(light >= previous - 1.5 / 255.0, "{} at {v}", look.id);
                previous = light;
            }
        }
    }

    #[test]
    fn bytes_round_trip_and_bad_lengths_are_rejected() {
        let lut = neutral(5);
        assert_eq!(Lut::from_bytes(lut.clone().into_bytes()).unwrap(), lut);
        assert!(Lut::from_bytes(vec![0; 100]).is_err());
        assert!(Lut::from_bytes(Vec::new()).is_err());
    }

    #[test]
    fn reads_cube_files_and_rejects_broken_ones() {
        let body = "0 0 0\n1 0 0\n0 1 0\n1 1 0\n0 0 1\n1 0 1\n0 1 1\n1 1 1\n";
        let lut = Lut::parse_cube(&format!("# note\nTITLE \"x\"\nLUT_3D_SIZE 2\n{body}")).unwrap();
        for (before, after) in [0.25f32, 0.5, 0.75]
            .iter()
            .zip(lut.lookup([0.25, 0.5, 0.75]))
        {
            assert!((before - after).abs() < 1e-5);
        }
        for text in [
            String::new(),
            "LUT_3D_SIZE 2\n0 0 0\n".into(),
            format!("LUT_3D_SIZE 999\n{body}"),
            format!("LUT_3D_SIZE 2\n{}", body.replacen('1', "nan", 1)),
            format!("LUT_1D_SIZE 8\n{body}"),
        ] {
            assert!(Lut::parse_cube(&text).is_err(), "{text}");
        }
    }
}
