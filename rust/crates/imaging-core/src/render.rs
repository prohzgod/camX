//! Dựng ảnh đã chỉnh. Xem trước và xuất ảnh dùng chung hàm này, nên hai bên giống nhau.

use std::sync::Mutex;
use std::thread;

use crate::color::{linear_to_srgb, luma, mix, smoothstep, srgb_to_linear};
use crate::geometry::{Geometry, SourceMap};
use crate::lut::Lut;
use crate::{BYTES_PER_PIXEL, ImageError, RgbaImage, RgbaImageMut};

/// Số hàng mỗi luồng nhận một lượt. Chia nhỏ để nhân chậm không bắt cả ảnh phải chờ.
const BAND_ROWS: usize = 32;

/// Cạnh dài của bản thu nhỏ dùng để làm nhòe.
const BLUR_SIZE: f32 = 200.0;

/// Các thanh chỉnh, 0 là giữ nguyên. Đa số trong khoảng -1..1.
#[derive(Debug, Clone, Copy, Default, PartialEq)]
pub struct Adjustments {
    /// 1 là tăng 2 EV.
    pub brightness: f32,
    pub contrast: f32,
    pub highlights: f32,
    pub shadows: f32,
    /// Dương là ấm hơn.
    pub warmth: f32,
    /// Dương là ngả hồng, âm là ngả lục.
    pub tint: f32,
    pub saturation: f32,
    /// Như bão hòa nhưng chủ yếu tác động lên màu còn nhạt.
    pub vibrance: f32,
    pub clarity: f32,
    pub sharpness: f32,
    pub grain: f32,
    pub vignette: f32,
}

#[derive(Debug, Clone, Copy, Default)]
pub struct LookStyle<'a> {
    pub lut: Option<&'a Lut>,
    /// Độ đậm của bộ lọc, 0..1.
    pub amount: f32,
    pub grain: f32,
    pub grain_size: f32,
    pub halation: f32,
}

impl Adjustments {
    fn is_finite(&self) -> bool {
        [
            self.brightness,
            self.contrast,
            self.highlights,
            self.shadows,
            self.warmth,
            self.tint,
            self.saturation,
            self.vibrance,
            self.clarity,
            self.sharpness,
            self.grain,
            self.vignette,
        ]
        .iter()
        .all(|v| v.is_finite())
    }
}

/// Dựng `source` vào `target`. Cỡ ảnh xuất do `target` quyết định.
pub fn render(
    source: &RgbaImage<'_>,
    target: &mut RgbaImageMut<'_>,
    geometry: &Geometry,
    adjust: &Adjustments,
    look: &LookStyle<'_>,
) -> Result<(), ImageError> {
    let finite = [look.amount, look.grain, look.grain_size, look.halation]
        .iter()
        .all(|v| v.is_finite());
    if !finite || !adjust.is_finite() || look.grain_size < 0.0 {
        return Err(ImageError::InvalidParameter);
    }
    let width = target.row_bytes / BYTES_PER_PIXEL;
    let height = target.height;
    let sampler = Sampler {
        source,
        map: geometry.source_map(source.width(), source.height)?,
        light: light_tables(adjust),
    };
    let long_side = width.max(height) as f32;
    let stage = Stage {
        soft: needs_soft_map(adjust).then(|| SoftMap::new(&sampler, width, height, 3.5, luma)),
        glow: (look.halation * look.amount > 0.0).then(|| {
            SoftMap::new(&sampler, width, height, 2.4, |c| {
                smoothstep(0.8, 1.0, luma(c))
            })
        }),
        shadow_lift: Curve::new(|zone| adjust.shadows * 1.1 * (1.0 - zone).powf(2.6)),
        highlight_gain: Curve::new(|zone| adjust.highlights * 0.42 * zone.powf(2.2)),
        // Bán kính làm nét theo cỡ ảnh, để ảnh xuất trông giống ảnh xem trước.
        reach: if adjust.sharpness > 0.0 {
            (long_side / 1500.0).round().max(1.0) as usize
        } else {
            0
        },
        grain: (adjust.grain + look.grain * look.amount).min(1.4),
        grain_scale: 760.0 / look.grain_size.max(0.1) / width.min(height) as f32,
        sampler,
        adjust,
        look,
        width,
        height,
    };

    let stride = target.stride;
    let bands = Mutex::new(target.data.chunks_mut(stride * BAND_ROWS).enumerate());
    let threads = thread::available_parallelism()
        .map_or(2, usize::from)
        .min(8);
    thread::scope(|scope| {
        for _ in 0..threads {
            scope.spawn(|| {
                let mut rows = Vec::new();
                loop {
                    // Tách riêng để khóa được nhả trước khi xử lý.
                    let next = bands.lock().map(|mut bands| bands.next());
                    let Ok(Some((index, band))) = next else { break };
                    let first = index * BAND_ROWS;
                    let count = BAND_ROWS.min(height.saturating_sub(first));
                    stage.render_band(band, stride, first, count, &mut rows);
                }
            });
        }
    });
    Ok(())
}

