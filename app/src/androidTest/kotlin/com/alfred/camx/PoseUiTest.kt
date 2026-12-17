package com.alfred.camx

import android.Manifest
import android.graphics.Bitmap
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import com.alfred.camx.analysis.BrightnessMap
import com.alfred.camx.analysis.PoseFrame
import com.alfred.camx.analysis.PoseJoint
import com.alfred.camx.analysis.PoseLandmark
import com.alfred.camx.guidance.BodyPart
import com.alfred.camx.guidance.Figure
import com.alfred.camx.guidance.ModelPose
import com.alfred.camx.guidance.PoseAction
import com.alfred.camx.guidance.PoseLibrary
import com.alfred.camx.guidance.PoseProgress
import com.alfred.camx.guidance.PoseTip
import com.alfred.camx.guidance.Posture
import com.alfred.camx.guidance.Side
import com.alfred.camx.guidance.Vec
import com.alfred.camx.guidance.rankPoses
import com.alfred.camx.pose.FavoritePoses
import com.alfred.camx.pose.POSE_GHOST_TAG
import com.alfred.camx.pose.PoseGhost
import com.alfred.camx.pose.PoseGrid
import com.alfred.camx.pose.PosePicker
import com.alfred.camx.pose.poseTipText
import kotlin.math.abs
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith

/** Giao diện gợi ý dáng, với người giả định vì camera của máy ảo không có ai. */
@RunWith(AndroidJUnit4::class)
class PoseUiTest {
    private val compose = createAndroidComposeRule<MainActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain
        .outerRule(GrantPermissionRule.grant(Manifest.permission.CAMERA))
        .around(compose)

    private val library by lazy {
        compose.activity.assets.open(PoseLibrary.ASSET).bufferedReader().useLines { PoseLibrary.parse(it) }
    }

    private fun show(content: @Composable () -> Unit) {
        compose.runOnUiThread { compose.activity.setContent { content() } }
        compose.waitForIdle()
    }

    /** Khung hình mà người trong đó đứng đúng như [figure], hông ở giữa ảnh. */
    private fun frameOf(figure: Figure): PoseFrame {
        val aspect = 3f / 4f
        val torso = 0.22f
        val points = Array(33) { PoseLandmark(0.5f, 0.5f, 0f) }
        fun put(joint: Int, at: Vec) {
            points[joint] = PoseLandmark((aspect / 2 + at.x * torso) / aspect, 0.48f + at.y * torso, 1f)
        }
        for (joint in listOf(PoseJoint.NOSE, PoseJoint.LEFT_EYE, PoseJoint.RIGHT_EYE, PoseJoint.LEFT_EAR, PoseJoint.RIGHT_EAR)) {
            put(joint, figure.face)
        }
        for (joint in listOf(PoseJoint.MOUTH_LEFT, PoseJoint.MOUTH_RIGHT)) put(joint, figure.face + Vec(0f, 0.12f))
        for ((side, joints) in mapOf(Side.LEFT to LEFT_JOINTS, Side.RIGHT to RIGHT_JOINTS)) {
            val own = figure[side]
            listOf(own.shoulder, own.elbow, own.wrist, own.hip, own.knee, own.ankle).zip(joints).forEach { (at, joint) -> put(joint, at) }
        }
        val blank = BrightnessMap.from(Bitmap.createBitmap(30, 40, Bitmap.Config.ARGB_8888))
        return PoseFrame(points.toList(), 0, aspect, blank, capturedAtNanos = 0, detectedAtNanos = 0)
    }

    private fun PixelMap.at(x: Float, y: Float) = this[(x * width).toInt(), (y * height).toInt()]

    private fun Color.isNear(other: Color) =
        maxOf(abs(red - other.red), abs(green - other.green), abs(blue - other.blue)) < 0.08f

    private fun PixelMap.count(color: Color): Int =
        (0 until width step 2).sumOf { x -> (0 until height step 2).count { y -> this[x, y].isNear(color) } }

