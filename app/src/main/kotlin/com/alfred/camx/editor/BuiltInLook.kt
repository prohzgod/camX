package com.alfred.camx.editor

import androidx.annotation.StringRes
import com.alfred.camx.R

enum class LookGroup(@get:StringRes val label: Int) {
    FUJI(R.string.looks_fuji),
    LEICA(R.string.looks_leica),
    HASSELBLAD(R.string.looks_hasselblad),
    CANON(R.string.looks_canon),
    SONY(R.string.looks_sony),
    FILM(R.string.looks_film),
    MONOCHROME(R.string.looks_monochrome),
}

/**
 * Bộ lọc có sẵn. Công thức nằm trong rust/crates/imaging-core/src/looks.rs, cùng [id].
 *
 * @param like phong cách lấy cảm hứng. Đây là nhãn hiệu của hãng khác, chỉ để dễ hình dung lúc thử;
 * phải bỏ cùng với tên nhóm trước khi lên Google Play.
 */
enum class BuiltInLook(
    val id: String,
    val group: LookGroup,
    @get:StringRes val label: Int,
    @get:StringRes val note: Int,
    val like: String,
) {
    BAN_NGAY("ban-ngay", LookGroup.FUJI, R.string.look_ban_ngay, R.string.look_ban_ngay_note, "Provia"),
    RUC_RO("ruc-ro", LookGroup.FUJI, R.string.look_ruc_ro, R.string.look_ruc_ro_note, "Velvia"),
    DIU_DA("diu-da", LookGroup.FUJI, R.string.look_diu_da, R.string.look_diu_da_note, "Astia"),
    PHONG_SU("phong-su", LookGroup.FUJI, R.string.look_phong_su, R.string.look_phong_su_note, "Classic Chrome"),
    PHO_CU("pho-cu", LookGroup.FUJI, R.string.look_pho_cu, R.string.look_pho_cu_note, "Classic Neg."),
    HOAI_NIEM("hoai-niem", LookGroup.FUJI, R.string.look_hoai_niem, R.string.look_hoai_niem_note, "Nostalgic Neg."),
    THAT_MAU("that-mau", LookGroup.FUJI, R.string.look_that_mau, R.string.look_that_mau_note, "Reala Ace"),
    MAN_BAC("man-bac", LookGroup.FUJI, R.string.look_man_bac, R.string.look_man_bac_note, "Eterna"),
    TAY_BAC("tay-bac", LookGroup.FUJI, R.string.look_tay_bac, R.string.look_tay_bac_note, "Eterna Bleach Bypass"),
    THANH_LICH("thanh-lich", LookGroup.LEICA, R.string.look_thanh_lich, R.string.look_thanh_lich_note, "Leica Chrome"),
    CO_DIEN("co-dien", LookGroup.LEICA, R.string.look_co_dien, R.string.look_co_dien_note, "Leica Classic"),
    DUONG_DAI("duong-dai", LookGroup.LEICA, R.string.look_duong_dai, R.string.look_duong_dai_note, "Leica Contemporary"),
    VINH_CUU("vinh-cuu", LookGroup.LEICA, R.string.look_vinh_cuu, R.string.look_vinh_cuu_note, "Leica Eternal"),
    MONG_KET("mong-ket", LookGroup.LEICA, R.string.look_mong_ket, R.string.look_mong_ket_note, "Leica Teal"),
    DONG_THAU("dong-thau", LookGroup.LEICA, R.string.look_dong_thau, R.string.look_dong_thau_note, "Leica Brass"),
    TU_NHIEN("tu-nhien", LookGroup.HASSELBLAD, R.string.look_tu_nhien, R.string.look_tu_nhien_note, "Hasselblad Natural Colour"),
    RO_NET("ro-net", LookGroup.CANON, R.string.look_ro_net, R.string.look_ro_net_note, "Canon Standard"),
    HONG_HAO("hong-hao", LookGroup.CANON, R.string.look_hong_hao, R.string.look_hong_hao_note, "Canon Portrait"),
    NON_NUOC("non-nuoc", LookGroup.CANON, R.string.look_non_nuoc, R.string.look_non_nuoc_note, "Canon Landscape"),
    U_TRAM("u-tram", LookGroup.SONY, R.string.look_u_tram, R.string.look_u_tram_note, "Sony FL"),
    KY_UC("ky-uc", LookGroup.SONY, R.string.look_ky_uc, R.string.look_ky_uc_note, "Sony FL2"),
    NHE_TENH("nhe-tenh", LookGroup.SONY, R.string.look_nhe_tenh, R.string.look_nhe_tenh_note, "Sony FL3"),
    LAY_LIEN("lay-lien", LookGroup.SONY, R.string.look_lay_lien, R.string.look_lay_lien_note, "Sony IN"),
    BAN_MAI("ban-mai", LookGroup.SONY, R.string.look_ban_mai, R.string.look_ban_mai_note, "Sony SH"),
    CHAN_DUNG("chan-dung", LookGroup.FILM, R.string.look_chan_dung, R.string.look_chan_dung_note, "Kodak Portra 400"),
    NANG_HE("nang-he", LookGroup.FILM, R.string.look_nang_he, R.string.look_nang_he_note, "Kodak Gold 200"),
    SAC_DAM("sac-dam", LookGroup.FILM, R.string.look_sac_dam, R.string.look_sac_dam_note, "Kodak Ektar 100"),
    THAP_NIEN("thap-nien", LookGroup.FILM, R.string.look_thap_nien, R.string.look_thap_nien_note, "Kodachrome 64"),
    DEM_NEON("dem-neon", LookGroup.FILM, R.string.look_dem_neon, R.string.look_dem_neon_note, "CineStill 800T"),
    TIEM_ANH("tiem-anh", LookGroup.FILM, R.string.look_tiem_anh, R.string.look_tiem_anh_note, "Fujicolor Superia 400"),
    MUOT("muot", LookGroup.MONOCHROME, R.string.look_muot, R.string.look_muot_note, "Fuji Acros"),
    BAO_CHI("bao-chi", LookGroup.MONOCHROME, R.string.look_bao_chi, R.string.look_bao_chi_note, "Kodak Tri-X 400"),
    XAM_EM("xam-em", LookGroup.MONOCHROME, R.string.look_xam_em, R.string.look_xam_em_note, "Ilford HP5 Plus"),
    SACH("sach", LookGroup.MONOCHROME, R.string.look_sach, R.string.look_sach_note, "Kodak T-Max 100"),
    DEM_HAT("dem-hat", LookGroup.MONOCHROME, R.string.look_dem_hat, R.string.look_dem_hat_note, "Kodak T-Max P3200"),
    KICH_TINH("kich-tinh", LookGroup.MONOCHROME, R.string.look_kich_tinh, R.string.look_kich_tinh_note, "Leica Monochrome HC"),
    ANH_THEP("anh-thep", LookGroup.MONOCHROME, R.string.look_anh_thep, R.string.look_anh_thep_note, "Leica Silver"),
    SELEN("selen", LookGroup.MONOCHROME, R.string.look_selen, R.string.look_selen_note, "Leica Selenium"),
    NAU_CU("nau-cu", LookGroup.MONOCHROME, R.string.look_nau_cu, R.string.look_nau_cu_note, "Sepia"),
    LAM_PHO("lam-pho", LookGroup.MONOCHROME, R.string.look_lam_pho, R.string.look_lam_pho_note, "Cyanotype"),
    ;

    companion object {
        fun find(id: String): BuiltInLook? = entries.firstOrNull { it.id == id }
    }
}
