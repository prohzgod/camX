//! Lõi hậu kỳ ảnh. Không phụ thuộc Android, nên test được trên máy tính.

mod exposure;

use std::fmt;

pub use exposure::adjust_exposure;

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

/// Vùng ảnh RGBA 8-bit có thể ghi. Mỗi hàng dài `stride` byte, phần dư cuối hàng không được đụng tới.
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
        let row_bytes = width
            .checked_mul(BYTES_PER_PIXEL)
            .ok_or(ImageError::InvalidLayout)?;
        let needed = stride
            .checked_mul(height)
            .ok_or(ImageError::InvalidLayout)?;
        if width == 0 || height == 0 || stride < row_bytes || data.len() < needed {
            return Err(ImageError::InvalidLayout);
        }
        Ok(Self {
            data,
            row_bytes,
            stride,
            height,
        })
    }

    fn rows_mut(&mut self) -> impl Iterator<Item = &mut [u8]> {
        let row_bytes = self.row_bytes;
        self.data
            .chunks_exact_mut(self.stride)
            .take(self.height)
            .map(move |row| &mut row[..row_bytes])
    }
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