    @Test
    fun ghostIsAnOutlineThatHighlightsThePartToFix() {
        val goal = library.first { it.id == "coco-472610" }
        val progress = MutableStateFlow<PoseProgress?>(
            PoseProgress(PoseTip(BodyPart.LEFT_ARM, PoseAction.HAND_ON_HIP, Side.LEFT), 0.5f),
        )
        show {
            Box(Modifier.fillMaxWidth().aspectRatio(3f / 4f).background(Color.Blue)) {
                PoseGhost(goal, MutableStateFlow(frameOf(goal.figure)), progress, mirrored = false, Modifier.matchParentSize())
            }
        }
        val ghost = compose.onNodeWithTag(POSE_GHOST_TAG)
        val fixing = ghost.captureToImage().toPixelMap()
        assertTrue("No outline", fixing.count(Color.White) > 100)
        // Giữa thân vẫn phải nhìn xuyên qua được, còn góc khung hình thì không bị vẽ lên.
        assertTrue("Torso hides the person", fixing.at(0.5f, 0.4f).let { it.blue > 0.9f && it.red < 0.35f })
        assertEquals(Color.Blue, fixing.at(0.03f, 0.03f))
        // Tay trái của người mẫu nằm bên phải ảnh và được tô màu nhấn.
        val elbow = goal.figure.left.elbow
        val arm = fixing.at(0.5f + elbow.x * 0.22f / 0.75f, 0.48f + elbow.y * 0.22f)
        assertTrue("Arm is $arm", arm.red > 0.7f && arm.blue < 0.5f)

        compose.runOnUiThread { progress.value = PoseProgress(null, 1f) }
        compose.waitForIdle()
        val matched = ghost.captureToImage().toPixelMap()
        assertTrue("Outline is not green", matched.count(FrameColors.Good) > 100 && matched.count(Color.White) < 20)
    }

    @Test
    fun frontCameraMirrorsTheGhost() {
        val goal = library.first { it.id == "coco-472610" }
        val frame = MutableStateFlow(frameOf(goal.figure))
        val progress = MutableStateFlow<PoseProgress?>(null)
        fun capture(mirrored: Boolean): PixelMap {
            show {
                Box(Modifier.fillMaxWidth().aspectRatio(3f / 4f).background(Color.Blue)) {
                    PoseGhost(goal, frame, progress, mirrored, Modifier.matchParentSize())
                }
            }
            return compose.onNodeWithTag(POSE_GHOST_TAG).captureToImage().toPixelMap()
        }
        val back = capture(mirrored = false)
        val front = capture(mirrored = true)
        var same = 0
        var total = 0
        for (x in 0 until back.width step 4) {
            for (y in 0 until back.height step 4) {
                total++
                if (back[x, y].isNear(front[back.width - 1 - x, y])) same++
            }
        }
        assertTrue("$same of $total", same > 0.97 * total)
    }

    @Test
    fun pickingFlippingAndClearingAPose() {
        val ranked = rankPoses(library, library.first().figure)
        var choice by mutableStateOf(PoseChoice(suggestions = ranked.take(3)))
        var asked = 0
        var browsed = 0
        var favorites by mutableStateOf(emptySet<String>())
        show {
            PosePicker(
                choice = choice,
                count = 3,
                mirrored = false,
                quarterTurn = 0,
                favorite = choice.picked?.id in favorites,
                onPick = { pose: ModelPose? -> choice = choice.copy(picked = pose) },
                onFavorite = { id, favorite -> favorites = if (favorite) favorites + id else favorites - id },
                onMore = { asked++ },
                onBrowse = { browsed++ },
            )
        }
        val activity = compose.activity
        compose.onNodeWithText(activity.getString(R.string.pose_more)).performClick()
        assertEquals(1, asked)
        compose.onNodeWithText(activity.getString(R.string.pose_browse)).performClick()
        assertEquals(1, browsed)
        compose.onNodeWithContentDescription(activity.getString(R.string.pose_choose, 2)).performClick()
        compose.waitForIdle()
        assertEquals(ranked[1].id, choice.picked?.id)
        compose.onAllNodesWithContentDescription(activity.getString(R.string.pose_choose, 1)).assertCountEquals(0)

        compose.onNodeWithContentDescription(activity.getString(R.string.pose_favorite)).performClick()
        compose.waitForIdle()
        assertEquals(setOf(ranked[1].id), favorites)
        compose.onNodeWithContentDescription(activity.getString(R.string.pose_unfavorite)).performClick()
        compose.waitForIdle()
        assertTrue(favorites.isEmpty())

        val before = choice.picked!!.figure.left.wrist
        compose.onNodeWithText(activity.getString(R.string.pose_flip)).performClick()
        compose.waitForIdle()
        assertEquals(-before.x, choice.picked!!.figure.right.wrist.x, 0.001f)

        compose.onNodeWithText(activity.getString(R.string.pose_change)).performClick()
        compose.waitForIdle()
        assertEquals(null, choice.picked)
    }

