//! Cắt, xoay và lật: từ một điểm trên ảnh xuất ra tìm về điểm trên ảnh gốc.

use crate::ImageError;

#[derive(Debug, Clone, Copy, PartialEq)]
pub struct Geometry {
    /// Số lần xoay 90 độ theo chiều kim đồng hồ, 0..=3.
    pub quarter_turns: u32,
    pub flip_horizontal: bool,
    pub flip_vertical: bool,
    /// Nghiêng thêm, theo độ, -45..=45. Ảnh tự phóng to vừa đủ để không lộ góc trống.
    pub angle: f32,
    pub crop: Crop,
}

/// Phần giữ lại, tính theo tỉ lệ 0..1 của ảnh sau khi xoay.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct Crop {
    pub x: f32,
    pub y: f32,
    pub width: f32,
    pub height: f32,
}

impl Default for Geometry {
    fn default() -> Self {
        Self {
            quarter_turns: 0,
            flip_horizontal: false,
            flip_vertical: false,
            angle: 0.0,
            crop: Crop {
                x: 0.0,
                y: 0.0,
                width: 1.0,
                height: 1.0,
            },
        }
    }
}

/// `nguồn = gốc + u * ngang + v * dọc`, mọi tọa độ 0..1 tính từ góc trên bên trái.
#[derive(Debug, Clone, Copy)]
pub(crate) struct SourceMap {
    pub origin: [f32; 2],
    pub across: [f32; 2],
    pub down: [f32; 2],
}

impl Geometry {
    fn is_valid(&self) -> bool {
        const SLACK: f32 = 1e-3;
        let Crop {
            x,
            y,
            width,
            height,
        } = self.crop;
        [x, y, width, height, self.angle]
            .iter()
            .all(|v| v.is_finite())
            && self.quarter_turns < 4
            && self.angle.abs() <= 45.0 + SLACK
            && x >= -SLACK
            && y >= -SLACK
            && width > 0.0
            && height > 0.0
            && x + width <= 1.0 + SLACK
            && y + height <= 1.0 + SLACK
    }

    pub(crate) fn source_map(
        &self,
        source_width: usize,
        source_height: usize,
    ) -> Result<SourceMap, ImageError> {
        if !self.is_valid() {
            return Err(ImageError::InvalidParameter);
        }
        let (mut width, mut height) = (source_width as f32, source_height as f32);
        if self.quarter_turns % 2 == 1 {
            (width, height) = (height, width);
        }
        let (sin, cos) = (-self.angle).to_radians().sin_cos();
        let zoom =
            (cos.abs() + height / width * sin.abs()).max(cos.abs() + width / height * sin.abs());
        let locate = |u: f32, v: f32| {
            let x = (self.crop.x + u * self.crop.width - 0.5) * width / zoom;
            let y = (self.crop.y + v * self.crop.height - 0.5) * height / zoom;
            let mut point = [(x * cos - y * sin) / width, (x * sin + y * cos) / height];
            if self.flip_horizontal {
                point[0] = -point[0];
            }
            if self.flip_vertical {
                point[1] = -point[1];
            }
            for _ in 0..self.quarter_turns {
                point = [point[1], -point[0]];
            }
            [point[0] + 0.5, point[1] + 0.5]
        };
        let origin = locate(0.0, 0.0);
        let right = locate(1.0, 0.0);
        let bottom = locate(0.0, 1.0);
        Ok(SourceMap {
            origin,
            across: [right[0] - origin[0], right[1] - origin[1]],
            down: [bottom[0] - origin[0], bottom[1] - origin[1]],
        })
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn tilting_never_shows_empty_corners() {
        for quarter_turns in 0..4 {
            for angle in (-45..=45).step_by(5) {
                let geometry = Geometry {
                    quarter_turns,
                    angle: angle as f32,
                    ..Default::default()
                };
                let map = geometry.source_map(300, 400).unwrap();
                for (u, v) in [(0.0, 0.0), (1.0, 0.0), (0.0, 1.0), (1.0, 1.0)] {
                    for axis in 0..2 {
                        let at = map.origin[axis] + u * map.across[axis] + v * map.down[axis];
                        assert!(
                            (-1e-4..=1.0001).contains(&at),
                            "{angle} {quarter_turns}: {at}"
                        );
                    }
                }
            }
        }
    }

    #[test]
    fn rejects_impossible_geometry() {
        let full = Geometry::default();
        for geometry in [
            Geometry {
                quarter_turns: 4,
                ..full
            },
            Geometry {
                angle: f32::NAN,
                ..full
            },
            Geometry {
                angle: 60.0,
                ..full
            },
            Geometry {
                crop: Crop {
                    width: 0.0,
                    ..full.crop
                },
                ..full
            },
            Geometry {
                crop: Crop {
                    x: 0.5,
                    ..full.crop
                },
                ..full
            },
        ] {
            assert!(geometry.source_map(4, 3).is_err(), "{geometry:?}");
        }
    }
}
