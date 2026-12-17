package com.alfred.camx

import android.Manifest
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import com.alfred.camx.guidance.Vec
import com.alfred.camx.guidance.scene.Composition
import com.alfred.camx.guidance.scene.CompositionKind
import com.alfred.camx.guidance.scene.Line
import com.alfred.camx.guidance.scene.SceneAction
import com.alfred.camx.guidance.scene.SceneAdvice
import com.alfred.camx.guidance.scene.SceneTarget
import com.alfred.camx.guidance.scene.StageAdvice
import com.alfred.camx.guidance.scene.StageMove
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith

/** Lớp vẽ và câu nhắc bố cục, với cảnh giả định vì camera của máy ảo chỉ có một cảnh. */
@RunWith(AndroidJUnit4::class)
class SceneUiTest {
    private val compose = createAndroidComposeRule<MainActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain
        .outerRule(GrantPermissionRule.grant(Manifest.permission.CAMERA))
        .around(compose)

    private fun show(content: @Composable () -> Unit) {
        compose.runOnUiThread { compose.activity.setContent { content() } }
        compose.waitForIdle()
    }

    private fun draw(advice: SceneAdvice, degrees: Int = 0, stage: StageAdvice? = null): PixelMap {
        show {
            Box(Modifier.fillMaxWidth().aspectRatio(3f / 4f).background(Color.Blue)) {
                SceneOverlay(SceneView(advice, degrees, if (degrees == 0) 3f / 4f else 4f / 3f), stage, Modifier.matchParentSize())
            }
        }
        return compose.onNodeWithTag(SCENE_OVERLAY_TAG).captureToImage().toPixelMap()
    }

    private fun PixelMap.at(x: Float, y: Float) = this[(x * width).toInt(), (y * height).toInt()]

    private fun Color.isNear(other: Color) =
        maxOf(abs(red - other.red), abs(green - other.green), abs(blue - other.blue)) < 0.1f

    /** Nét vẽ chỉ dày hai pixel trên máy ảo, nên tìm cả các pixel sát bên. */
    private fun PixelMap.shows(color: Color, x: Float, y: Float): Boolean {
        val (column, row) = (x * width).toInt() to (y * height).toInt()
        return (-2..2).any { dx -> (-2..2).any { dy -> this[column + dx, row + dy].isNear(color) } }
    }

    private val corridor = Composition.LeadingLines(1f, Vec(0.7f, 0.4f), listOf(Line(Vec(0f, 1f), Vec(0.6f, 0.5f))))

    @Test
    fun theDotIsWhereTheLinesMeetAndTurnsGreenInPlace() {
        val target = SceneTarget(0.5f, 0.4f)
        val off = draw(SceneAdvice(corridor, target, SceneAction.PAN_RIGHT, listOf(corridor.kind)))
        assertTrue(off.at(0.7f, 0.4f).isNear(AppTheme.FILM_GOLD.frameAccent))
        assertTrue(off.shows(AppTheme.FILM_GOLD.frameAccent, 0.3f, 0.75f))
        assertEquals(Color.Blue, off.at(0.1f, 0.1f))
        val done = draw(SceneAdvice(corridor, target, null, listOf(corridor.kind)))
        assertTrue(done.at(0.7f, 0.4f).isNear(FrameColors.Good))
    }

    /** Cầm ngang thì ảnh nằm ngang, nhưng màn hình vẫn khóa dọc, nên mọi đường phải xoay theo. */
    @Test
    fun theWaterLineTurnsWithThePhone() {
        val lake = Composition.Reflection(1f, axis = 0.6f)
        val advice = SceneAdvice(lake, SceneTarget(null, 0.5f), SceneAction.TILT_DOWN, listOf(lake.kind))
        val gold = AppTheme.FILM_GOLD.frameAccent
        val upright = draw(advice)
        assertTrue(listOf(0.1f, 0.5f, 0.9f).all { upright.shows(gold, it, 0.6f) })
        val turned = draw(advice, degrees = 90)
        val column = listOf(0.4f, 0.6f).filter { x -> listOf(0.1f, 0.5f, 0.9f).all { turned.shows(gold, x, it) } }
        assertEquals(listOf(0.4f), column)
    }