fn needs_soft_map(adjust: &Adjustments) -> bool {
    [adjust.clarity, adjust.shadows, adjust.highlights]
        .iter()
        .any(|v| *v != 0.0)
}

/// Một điểm ảnh đã phơi sáng, kèm độ sáng để khỏi tính lại khi làm nét.
#[derive(Clone, Copy)]
struct Sample {
    color: [f32; 3],
    light: f32,
}

struct Stage<'a> {
    sampler: Sampler<'a>,
    adjust: &'a Adjustments,
    look: &'a LookStyle<'a>,
    soft: Option<SoftMap>,
    glow: Option<SoftMap>,
    shadow_lift: Curve,
    highlight_gain: Curve,
    reach: usize,
    grain: f32,
    grain_scale: f32,
    width: usize,
    height: usize,
}

impl Stage<'_> {
    fn render_band(
        &self,
        band: &mut [u8],
        stride: usize,
        first: usize,
        count: usize,
        rows: &mut Vec<Sample>,
    ) {
        // Làm nét cần cả hàng trên và hàng dưới, nên lấy dư ra hai đầu.
        let top = first.saturating_sub(self.reach);
        let bottom = (first + count + self.reach).min(self.height);
        rows.clear();
        for y in top..bottom {
            self.sampler.sample_row(y, self.width, self.height, rows);
        }
        for (offset, out) in band.chunks_mut(stride).take(count).enumerate() {
            let y = first + offset;
            let v = (y as f32 + 0.5) / self.height as f32;
            let soft = self.soft.as_ref().map(|map| map.row(v));
            let glow = self.glow.as_ref().map(|map| map.row(v));
            for (x, pixel) in out[..self.width * BYTES_PER_PIXEL]
                .chunks_exact_mut(BYTES_PER_PIXEL)
                .enumerate()
            {
                let u = (x as f32 + 0.5) / self.width as f32;
                let sample = rows[(y - top) * self.width + x];
                let mut color = sample.color;
                if self.reach > 0 {
                    color = self.sharpen(sample, rows, x, y, top, bottom);
                }
                let soft = soft.as_ref().map(|row| row.at(u));
                let glow = glow.as_ref().map_or(0.0, |row| row.at(u));
                let color = self.finish(color, soft, glow, x, y);
                for (byte, value) in pixel.iter_mut().zip(color) {
                    *byte = (value.clamp(0.0, 1.0) * 255.0 + 0.5) as u8;
                }
                pixel[3] = 255;
            }
        }
    }

    fn sharpen(
        &self,
        sample: Sample,
        rows: &[Sample],
        x: usize,
        y: usize,
        top: usize,
        bottom: usize,
    ) -> [f32; 3] {
        let columns = [
            x.saturating_sub(self.reach),
            x,
            (x + self.reach).min(self.width - 1),
        ];
        let lines = [
            y.saturating_sub(self.reach).max(top),
            y,
            (y + self.reach).min(bottom - 1),
        ];
        let center = sample.light;
        let mut around = -center;
        for line in lines {
            for column in columns {
                around += rows[(line - top) * self.width + column].light;
            }
        }
        // Chặn bớt để cạnh tương phản mạnh không bị viền sáng.
        let edge = ((center - around / 8.0) * self.adjust.sharpness * 2.2).clamp(-0.18, 0.18);
        sample.color.map(|v| v + edge)
    }

    fn finish(
        &self,
        mut color: [f32; 3],
        soft: Option<f32>,
        glow: f32,
        x: usize,
        y: usize,
    ) -> [f32; 3] {
        let adjust = self.adjust;
        if let Some(soft) = soft {
            let light = luma(color);
            let local =
                (light - soft) * adjust.clarity * 0.75 * (1.0 - (2.0 * light - 1.0).powi(2));
            let zone = mix(light, soft, 0.65).clamp(0.0, 1.0);
            let lift = self.shadow_lift.at(zone) * smoothstep(0.0, 0.06, light + 0.02);
            let gain = 1.0 + lift + self.highlight_gain.at(zone);
            color = color.map(|v| (v + local) * gain);
        }
        color = color.map(|v| {
            let v = v.clamp(0.0, 1.0);
            v + adjust.contrast * 0.9 * v * (1.0 - v) * (2.0 * v - 1.0)
        });
        if adjust.saturation != 0.0 || adjust.vibrance != 0.0 {
            let light = luma(color);
            let spread =
                color[0].max(color[1]).max(color[2]) - color[0].min(color[1]).min(color[2]);
            let amount = 1.0 + adjust.saturation + adjust.vibrance * (1.0 - spread).powi(2);
            color = color.map(|v| mix(light, v, amount).clamp(0.0, 1.0));
        }
        if let Some(lut) = self.look.lut {
            let styled = lut.lookup(color);
            color = std::array::from_fn(|i| mix(color[i], styled[i], self.look.amount));
        }
        if glow > 0.0 {
            // Quầng nằm quanh đèn, còn lõi đèn vẫn trắng.
            let core = 1.0 - 0.75 * smoothstep(0.85, 1.0, luma(color));
            let strength = glow * self.look.halation * self.look.amount * core;
            for (value, tint) in color.iter_mut().zip([0.95, 0.24, 0.1]) {
                *value = 1.0 - (1.0 - *value) * (1.0 - strength * tint);
            }
        }
        if adjust.vignette != 0.0 {
            let half = [self.width as f32 / 2.0, self.height as f32 / 2.0];
            let distance = ((x as f32 + 0.5 - half[0]) / half[0].max(half[1]))
                .hypot((y as f32 + 0.5 - half[1]) / half[0].max(half[1]));
            let shade = 1.0 - adjust.vignette * 0.85 * smoothstep(0.25, 1.25, distance);
            color = color.map(|v| v * shade);
        }
        if self.grain > 0.0 {
            let (gx, gy) = (x as f32 * self.grain_scale, y as f32 * self.grain_scale);
            let noise = value_noise(gx, gy) * 0.6
                + value_noise(gx * 2.03 + 17.0, gy * 2.03 + 17.0) * 0.4
                - 0.5;
            // Hạt phim rõ nhất ở vùng xám, mờ dần về trắng và đen.
            let visible = 0.35 + 0.65 * (1.0 - (2.0 * luma(color) - 1.0).abs());
            let amount = noise * self.grain * 0.34 * visible;
            color = color.map(|v| v + amount);
        }
        color
    }
}

