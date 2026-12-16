//! Công thức màu của CamX. Mỗi bộ lọc là số liệu tự dựng theo mô tả bằng lời về phong cách của
//! máy ảnh và cuộn phim, không chép từ tệp màu của hãng nào.

/// Sắc độ OKLCH ở giữa 8 dải màu: đỏ, cam (da người), vàng, lục, lam lục, lam, tím, hồng.
pub(crate) const HUES: [f32; 8] = [29.0, 58.0, 105.0, 142.0, 195.0, 255.0, 300.0, 350.0];

#[derive(Debug, Clone, Copy, PartialEq)]
pub struct ToneCurve {
    pub shadow_contrast: f32,
    pub highlight_contrast: f32,
    /// Dương là sáng hơn.
    pub midtones: f32,
    /// Điểm đen được nâng lên bao nhiêu, cho ra vẻ phai.
    pub black: f32,
    pub white: f32,
}

/// Ám một sắc độ vào vùng tối hoặc vùng sáng.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct Tint {
    pub hue: f32,
    pub amount: f32,
}

/// Một bộ lọc có sẵn.
#[derive(Debug)]
pub struct Look {
    pub id: &'static str,
    tone: ToneCurve,
    saturation: f32,
    /// Màu càng đậm càng tối đi, như thuốc nhuộm trên phim.
    density: f32,
    hue_shift: [f32; 8],
    hue_saturation: [f32; 8],
    hue_lightness: [f32; 8],
    shadow_tint: Tint,
    highlight_tint: Tint,
    /// Độ nhạy với ánh sáng đỏ, lục, lam khi là bộ lọc đen trắng.
    mono: Option<[f32; 3]>,
    grain: f32,
    grain_size: f32,
    /// Quầng đỏ quanh đèn, có ở phim đã bỏ lớp chống lóa.
    halation: f32,
}

/// Công thức đã gộp phần người dùng tự chỉnh.
#[derive(Debug, Clone)]
pub struct Recipe {
    pub(crate) tone: ToneCurve,
    pub(crate) saturation: f32,
    pub(crate) density: f32,
    pub(crate) hue_shift: [f32; 8],
    pub(crate) hue_saturation: [f32; 8],
    pub(crate) hue_lightness: [f32; 8],
    pub(crate) shadow_tints: [Tint; 2],
    pub(crate) highlight_tints: [Tint; 2],
    pub(crate) mono: Option<[f32; 3]>,
    pub grain: f32,
    pub grain_size: f32,
    pub halation: f32,
}

/// Kính lọc màu gắn trước ống kính khi chụp đen trắng: cho ánh sáng cùng màu đi qua.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
pub enum LensFilter {
    #[default]
    None,
    Yellow,
    Orange,
    Red,
    Green,
}

impl LensFilter {
    pub fn from_index(index: usize) -> Option<Self> {
        [
            Self::None,
            Self::Yellow,
            Self::Orange,
            Self::Red,
            Self::Green,
        ]
        .get(index)
        .copied()
    }

    fn weights(self) -> Option<[f32; 3]> {
        match self {
            Self::None => None,
            Self::Yellow => Some([0.42, 0.54, 0.04]),
            Self::Orange => Some([0.6, 0.38, 0.02]),
            Self::Red => Some([0.92, 0.1, -0.02]),
            Self::Green => Some([0.16, 0.78, 0.06]),
        }
    }
}

/// Phần người dùng chỉnh thêm lên một bộ lọc, đa số trong khoảng -1..1.
#[derive(Debug, Clone, Default)]
pub struct Tweaks {
    pub contrast: f32,
    pub midtones: f32,
    pub fade: f32,
    pub saturation: f32,
    pub shadow_hue: f32,
    pub shadow_tint: f32,
    pub highlight_hue: f32,
    pub highlight_tint: f32,
    pub lens_filter: LensFilter,
    /// `None` là giữ theo bộ lọc.
    pub grain: Option<f32>,
    pub grain_size: Option<f32>,
    pub halation: Option<f32>,
    pub hue_shift: [f32; 8],
    pub hue_saturation: [f32; 8],
    pub hue_lightness: [f32; 8],
}