    /** Có người thì không còn chấm và vòng tròn cho người cầm máy, mà là vạch chỉ chỗ đứng cho người mẫu. */
    @Test
    fun withAPersonTheOverlayShowsWhereToStand() {
        val advice = SceneAdvice(corridor, SceneTarget(0.5f, 0.4f), SceneAction.PAN_RIGHT, listOf(corridor.kind))
        val gold = AppTheme.FILM_GOLD.frameAccent
        val off = draw(advice, stage = StageAdvice(corridor.kind, 0.25f, byHead = false, StageMove.LEFT, ready = false))
        fun PixelMap.column(color: Color, x: Float) = (5..95).count { shows(color, x, it / 100f) }
        assertTrue("Standing line is missing", off.column(Color.White, 0.25f) > 25)
        assertTrue(off.shows(gold, 0.3f, 0.75f))
        assertEquals(Color.Blue, off.at(0.7f, 0.4f))
        val ready = draw(advice, stage = StageAdvice(corridor.kind, 0.25f, byHead = false, null, ready = true))
        assertTrue("Not green", ready.column(FrameColors.Good, 0.25f) > 25)

        val sentences = mutableListOf<String?>()
        show {
            for (kind in CompositionKind.entries) {
                for (move in StageMove.entries) sentences += stageText(StageAdvice(kind, 0.3f, false, move, ready = false))
                sentences += stageText(StageAdvice(kind, 0.3f, false, null, ready = true))
            }
        }
        assertTrue("Người mẫu dịch sang trái ảnh, tới điểm tụ của đường" in sentences)
        assertTrue(sentences.filterNotNull().none { '%' in it } && null in sentences)
    }

    @Test
    fun everyKindCanBeDrawnNamedAndChosen() {
        val all = listOf(
            corridor to SceneTarget(0.5f, 0.4f),
            Composition.ParallelLines(1f, 0.1f, corridor.lines) to SceneTarget(null, null),
            Composition.Reflection(1f, 0.45f) to SceneTarget(null, 0.5f),
            Composition.Symmetry(1f, 0.45f) to SceneTarget(0.5f, null),
            Composition.GoldenRatio(1f, Vec(0.6f, 0.4f), null) to SceneTarget(0.7236f, 0.2764f),
            Composition.GoldenRatio(1f, null, 0.5f) to SceneTarget(null, 0.382f),
        )
        for ((composition, target) in all) {
            val drawn = draw(SceneAdvice(composition, target, SceneAction.PAN_LEFT, listOf(composition.kind)))
            val changed = (0 until drawn.width step 2).sumOf { x -> (0 until drawn.height step 2).count { drawn[x, it] != Color.Blue } }
            assertTrue("${composition.kind} draws $changed", changed > 100)
        }

        val sentences = mutableListOf<String>()
        var chosen: CompositionKind? = null
        show {
            for ((composition, target) in all) {
                for (action in SceneAction.entries + null) {
                    sentences += sceneAdviceText(SceneAdvice(composition, target, action, listOf(composition.kind)))
                }
            }
            SceneKinds(
                SceneAdvice(corridor, SceneTarget(0.5f, 0.4f), null, listOf(CompositionKind.LEADING_LINES, CompositionKind.SYMMETRY)),
                onChoose = { chosen = it },
            )
        }
        assertTrue(sentences.none { '%' in it || it.isBlank() })
        assertTrue("Xoay máy sang phải, đưa chấm vào vòng tròn" in sentences)
        assertTrue("Chúc máy xuống, cho hai đường trùng nhau" in sentences)
        compose.onNodeWithText(compose.activity.getString(R.string.scene_symmetry)).performClick()
        assertEquals(CompositionKind.SYMMETRY, chosen)
    }
}