struct Sampler<'a> {
    source: &'a RgbaImage<'a>,
    map: SourceMap,
    light: [LightTable; 3],
}

impl Sampler<'_> {
    /// Nội suy hai chiều. Ra ngoài ảnh thì lấy điểm ở mép.
    fn sample(&self, u: f32, v: f32) -> [f32; 3] {
        let at = |axis: usize| {
            self.map.origin[axis] + u * self.map.across[axis] + v * self.map.down[axis]
        };
        let locate = |position: f32, size: usize| {
            let position = (position * size as f32 - 0.5).clamp(0.0, (size - 1) as f32);
            let low = position as usize;
            (low, (low + 1).min(size - 1), position - low as f32)
        };
        let (x0, x1, fx) = locate(at(0), self.source.width());
        let (y0, y1, fy) = locate(at(1), self.source.height);
        let (top, bottom) = (self.source.row(y0), self.source.row(y1));
        std::array::from_fn(|channel| {
            let value = |row: &[u8], x: usize| f32::from(row[x * BYTES_PER_PIXEL + channel]);
            let upper = mix(value(top, x0), value(top, x1), fx);
            let lower = mix(value(bottom, x0), value(bottom, x1), fx);
            self.light[channel].apply(mix(upper, lower, fy) / 255.0)
        })
    }

    fn sample_row(&self, y: usize, width: usize, height: usize, out: &mut Vec<Sample>) {
        let with_light = |color| Sample {
            color,
            light: luma(color),
        };
        if self.is_one_to_one(width, height) {
            // Ảnh không cắt, không xoay: mỗi điểm lấy đúng một điểm gốc, khỏi nội suy.
            out.extend(
                self.source
                    .row(y)
                    .chunks_exact(BYTES_PER_PIXEL)
                    .map(|pixel| {
                        with_light(std::array::from_fn(|channel| {
                            self.light[channel].apply(f32::from(pixel[channel]) / 255.0)
                        }))
                    }),
            );
            return;
        }
        let v = (y as f32 + 0.5) / height as f32;
        out.extend((0..width).map(|x| with_light(self.sample((x as f32 + 0.5) / width as f32, v))));
    }

    fn is_one_to_one(&self, width: usize, height: usize) -> bool {
        let close = |a: [f32; 2], b: [f32; 2]| a.iter().zip(b).all(|(a, b)| (a - b).abs() < 1e-6);
        (self.source.width(), self.source.height) == (width, height)
            && close(self.map.origin, [0.0, 0.0])
            && close(self.map.across, [1.0, 0.0])
            && close(self.map.down, [0.0, 1.0])
    }
}