impl Look {
    pub fn find(id: &str) -> Option<&'static Self> {
        LOOKS.iter().find(|look| look.id == id)
    }

    pub fn recipe(&self, tweaks: &Tweaks) -> Recipe {
        let tone = self.tone;
        let add = |base: &[f32; 8], extra: &[f32; 8], scale: f32| {
            std::array::from_fn(|i| base[i] + extra[i] * scale)
        };
        Recipe {
            tone: ToneCurve {
                shadow_contrast: tone.shadow_contrast + tweaks.contrast * 0.5,
                highlight_contrast: tone.highlight_contrast + tweaks.contrast * 0.5,
                midtones: tone.midtones + tweaks.midtones * 0.2,
                black: tone.black + tweaks.fade * 0.12,
                white: tone.white - tweaks.fade * 0.05,
            },
            saturation: self.saturation * (1.0 + tweaks.saturation),
            density: self.density,
            hue_shift: add(&self.hue_shift, &tweaks.hue_shift, 30.0),
            hue_saturation: add(&self.hue_saturation, &tweaks.hue_saturation, 0.8),
            hue_lightness: add(&self.hue_lightness, &tweaks.hue_lightness, 0.1),
            shadow_tints: [
                self.shadow_tint,
                tint(tweaks.shadow_hue, tweaks.shadow_tint * 0.08),
            ],
            highlight_tints: [
                self.highlight_tint,
                tint(tweaks.highlight_hue, tweaks.highlight_tint * 0.08),
            ],
            mono: self
                .mono
                .map(|base| tweaks.lens_filter.weights().unwrap_or(base)),
            grain: tweaks.grain.unwrap_or(self.grain),
            grain_size: tweaks.grain_size.unwrap_or(self.grain_size),
            halation: tweaks.halation.unwrap_or(self.halation),
        }
    }
}

impl Recipe {
    #[cfg(test)]
    pub(crate) fn neutral() -> Self {
        PLAIN.recipe(&Tweaks::default())
    }

    pub(crate) fn is_finite(&self) -> bool {
        let tone = &self.tone;
        [
            tone.shadow_contrast,
            tone.highlight_contrast,
            tone.midtones,
            tone.black,
            tone.white,
            self.saturation,
            self.density,
        ]
        .into_iter()
        .chain(self.hue_shift)
        .chain(self.hue_saturation)
        .chain(self.hue_lightness)
        .chain(
            self.shadow_tints
                .iter()
                .chain(&self.highlight_tints)
                .flat_map(|t| [t.hue, t.amount]),
        )
        .chain(self.mono.into_iter().flatten())
        .all(f32::is_finite)
    }
}

const fn tone(
    shadow_contrast: f32,
    highlight_contrast: f32,
    midtones: f32,
    black: f32,
    white: f32,
) -> ToneCurve {
    ToneCurve {
        shadow_contrast,
        highlight_contrast,
        midtones,
        black,
        white,
    }
}

const fn tint(hue: f32, amount: f32) -> Tint {
    Tint { hue, amount }
}

/// Không đổi gì. Các bộ lọc chỉ ghi phần khác với mức này.
const PLAIN: Look = Look {
    id: "goc",
    tone: tone(0.0, 0.0, 0.0, 0.0, 1.0),
    saturation: 1.0,
    density: 0.0,
    hue_shift: [0.0; 8],
    hue_saturation: [0.0; 8],
    hue_lightness: [0.0; 8],
    shadow_tint: tint(0.0, 0.0),
    highlight_tint: tint(0.0, 0.0),
    mono: None,
    grain: 0.0,
    grain_size: 1.0,
    halation: 0.0,
};

