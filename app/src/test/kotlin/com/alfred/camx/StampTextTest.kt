package com.alfred.camx

import com.alfred.camx.stamp.DateStyle
import com.alfred.camx.stamp.ShotInfo
import com.alfred.camx.stamp.Stamp
import com.alfred.camx.stamp.StampField
import com.alfred.camx.stamp.StampStyle
import com.alfred.camx.stamp.StampText
import com.alfred.camx.stamp.formatCoordinates
import com.alfred.camx.stamp.parseAngle
import java.time.LocalDate
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StampTextTest {
    private val info = ShotInfo(
        date = LocalDate.of(2026, 12, 6),
        time = LocalTime.of(8, 5),
        place = " Đà Lạt ",
        latitude = 21.0285,
        longitude = -105.8542,
        shot = "24 mm",
        text = "Chuyến đi",
    )

    @Test
    fun locationStaysHiddenUntilItIsTurnedOn() {
        val text = StampText(Stamp(style = StampStyle.STRIP), info)
        assertEquals("", text.place)
        assertEquals("", text.coordinates)
        assertEquals("", text.text)
        assertEquals("06.12.2026  08:05", text.moment)
        assertFalse(Stamp(style = StampStyle.STRIP).showsLocation)
        val fields = setOf(StampField.PLACE, StampField.COORDINATES)
        assertTrue(Stamp(style = StampStyle.STRIP, fields = fields).showsLocation)
        // Kiểu ngày phim không in địa điểm dù đang bật.
        assertFalse(Stamp(style = StampStyle.FILM_DATE, fields = fields).showsLocation)
    }

    @Test
    fun turnedOnFieldsWithoutDataPrintNothing() {
        val text = StampText(Stamp(fields = StampField.entries.toSet()), ShotInfo())
        assertEquals("", text.moment + text.filmMoment + text.coordinates + text.device + text.shot)
    }

    @Test
    fun formatsDatesAndCoordinates() {
        assertEquals("'26 12 06  08:05", StampText(Stamp(), info).filmMoment)
        assertEquals("2026-12-06", DateStyle.ISO.format(info.date!!))
        assertEquals("21°01′43″N 105°51′15″W", formatCoordinates(21.0285, -105.8542))
        assertEquals("1°00′00″S 0°00′00″E", formatCoordinates(-0.99999, 0.0))
    }

    @Test
    fun readsTypedCoordinates() {
        assertEquals(21.5, parseAngle(" 21,5 ", 90.0)!!, 0.0)
        assertNull(parseAngle("200", 90.0))
        assertNull(parseAngle("abc", 90.0))
        assertNull(parseAngle("", 90.0))
        assertNull(parseAngle("NaN", 90.0))
    }
}