/// Hàm trên đoạn 0..1 được tính sẵn, vì hàm mũ quá chậm để chạy trên từng điểm ảnh.
struct Curve(Vec<f32>);

impl Curve {
    const STEPS: usize = 1024;

    fn new(function: impl Fn(f32) -> f32) -> Self {
        // Thêm một ô ở cuối để nội suy tại 1,0 không vượt mảng.
        let entry = |index: usize| function(index.min(Self::STEPS) as f32 / Self::STEPS as f32);
        Self((0..=Self::STEPS + 1).map(entry).collect())
    }

    fn at(&self, value: f32) -> f32 {
        let position = value * Self::STEPS as f32;
        let index = position as usize;
        mix(self.0[index], self.0[index + 1], position - index as f32)
    }
}

/// Phơi sáng và cân bằng trắng của một kênh. `None` là không đổi.
struct LightTable(Option<Curve>);

impl LightTable {
    fn new(gain: f32) -> Self {
        Self(((gain - 1.0).abs() > 1e-6).then(|| {
            Curve::new(|value| {
                let light = srgb_to_linear(value);
                linear_to_srgb(if gain > 1.0 {
                    // Tăng sáng theo kiểu phim: vùng sáng tiến dần tới trắng chứ không cháy cụt.
                    1.0 - (1.0 - light).max(0.0).powf(gain)
                } else {
                    light * gain
                })
            })
        }))
    }

    fn apply(&self, value: f32) -> f32 {
        self.0.as_ref().map_or(value, |curve| curve.at(value))
    }
}

fn light_tables(adjust: &Adjustments) -> [LightTable; 3] {
    let balance = [
        1.0 + adjust.warmth * 0.28 + adjust.tint * 0.1,
        1.0 - adjust.tint * 0.16,
        1.0 - adjust.warmth * 0.34 + adjust.tint * 0.1,
    ];
    // Chia cho độ sáng chung để đổi nhiệt màu không làm ảnh sáng hay tối đi.
    let exposure = (adjust.brightness * 2.0).exp2() / luma(balance);
    balance.map(|gain| LightTable::new((gain * exposure).max(0.0)))
}

