package com.alfred.camx.pose

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.alfred.camx.R
import com.alfred.camx.guidance.PoseAction
import com.alfred.camx.guidance.PoseTip
import com.alfred.camx.guidance.Side

@Composable
fun poseTipText(tip: PoseTip): String {
    val side = tip.side ?: return stringResource(tip.action.text)
    return stringResource(tip.action.text, sideName(side), sideName(side.other))
}

@Composable
private fun sideName(side: Side): String =
    stringResource(if (side == Side.LEFT) R.string.side_left else R.string.side_right)

/** Câu nào cần bên thì %1$s là bên của người được chụp, %2$s là bên còn lại. */
@get:StringRes
private val PoseAction.text: Int
    get() = when (this) {
        PoseAction.LEAN -> R.string.tip_lean
        PoseAction.TURN -> R.string.tip_turn
        PoseAction.FACE_CAMERA -> R.string.tip_face_camera
        PoseAction.TURN_BACK -> R.string.tip_turn_back
        PoseAction.TILT_HEAD -> R.string.tip_tilt_head
        PoseAction.LIFT_HEAD -> R.string.tip_lift_head
        PoseAction.RAISE_HAND -> R.string.tip_raise_hand
        PoseAction.HAND_TO_FACE -> R.string.tip_hand_to_face
        PoseAction.HAND_ON_HIP -> R.string.tip_hand_on_hip
        PoseAction.HOLD_ELBOW -> R.string.tip_hold_elbow
        PoseAction.HAND_AWAY -> R.string.tip_hand_away
        PoseAction.ARM_OUT -> R.string.tip_arm_out
        PoseAction.RELAX_ARM -> R.string.tip_relax_arm
        PoseAction.BEND_ARM_UP -> R.string.tip_bend_arm_up
        PoseAction.BEND_ARM_ACROSS -> R.string.tip_bend_arm_across
        PoseAction.CROSS_LEG -> R.string.tip_cross_leg
        PoseAction.BEND_KNEE -> R.string.tip_bend_knee
        PoseAction.STRAIGHTEN_LEG -> R.string.tip_straighten_leg
        PoseAction.TUCK_LEG -> R.string.tip_tuck_leg
        PoseAction.EXTEND_LEG -> R.string.tip_extend_leg
    }
