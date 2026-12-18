package com.alfred.camx

import com.alfred.camx.camera.Lens
import com.alfred.camx.camera.VideoChoice
import com.alfred.camx.camera.VideoQuality
import com.alfred.camx.effects.Filter
import com.alfred.camx.effects.Framing
import com.alfred.camx.modes.CaptureMode
import com.alfred.camx.modes.BoothTrigger
import com.alfred.camx.modes.BoothOptions
import com.alfred.camx.modes.Creative
import com.alfred.camx.modes.Looks
import com.alfred.camx.modes.ModeState
import com.alfred.camx.modes.ProOptions
import com.alfred.camx.modes.VideoAbilities
import com.alfred.camx.modes.VideoOptions
import com.alfred.camx.modes.VideoStyle
import com.alfred.camx.modes.liveSettings
import com.alfred.camx.modes.photoLook
import com.alfred.camx.modes.plan
import com.alfred.camx.modes.shutterText
import com.alfred.camx.modes.timeText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraPlanTest {
    private val abilities = VideoAbilities(
        normal = listOf(
            VideoChoice(VideoQuality.HD, listOf(30)),
            VideoChoice(VideoQuality.FHD, listOf(24, 30, 60)),
            VideoChoice(VideoQuality.UHD, listOf(30, 60)),
        ),
        slow = listOf(VideoChoice(VideoQuality.HD, listOf(120, 240)), VideoChoice(VideoQuality.FHD, listOf(120))),
    )

    private fun video(options: VideoOptions, look: Boolean = false) =
        ModeState(mode = CaptureMode.VIDEO, video = options, abilities = abilities, videoLook = look).plan(Lens.BACK)

    @Test
    fun `chup anh thuong khong keo theo gi ca`() {
        val plan = ModeState().plan(Lens.BACK)
        assertNull(plan.video)
        assertFalse(plan.effects || plan.raw || plan.largePreview)
    }

    @Test
    fun `quay 4K 60 khung khi khong ve gi len hinh`() {
        val plan = video(VideoOptions(VideoQuality.UHD, fps = 60))
        assertEquals(VideoQuality.UHD to 60, plan.video!!.quality to plan.video.fps)
        assertFalse(plan.effects)
    }

    @Test
    fun `lam dep luc quay thi ha ve 1080p 30 khung`() {
        val plan = video(VideoOptions(VideoQuality.UHD, fps = 60), look = true)
        assertTrue(plan.effects)
        assertEquals(VideoQuality.FHD to 30, plan.video!!.quality to plan.video.fps)
    }

    @Test
    fun `may khong co 2K thi lay muc thap hon gan nhat`() {
        assertEquals(VideoQuality.FHD, video(VideoOptions(VideoQuality.QHD)).video!!.quality)
    }

    @Test
    fun `toc do may khong co thi ve 30`() {
        assertEquals(30, video(VideoOptions(VideoQuality.HD, fps = 60)).video!!.fps)
    }

    @Test
    fun `quay cham khong bao gio di kem hieu ung`() {
        val plan = video(VideoOptions(VideoQuality.UHD, fps = 240, style = VideoStyle.SLOW), look = true)
        assertFalse(plan.effects)
        assertTrue(plan.video!!.slowMotion)
        assertEquals(VideoQuality.FHD to 120, plan.video.quality to plan.video.fps)
    }

    @Test
    fun `quay nhanh van giu 4K`() {
        val options = VideoOptions(VideoQuality.UHD, style = VideoStyle.LAPSE)
        assertEquals(VideoQuality.UHD, video(options).video!!.quality)
        val state = ModeState(mode = CaptureMode.VIDEO, video = options)
        assertEquals(2160, state.liveSettings(Looks(), emptyList(), null).maxShortSide)
    }

    @Test
    fun `GPU hong thi khong mo hieu ung nua nhung anh van duoc xu ly`() {
        val state = ModeState(mode = CaptureMode.PORTRAIT, effectsBroken = true)
        assertFalse(state.plan(Lens.BACK).effects)
        assertFalse(state.photoLook(Looks()).isOff)
    }

    @Test
    fun `che do chuyen nghiep chi mo hieu ung khi can ve dau hieu`() {
        val state = ModeState(mode = CaptureMode.PRO)
        assertFalse(state.plan(Lens.BACK).effects)
        assertTrue(state.copy(pro = ProOptions(zebra = true, raw = true)).plan(Lens.BACK).let { it.effects && it.raw })
        assertTrue(state.photoLook(Looks()).isOff)
    }

    @Test
    fun `moi che do sang tao mo dung cach`() {
        fun plan(creative: Creative, films: Boolean = false) =
            ModeState(mode = CaptureMode.CREATIVE, creative = creative, creativeFilms = films)
        assertTrue(plan(Creative.DOLLY).films)
        assertEquals(Framing.DOLLY, plan(Creative.DOLLY).liveSettings(Looks(), emptyList(), null).framing)
        assertFalse(plan(Creative.CLONE, films = true).films)
        assertTrue(plan(Creative.MINIATURE, films = true).films)
        assertEquals(Filter.PLANET, plan(Creative.PLANET).photoLook(Looks()).filter)
        val stills = setOf(Creative.CLEAN_PLATE, Creative.GROUP, Creative.COPY, Creative.DAILY)
        assertTrue((Creative.entries - stills).all { plan(it).plan(Lens.BACK).effects })
        // Chụp nhiều tấm thật hay chỉ hiện ảnh mờ thì không cần vẽ gì lên khung ngắm.
        assertTrue(stills.none { plan(it).plan(Lens.BACK).effects })
        assertTrue(plan(Creative.COPY).guides)
    }

    @Test
    fun `photobooth luon ve len khung ngam va chi goi y dang khi doi dung dang`() {
        val timer = ModeState(mode = CaptureMode.BOOTH)
        assertTrue(timer.plan(Lens.FRONT).effects)
        assertFalse(timer.guides)
        assertTrue(timer.liveSettings(Looks(), emptyList(), null).watchEyes)
        val posed = timer.copy(booth = BoothOptions(trigger = BoothTrigger.POSE))
        assertTrue(posed.guides)
    }

    @Test
    fun `chup dem chi khi o che do anh va tat goi y`() {
        val night = ModeState(mode = CaptureMode.PHOTO, night = true)
        assertTrue(night.plan(Lens.BACK).night)
        assertFalse(night.guides)
        assertFalse(night.copy(mode = CaptureMode.PORTRAIT).plan(Lens.BACK).night)
    }

    @Test
    fun `quay hai camera chi khi may lam duoc`() {
        val wanted = ModeState(mode = CaptureMode.VIDEO, video = VideoOptions(dual = true))
        assertFalse(wanted.plan(Lens.BACK).dual)
        val able = wanted.copy(abilities = VideoAbilities(dual = true))
        assertTrue(able.plan(Lens.BACK).dual)
        assertFalse(able.plan(Lens.BACK).effects)
        assertFalse(able.copy(video = VideoOptions(dual = true, style = VideoStyle.LAPSE)).plan(Lens.BACK).dual)
    }

    @Test
    fun `cu chi va remote can thay nguoi ca khi quay thuong`() {
        val video = ModeState(mode = CaptureMode.VIDEO)
        assertFalse(video.plan(Lens.BACK).effects)
        val watched = video.copy(watchesPeople = true)
        assertTrue(watched.plan(Lens.BACK).effects)
        assertTrue(watched.liveSettings(Looks(), emptyList(), null).analyzes)
    }

    @Test
    fun `chu hien thoi luong va toc do`() {
        assertEquals("01:05", timeText(65))
        assertEquals("1:02:03", timeText(3723))
        assertEquals("1/250", shutterText(4_000_000))
        assertEquals("2″", shutterText(2_000_000_000))
        assertEquals("0.5″", shutterText(500_000_000))
    }
}