/// Bản đồ một kênh đã làm nhòe, nhỏ hơn ảnh nhiều lần.
struct SoftMap {
    width: usize,
    height: usize,
    values: Vec<f32>,
}

struct SoftRow<'a> {
    upper: &'a [f32],
    lower: &'a [f32],
    blend: f32,
}

impl SoftMap {
    /// `sigma` là độ nhòe, tính theo ô của bản đồ.
    fn new(
        sampler: &Sampler<'_>,
        width: usize,
        height: usize,
        sigma: f32,
        value: impl Fn([f32; 3]) -> f32,
    ) -> Self {
        let scale = BLUR_SIZE / width.max(height) as f32;
        let small = |size: usize| ((size as f32 * scale).round() as usize).max(8);
        let (small_width, small_height) = (small(width), small(height));
        // Mỗi ô lấy trung bình vài điểm: đủ mịn mà không phải quét hết ảnh lớn.
        let samples = ((1.0 / scale / 3.0).ceil() as usize).clamp(1, 4);
        let inside = |cell: usize, sub: usize, size: usize| {
            (cell as f32 + (sub as f32 + 0.5) / samples as f32) / size as f32
        };
        let mut values = Vec::with_capacity(small_width * small_height);
        for y in 0..small_height {
            for x in 0..small_width {
                let mut sum = 0.0;
                for sy in 0..samples {
                    for sx in 0..samples {
                        let (u, v) = (inside(x, sx, small_width), inside(y, sy, small_height));
                        sum += value(sampler.sample(u, v));
                    }
                }
                values.push(sum / (samples * samples) as f32);
            }
        }
        // Làm nhòe theo hàng, lật bảng, làm lần nữa rồi lật lại.
        let across = blur_and_transpose(&values, small_width, sigma);
        let values = blur_and_transpose(&across, small_height, sigma);
        Self {
            width: small_width,
            height: small_height,
            values,
        }
    }

    fn line(&self, y: usize) -> &[f32] {
        &self.values[y * self.width..(y + 1) * self.width]
    }

    fn row(&self, v: f32) -> SoftRow<'_> {
        let y = (v * self.height as f32 - 0.5).clamp(0.0, (self.height - 1) as f32);
        let low = y as usize;
        SoftRow {
            upper: self.line(low),
            lower: self.line((low + 1).min(self.height - 1)),
            blend: y - low as f32,
        }
    }
}

impl SoftRow<'_> {
    fn at(&self, u: f32) -> f32 {
        self.texel(u * self.upper.len() as f32 - 0.5)
    }

    fn texel(&self, x: f32) -> f32 {
        let last = self.upper.len() - 1;
        let x = x.clamp(0.0, last as f32);
        let low = x as usize;
        let high = (low + 1).min(last);
        let blend = x - low as f32;
        mix(
            mix(self.upper[low], self.upper[high], blend),
            mix(self.lower[low], self.lower[high], blend),
            self.blend,
        )
    }
}

fn blur_and_transpose(values: &[f32], width: usize, sigma: f32) -> Vec<f32> {
    const REACH: usize = 8;
    let weights: [f32; REACH + 1] =
        std::array::from_fn(|i| (-((i * i) as f32) / (2.0 * sigma * sigma)).exp());
    let total = weights[0] + 2.0 * weights[1..].iter().sum::<f32>();
    let height = values.len() / width;
    let mut out = vec![0.0; values.len()];
    for (y, row) in values.chunks_exact(width).enumerate() {
        for x in 0..width {
            let sides: f32 = (1..=REACH)
                .map(|i| weights[i] * (row[x.saturating_sub(i)] + row[(x + i).min(width - 1)]))
                .sum();
            out[x * height + y] = (row[x] * weights[0] + sides) / total;
        }
    }
    out
}