    @Test
    fun galleryFiltersAndMarksFavorites() {
        val activity = compose.activity
        val seated = library.filter { it.posture != Posture.STANDING }
        var favorites by mutableStateOf(setOf(library[0].id, library[1].id))
        var picked: ModelPose? = null
        show {
            CamXTheme(AppTheme.FILM_GOLD) {
                PoseGrid(
                    library = library,
                    favorites = favorites,
                    pickedId = library[1].id,
                    mirrored = false,
                    onPick = { picked = it },
                    onFavorite = { id, favorite -> favorites = if (favorite) favorites + id else favorites - id },
                    modifier = Modifier.background(Color.Black),
                )
            }
        }
        fun card(number: Int) = compose.onNodeWithContentDescription(activity.getString(R.string.pose_number, number))

        // Mở ra là danh sách yêu thích.
        card(1).assertExists()
        card(3).assertDoesNotExist()
        compose.onNodeWithContentDescription(activity.getString(R.string.pose_unfavorite_number, 1)).performClick()
        compose.waitForIdle()
        assertEquals(setOf(library[1].id), favorites)
        // Lỡ tay bỏ tim thì dáng vẫn còn đó để bấm lại.
        compose.onNodeWithContentDescription(activity.getString(R.string.pose_favorite_number, 1)).assertExists()

        compose.onNodeWithText(activity.getString(R.string.pose_filter_sitting)).performClick()
        compose.waitForIdle()
        card(library.indexOf(seated.first()) + 1).performClick()
        assertEquals(seated.first().id, picked?.id)
    }

    @Test
    fun favoritesAreRemembered() {
        val store = FavoritePoses(compose.activity)
        val starters = library.filter { it.starter }.map { it.id }.toSet()
        assertEquals(starters, store.load(library))
        val (starter, other) = library.first { it.starter }.id to library.first { !it.starter }.id
        store.set(starter, false)
        store.set(other, true)
        assertEquals(starters - starter + other, FavoritePoses(compose.activity).load(library))
        store.set(starter, true)
        store.set(other, false)
        assertEquals(starters, FavoritePoses(compose.activity).load(library))
    }

    @Test
    fun everyTipIsACompleteSentence() {
        val sentences = mutableMapOf<PoseTip, String>()
        show {
            for (action in PoseAction.entries) {
                for (side in Side.entries) {
                    val tip = PoseTip(BodyPart.TORSO, action, side)
                    sentences[tip] = poseTipText(tip)
                }
            }
        }
        assertEquals(PoseAction.entries.size * 2, sentences.size)
        assertEquals("Tay trái chống hông", sentences[PoseTip(BodyPart.TORSO, PoseAction.HAND_ON_HIP, Side.LEFT)])
        assertEquals(
            "Chùng gối phải, dồn người sang chân trái",
            sentences[PoseTip(BodyPart.TORSO, PoseAction.BEND_KNEE, Side.RIGHT)],
        )
        assertTrue(sentences.values.none { '%' in it })
    }

    @Test
    fun theToggleIsRemembered() {
        val toggle = hasText(compose.activity.getString(R.string.poses))
        compose.waitUntil(TIMEOUT_MILLIS) { compose.onAllNodes(toggle).fetchSemanticsNodes().isNotEmpty() }
        val before = CameraSettingsStore(compose.activity).load().poses
        compose.onNode(toggle).performClick()
        compose.waitForIdle()
        assertNotEquals(before, CameraSettingsStore(compose.activity).load().poses)
        compose.onNode(toggle).performClick()
        compose.waitForIdle()
        assertEquals(before, CameraSettingsStore(compose.activity).load().poses)
    }

    private companion object {
        const val TIMEOUT_MILLIS = 60_000L
        val LEFT_JOINTS = listOf(
            PoseJoint.LEFT_SHOULDER,
            PoseJoint.LEFT_ELBOW,
            PoseJoint.LEFT_WRIST,
            PoseJoint.LEFT_HIP,
            PoseJoint.LEFT_KNEE,
            PoseJoint.LEFT_ANKLE,
        )
        val RIGHT_JOINTS = listOf(
            PoseJoint.RIGHT_SHOULDER,
            PoseJoint.RIGHT_ELBOW,
            PoseJoint.RIGHT_WRIST,
            PoseJoint.RIGHT_HIP,
            PoseJoint.RIGHT_KNEE,
            PoseJoint.RIGHT_ANKLE,
        )
    }
}
