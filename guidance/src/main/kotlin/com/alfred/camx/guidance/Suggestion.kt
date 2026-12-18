package com.alfred.camx.guidance

/** Gợi ý bố cục, xếp theo thứ tự ưu tiên: gợi ý khai báo trước được hiện trước. */
enum class Suggestion {
    HEAD_AT_EDGE,
    HANDS_CUT,
    KNEES_CUT,
    FEET_CUT,
    LEANING_LEFT,
    LEANING_RIGHT,
    BACKLIT,

    /** Một bên mặt tối hẳn. Nguồn sáng ở bên này của màn hình, đã tính cả camera trước. */
    LIGHT_FROM_LEFT,
    LIGHT_FROM_RIGHT,
    TOO_MUCH_HEADROOM,

    /** Xoay máy theo hướng của người cầm máy, đã tính cả camera trước. */
    TURN_LEFT,
    TURN_RIGHT,
}

sealed interface Guidance {
    /** Chưa có gì để nói: chưa thấy người, hoặc đang chờ khung hình ổn định. */
    data object None : Guidance

    /** Có người trong khung và không luật nào bị vi phạm. */
    data object Good : Guidance
    data class Fix(val suggestion: Suggestion) : Guidance
}