pub static LOOKS: &[Look] = &[
    Look {
        id: "ban-ngay",
        tone: tone(0.25, 0.18, 0.0, 0.0, 1.0),
        saturation: 1.06,
        ..PLAIN
    },
    Look {
        id: "ruc-ro",
        tone: tone(0.45, 0.25, -0.05, 0.0, 1.0),
        saturation: 1.3,
        density: 0.1,
        hue_shift: [0.0, 0.0, 0.0, 4.0, 0.0, 6.0, 0.0, 0.0],
        hue_saturation: [0.08, -0.05, 0.05, 0.12, 0.1, 0.12, 0.1, 0.08],
        ..PLAIN
    },
    Look {
        id: "diu-da",
        tone: tone(0.08, 0.05, 0.07, 0.012, 1.0),
        saturation: 1.04,
        hue_saturation: [-0.05, -0.1, 0.0, 0.0, 0.0, 0.05, 0.0, 0.0],
        hue_lightness: [0.01, 0.02, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0],
        ..PLAIN
    },
    Look {
        id: "phong-su",
        tone: tone(0.42, 0.08, -0.02, 0.0, 0.985),
        saturation: 0.76,
        hue_shift: [4.0, 2.0, -4.0, 0.0, -4.0, -14.0, -8.0, 0.0],
        hue_saturation: [0.0, 0.0, -0.08, -0.12, 0.0, 0.0, -0.2, -0.15],
        hue_lightness: [-0.01, 0.0, 0.0, -0.01, 0.0, -0.02, 0.0, 0.0],
        shadow_tint: tint(235.0, 0.006),
        ..PLAIN
    },
    Look {
        id: "pho-cu",
        tone: tone(0.46, 0.32, -0.02, 0.02, 0.98),
        saturation: 0.88,
        hue_shift: [4.0, 2.0, -4.0, 16.0, 4.0, -16.0, 0.0, 0.0],
        hue_saturation: [0.1, 0.0, -0.1, -0.25, 0.0, -0.05, 0.0, 0.0],
        shadow_tint: tint(185.0, 0.014),
        highlight_tint: tint(50.0, 0.008),
        ..PLAIN
    },
    Look {
        id: "hoai-niem",
        tone: tone(0.28, -0.05, 0.02, 0.018, 0.985),
        saturation: 0.96,
        hue_saturation: [0.05, 0.05, 0.05, -0.12, -0.1, -0.2, 0.0, 0.0],
        shadow_tint: tint(50.0, 0.007),
        highlight_tint: tint(78.0, 0.03),
        ..PLAIN
    },
    Look {
        id: "that-mau",
        tone: tone(0.36, 0.26, 0.0, 0.0, 1.0),
        saturation: 0.98,
        ..PLAIN
    },
    Look {
        id: "man-bac",
        tone: tone(-0.08, -0.15, 0.0, 0.035, 0.96),
        saturation: 0.72,
        hue_shift: [0.0, 0.0, 0.0, 0.0, 0.0, -6.0, 0.0, 0.0],
        shadow_tint: tint(205.0, 0.007),
        ..PLAIN
    },
    Look {
        id: "tay-bac",
        tone: tone(0.6, 0.45, -0.02, 0.0, 0.99),
        saturation: 0.42,
        grain: 0.14,
        grain_size: 1.0,
        ..PLAIN
    },
    Look {
        id: "thanh-lich",
        tone: tone(0.16, 0.04, 0.02, 0.022, 0.98),
        saturation: 0.74,
        density: 0.05,
        hue_saturation: [0.05, 0.04, 0.0, -0.06, 0.0, 0.0, 0.0, 0.0],
        ..PLAIN
    },
    Look {
        id: "co-dien",
        tone: tone(0.5, 0.2, 0.0, 0.03, 0.97),
        saturation: 0.8,
        shadow_tint: tint(55.0, 0.006),
        highlight_tint: tint(75.0, 0.016),
        ..PLAIN
    },
    Look {
        id: "duong-dai",
        tone: tone(-0.05, 0.15, 0.06, 0.02, 1.0),
        saturation: 1.0,
        shadow_tint: tint(20.0, 0.012),
        highlight_tint: tint(25.0, 0.005),
        ..PLAIN
    },
    Look {
        id: "vinh-cuu",
        tone: tone(0.5, 0.36, -0.01, 0.0, 1.0),
        saturation: 1.2,
        density: 0.06,
        shadow_tint: tint(345.0, 0.016),
        highlight_tint: tint(345.0, 0.01),
        ..PLAIN
    },
    Look {
        id: "mong-ket",
        tone: tone(0.32, 0.1, -0.01, 0.012, 0.985),
        saturation: 0.84,
        hue_saturation: [0.0, 0.08, 0.0, -0.1, 0.1, 0.0, 0.0, 0.0],
        shadow_tint: tint(205.0, 0.034),
        highlight_tint: tint(195.0, 0.01),
        ..PLAIN
    },
    Look {
        id: "dong-thau",
        tone: tone(0.2, 0.0, 0.03, 0.012, 0.985),
        saturation: 0.96,
        hue_saturation: [0.0, 0.05, 0.06, -0.1, -0.15, -0.22, 0.0, 0.0],
        shadow_tint: tint(55.0, 0.01),
        highlight_tint: tint(74.0, 0.044),
        ..PLAIN
    },
    Look {
        id: "tu-nhien",
        tone: tone(0.2, -0.12, 0.03, 0.0, 1.0),
        saturation: 1.03,
        hue_shift: [0.0, 1.0, 0.0, -3.0, 0.0, -2.0, 0.0, 0.0],
        hue_saturation: [0.0, -0.03, -0.02, -0.04, 0.0, 0.02, 0.0, 0.0],
        ..PLAIN
    },
    Look {
        id: "ro-net",
        tone: tone(0.3, 0.22, 0.0, 0.0, 1.0),
        saturation: 1.15,
        hue_shift: [0.0, -3.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0],
        hue_lightness: [0.0, 0.008, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0],
        ..PLAIN
    },
    Look {
        id: "hong-hao",
        tone: tone(0.12, 0.06, 0.07, 0.0, 1.0),
        saturation: 1.03,
        hue_shift: [-2.0, -8.0, -2.0, 0.0, 0.0, 0.0, 0.0, 0.0],
        hue_saturation: [0.0, -0.08, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0],
        hue_lightness: [0.01, 0.03, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0],
        ..PLAIN
    },
    Look {
        id: "non-nuoc",
        tone: tone(0.4, 0.25, -0.01, 0.0, 1.0),
        saturation: 1.08,
        density: 0.05,
        hue_shift: [0.0, 0.0, 0.0, 4.0, 0.0, 2.0, 0.0, 0.0],
        hue_saturation: [0.0, 0.0, 0.06, 0.28, 0.25, 0.3, 0.0, 0.0],
        hue_lightness: [0.0, 0.0, 0.0, -0.01, -0.01, -0.02, 0.0, 0.0],
        ..PLAIN
    },
    Look {
        id: "u-tram",
        tone: tone(0.44, 0.12, -0.03, 0.014, 0.985),
        saturation: 0.8,
        hue_shift: [0.0, 0.0, 0.0, 8.0, 0.0, -10.0, 0.0, 0.0],
        hue_saturation: [-0.05, 0.0, -0.08, 0.1, 0.12, 0.2, 0.0, 0.0],
        ..PLAIN
    },
    Look {
        id: "ky-uc",
        tone: tone(0.36, 0.28, -0.02, 0.022, 0.97),
        saturation: 0.74,
        shadow_tint: tint(60.0, 0.006),
        highlight_tint: tint(88.0, 0.018),
        ..PLAIN
    },
    Look {
        id: "nhe-tenh",
        tone: tone(-0.06, -0.12, 0.09, 0.018, 1.0),
        saturation: 1.05,
        ..PLAIN
    },
    Look {
        id: "lay-lien",
        tone: tone(-0.2, -0.22, 0.03, 0.07, 0.95),
        saturation: 0.68,
        highlight_tint: tint(95.0, 0.01),
        ..PLAIN
    },
    Look {
        id: "ban-mai",
        tone: tone(-0.2, -0.2, 0.22, 0.028, 1.0),
        saturation: 1.12,
        ..PLAIN
    },
    Look {
        id: "chan-dung",
        tone: tone(0.12, -0.08, 0.05, 0.028, 0.985),
        saturation: 0.95,
        hue_shift: [2.0, 4.0, 0.0, -8.0, 0.0, -6.0, 0.0, 0.0],
        hue_saturation: [0.0, 0.06, 0.0, -0.15, -0.05, -0.12, 0.0, 0.0],
        hue_lightness: [0.0, 0.015, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0],
        shadow_tint: tint(60.0, 0.004),
        highlight_tint: tint(80.0, 0.015),
        grain: 0.16,
        grain_size: 1.0,
        ..PLAIN
    },
    Look {
        id: "nang-he",
        tone: tone(0.26, 0.04, 0.04, 0.03, 0.98),
        saturation: 1.06,
        hue_shift: [2.0, 4.0, 0.0, -12.0, 0.0, -6.0, 0.0, 0.0],
        hue_saturation: [0.05, 0.08, 0.1, -0.08, -0.1, -0.12, 0.0, 0.0],
        shadow_tint: tint(55.0, 0.01),
        highlight_tint: tint(86.0, 0.034),
        grain: 0.22,
        grain_size: 1.1,
        ..PLAIN
    },
    Look {
        id: "sac-dam",
        tone: tone(0.42, 0.25, -0.01, 0.0, 1.0),
        saturation: 1.26,
        density: 0.08,
        hue_saturation: [0.14, 0.04, 0.04, 0.02, 0.0, 0.08, 0.0, 0.0],
        grain: 0.06,
        grain_size: 0.9,
        ..PLAIN
    },
    Look {
        id: "thap-nien",
        tone: tone(0.52, 0.14, -0.05, 0.0, 0.985),
        saturation: 1.02,
        density: 0.13,
        hue_shift: [3.0, 2.0, -2.0, 4.0, 0.0, -5.0, 0.0, 0.0],
        hue_saturation: [0.22, 0.05, 0.04, -0.12, 0.0, 0.05, 0.0, 0.05],
        hue_lightness: [-0.01, 0.0, 0.0, -0.04, 0.0, -0.035, 0.0, 0.0],
        highlight_tint: tint(75.0, 0.013),
        grain: 0.1,
        grain_size: 1.0,
        ..PLAIN
    },
    Look {
        id: "dem-neon",
        tone: tone(0.22, -0.05, 0.03, 0.028, 0.98),
        saturation: 0.98,
        shadow_tint: tint(232.0, 0.03),
        highlight_tint: tint(225.0, 0.02),
        grain: 0.3,
        grain_size: 1.2,
        halation: 0.9,
        ..PLAIN
    },
    Look {
        id: "tiem-anh",
        tone: tone(0.3, 0.12, 0.02, 0.024, 0.985),
        saturation: 1.05,
        hue_shift: [0.0, -2.0, 0.0, 6.0, 0.0, 0.0, 0.0, 0.0],
        hue_saturation: [0.05, 0.0, 0.0, 0.1, 0.0, 0.0, 0.0, 0.0],
        shadow_tint: tint(165.0, 0.016),
        highlight_tint: tint(355.0, 0.007),
        grain: 0.24,
        grain_size: 1.1,
        ..PLAIN
    },
    Look {
        id: "muot",
        tone: tone(0.36, 0.2, 0.0, 0.0, 1.0),
        mono: Some([0.3, 0.62, 0.08]),
        grain: 0.08,
        grain_size: 0.9,
        ..PLAIN
    },
    Look {
        id: "bao-chi",
        tone: tone(0.5, 0.36, -0.02, 0.008, 0.99),
        mono: Some([0.3, 0.5, 0.2]),
        grain: 0.4,
        grain_size: 1.1,
        ..PLAIN
    },
    Look {
        id: "xam-em",
        tone: tone(0.1, 0.05, 0.02, 0.024, 0.98),
        mono: Some([0.3, 0.52, 0.18]),
        grain: 0.3,
        grain_size: 1.1,
        ..PLAIN
    },
    Look {
        id: "sach",
        tone: tone(0.2, 0.12, 0.0, 0.0, 1.0),
        mono: Some([0.34, 0.58, 0.08]),
        grain: 0.05,
        grain_size: 0.8,
        ..PLAIN
    },
    Look {
        id: "dem-hat",
        tone: tone(0.5, 0.3, 0.02, 0.035, 0.97),
        mono: Some([0.32, 0.5, 0.18]),
        grain: 0.75,
        grain_size: 1.7,
        ..PLAIN
    },
    Look {
        id: "kich-tinh",
        tone: tone(0.8, 0.6, -0.03, 0.0, 1.0),
        mono: Some([0.42, 0.5, 0.08]),
        grain: 0.12,
        grain_size: 1.0,
        ..PLAIN
    },
    Look {
        id: "anh-thep",
        tone: tone(0.02, 0.14, 0.06, 0.03, 1.0),
        shadow_tint: tint(240.0, 0.013),
        highlight_tint: tint(240.0, 0.007),
        mono: Some([0.3, 0.55, 0.15]),
        ..PLAIN
    },
    Look {
        id: "selen",
        tone: tone(0.06, 0.02, 0.02, 0.02, 0.985),
        shadow_tint: tint(315.0, 0.02),
        highlight_tint: tint(290.0, 0.005),
        mono: Some([0.3, 0.55, 0.15]),
        ..PLAIN
    },
    Look {
        id: "nau-cu",
        tone: tone(0.1, -0.05, 0.02, 0.04, 0.96),
        shadow_tint: tint(58.0, 0.045),
        highlight_tint: tint(82.0, 0.036),
        mono: Some([0.3, 0.55, 0.15]),
        grain: 0.12,
        grain_size: 1.2,
        ..PLAIN
    },
    Look {
        id: "lam-pho",
        tone: tone(0.25, 0.1, 0.0, 0.02, 0.975),
        shadow_tint: tint(255.0, 0.1),
        highlight_tint: tint(235.0, 0.03),
        mono: Some([0.2, 0.5, 0.3]),
        ..PLAIN
    },
];

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn ids_are_unique() {
        for (index, look) in LOOKS.iter().enumerate() {
            assert!(
                !LOOKS[index + 1..].iter().any(|other| other.id == look.id),
                "{}",
                look.id
            );
        }
        assert_eq!(LOOKS.len(), 40);
    }

    #[test]
    fn lens_filters_only_affect_black_and_white() {
        let red = Tweaks {
            lens_filter: LensFilter::Red,
            ..Default::default()
        };
        assert_eq!(Look::find("ban-ngay").unwrap().recipe(&red).mono, None);
        assert_eq!(
            Look::find("muot").unwrap().recipe(&red).mono,
            LensFilter::Red.weights()
        );
    }
}
