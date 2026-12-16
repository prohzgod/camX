//! Lõi hậu kỳ ảnh. Không phụ thuộc Android, nên test được trên máy tính.

mod color;
mod geometry;
mod looks;
mod lut;
mod render;

use std::fmt;

pub use geometry::{Crop, Geometry};
pub use looks::{LOOKS, LensFilter, Look, Recipe, Tweaks};
pub use lut::Lut;
pub use render::{Adjustments, LookStyle, render};

const BYTES_PER_PIXEL: usize = 4;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum ImageError {
    /// Kích thước bằng 0, stride ngắn hơn một hàng, hoặc buffer không đủ dài.
    InvalidLayout,
    /// Tham số chỉnh ảnh không phải số hữu hạn.
    InvalidParameter,
}

impl fmt::Display for ImageError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.write_str(match self {
            Self::InvalidLayout => "invalid image layout",
            Self::InvalidParameter => "invalid parameter",
        })
    }
}

impl std::error::Error for ImageError {}

/// Ảnh RGBA 8-bit chỉ đọc. Mỗi hàng dài `stride` byte, phần dư cuối hàng bị bỏ qua.
#[derive(Debug)]
pub struct RgbaImage<'a> {
    data: &'a [u8],
    row_bytes: usize,
    stride: usize,
    height: usize,
}

impl<'a> RgbaImage<'a> {
    pub fn new(
        data: &'a [u8],
        width: usize,
        height: usize,
        stride: usize,
    ) -> Result<Self, ImageError> {
        let row_bytes = check_layout(data.len(), width, height, stride)?;
        Ok(Self {
            data,
            row_bytes,
            stride,
            height,
        })
    }

    fn width(&self) -> usize {
        self.row_bytes / BYTES_PER_PIXEL
    }

    fn row(&self, y: usize) -> &[u8] {
        &self.data[y * self.stride..][..self.row_bytes]
    }
}

/// Vùng ảnh RGBA 8-bit có thể ghi. Phần dư cuối mỗi hàng không được đụng tới.
#[derive(Debug)]
pub struct RgbaImageMut<'a> {
    data: &'a mut [u8],
    row_bytes: usize,
    stride: usize,
    height: usize,
}

impl<'a> RgbaImageMut<'a> {
    pub fn new(
        data: &'a mut [u8],
        width: usize,
        height: usize,
        stride: usize,
    ) -> Result<Self, ImageError> {
        let row_bytes = check_layout(data.len(), width, height, stride)?;
        Ok(Self {
            data: &mut data[..stride * height],
            row_bytes,
            stride,
            height,
        })
    }
}

/// Trả về số byte của một hàng nếu ảnh nằm gọn trong `length` byte.
fn check_layout(
    length: usize,
    width: usize,
    height: usize,
    stride: usize,
) -> Result<usize, ImageError> {
    let row_bytes = width
        .checked_mul(BYTES_PER_PIXEL)
        .ok_or(ImageError::InvalidLayout)?;
    let needed = stride
        .checked_mul(height)
        .ok_or(ImageError::InvalidLayout)?;
    if width == 0 || height == 0 || stride < row_bytes || length < needed {
        return Err(ImageError::InvalidLayout);
    }
    Ok(row_bytes)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn rejects_bad_layouts() {
        let mut data = [0u8; 32];
        for (width, height, stride) in [
            (0, 1, 16),
            (1, 0, 16),
            (5, 1, 16),
            (4, 3, 16),
            (usize::MAX, 1, 16),
            (1, usize::MAX, 16),
        ] {
            assert_eq!(
                RgbaImageMut::new(&mut data, width, height, stride).unwrap_err(),
                ImageError::InvalidLayout,
                "{width}x{height} stride {stride}"
            );
        }
        assert!(RgbaImageMut::new(&mut data, 4, 2, 16).is_ok());
    }
}