/// Nhiễu 0..1 mịn giữa các ô lưới. Cùng tọa độ luôn cho cùng giá trị.
fn value_noise(x: f32, y: f32) -> f32 {
    let (ix, iy) = (x as i32, y as i32);
    let ease = |t: f32| t * t * (3.0 - 2.0 * t);
    let (fx, fy) = (ease(x - ix as f32), ease(y - iy as f32));
    mix(
        mix(hash(ix, iy), hash(ix + 1, iy), fx),
        mix(hash(ix, iy + 1), hash(ix + 1, iy + 1), fx),
        fy,
    )
}

fn hash(x: i32, y: i32) -> f32 {
    let mut h = (x as u32).wrapping_mul(0x9E37_79B1) ^ (y as u32).wrapping_mul(0x85EB_CA77);
    h = (h ^ (h >> 15)).wrapping_mul(0x2C1B_3C6D);
    h ^= h >> 12;
    h = h.wrapping_mul(0x297A_2D39);
    (h >> 8) as f32 / (1 << 24) as f32
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::geometry::Crop;

    const WIDTH: usize = 48;
    const HEIGHT: usize = 64;

    fn photo() -> Vec<u8> {
        (0..WIDTH * HEIGHT)
            .flat_map(|i| {
                let (x, y) = (i % WIDTH, i / WIDTH);
                [
                    (x * 5) as u8,
                    (y * 4) as u8,
                    ((x * 7 + y * 3) % 256) as u8,
                    255,
                ]
            })
            .collect()
    }

    fn edit(
        data: &[u8],
        (width, height): (usize, usize),
        (to_width, to_height): (usize, usize),
        geometry: &Geometry,
        adjust: &Adjustments,
        look: &LookStyle<'_>,
    ) -> Vec<u8> {
        let source = RgbaImage::new(data, width, height, width * 4).unwrap();
        let mut out = vec![0; to_width * to_height * 4];
        let mut target = RgbaImageMut::new(&mut out, to_width, to_height, to_width * 4).unwrap();
        render(&source, &mut target, geometry, adjust, look).unwrap();
        out
    }

    fn adjusted(adjust: Adjustments) -> Vec<u8> {
        let size = (WIDTH, HEIGHT);
        edit(
            &photo(),
            size,
            size,
            &Geometry::default(),
            &adjust,
            &LookStyle::default(),
        )
    }

    fn mean(data: &[u8], channel: usize) -> f32 {
        let values = data.iter().skip(channel).step_by(4);
        values.clone().map(|v| f32::from(*v)).sum::<f32>() / values.count() as f32
    }

    #[test]
    fn no_edits_means_an_identical_photo() {
        assert_eq!(adjusted(Adjustments::default()), photo());
    }

    #[test]
    fn turning_and_cropping_moves_pixels_without_changing_them() {
        let data = photo();
        let crop = Crop {
            x: 0.25,
            y: 0.125,
            width: 0.5,
            height: 0.25,
        };
        let geometry = Geometry {
            quarter_turns: 1,
            crop,
            ..Default::default()
        };
        // Sau khi xoay phải ảnh rộng HEIGHT, cao WIDTH.
        let (width, height) = (HEIGHT / 2, WIDTH / 4);
        let out = edit(
            &data,
            (WIDTH, HEIGHT),
            (width, height),
            &geometry,
            &Adjustments::default(),
            &LookStyle::default(),
        );
        for y in 0..height {
            for x in 0..width {
                let (turned_x, turned_y) = (x + HEIGHT / 4, y + WIDTH / 8);
                let from = ((HEIGHT - 1 - turned_x) * WIDTH + turned_y) * 4;
                let at = (y * width + x) * 4;
                assert_eq!(out[at..at + 4], data[from..from + 4], "{x},{y}");
            }
        }
    }

    #[test]
    fn each_slider_pushes_the_photo_the_right_way() {
        let before = photo();
        let light =
            |data: &[u8]| mean(data, 0) * 0.2126 + mean(data, 1) * 0.7152 + mean(data, 2) * 0.0722;
        let zero = Adjustments::default();
        assert!(
            light(&adjusted(Adjustments {
                brightness: 0.5,
                ..zero
            })) > light(&before) + 20.0
        );
        assert!(
            light(&adjusted(Adjustments {
                brightness: -0.5,
                ..zero
            })) < light(&before) - 20.0
        );
        assert!(
            light(&adjusted(Adjustments {
                shadows: 1.0,
                ..zero
            })) > light(&before) + 3.0
        );
        assert!(
            light(&adjusted(Adjustments {
                highlights: -1.0,
                ..zero
            })) < light(&before) - 3.0
        );
        assert!(
            light(&adjusted(Adjustments {
                vignette: 1.0,
                ..zero
            })) < light(&before) - 5.0
        );
        let warm = adjusted(Adjustments {
            warmth: 1.0,
            ..zero
        });
        assert!(mean(&warm, 0) > mean(&before, 0) && mean(&warm, 2) < mean(&before, 2));
        let gray = adjusted(Adjustments {
            saturation: -1.0,
            ..zero
        });
        assert!(
            gray.chunks_exact(4)
                .all(|p| p[0].abs_diff(p[1]) <= 1 && p[1].abs_diff(p[2]) <= 1)
        );
        for other in [
            Adjustments {
                contrast: 1.0,
                ..zero
            },
            Adjustments {
                vibrance: 1.0,
                ..zero
            },
            Adjustments { tint: 1.0, ..zero },
            Adjustments {
                clarity: 1.0,
                ..zero
            },
            Adjustments {
                sharpness: 1.0,
                ..zero
            },
            Adjustments { grain: 1.0, ..zero },
        ] {
            assert_ne!(adjusted(other), before, "{other:?}");
        }
    }

    #[test]
    fn lights_get_a_red_halo_only_when_asked() {
        let mut data = vec![10u8; 96 * 96 * 4];
        for y in 44..52 {
            for x in 44..52 {
                data[(y * 96 + x) * 4..][..3].fill(255);
            }
        }
        let halo = |halation: f32| {
            let look = LookStyle {
                amount: 1.0,
                halation,
                grain_size: 1.0,
                ..Default::default()
            };
            let size = (96, 96);
            edit(
                &data,
                size,
                size,
                &Geometry::default(),
                &Adjustments::default(),
                &look,
            )
        };
        let beside = (48 * 96 + 52) * 4;
        assert_eq!(halo(0.0)[beside], 10);
        let glowing = halo(1.0);
        assert!(glowing[beside] > 40 && glowing[beside] > glowing[beside + 2] * 2);
        assert!(glowing[0] <= 11);
    }

    #[test]
    fn row_padding_is_never_touched() {
        let data = photo();
        let source = RgbaImage::new(&data, WIDTH, HEIGHT, WIDTH * 4).unwrap();
        let stride = 40 * 4 + 12;
        let mut out = vec![77u8; stride * 50];
        let mut target = RgbaImageMut::new(&mut out, 40, 50, stride).unwrap();
        let geometry = Geometry {
            angle: 10.0,
            ..Default::default()
        };
        render(
            &source,
            &mut target,
            &geometry,
            &Adjustments::default(),
            &LookStyle::default(),
        )
        .unwrap();
        for row in out.chunks_exact(stride) {
            assert_eq!(row[40 * 4..], [77; 12]);
            assert!(row[..40 * 4].chunks_exact(4).all(|p| p[3] == 255));
        }
    }

    #[test]
    fn rejects_values_that_are_not_numbers() {
        let data = photo();
        let source = RgbaImage::new(&data, WIDTH, HEIGHT, WIDTH * 4).unwrap();
        let mut out = vec![0; data.len()];
        let mut target = RgbaImageMut::new(&mut out, WIDTH, HEIGHT, WIDTH * 4).unwrap();
        let bad = Adjustments {
            contrast: f32::NAN,
            ..Default::default()
        };
        let result = render(
            &source,
            &mut target,
            &Geometry::default(),
            &bad,
            &LookStyle::default(),
        );
        assert_eq!(result, Err(ImageError::InvalidParameter));
    }
}
