package com.alfred.camx.pose

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.alfred.camx.R
import com.alfred.camx.guidance.ModelPose
import com.alfred.camx.guidance.Posture

/** Hình người màu trắng, nên thẻ luôn tối dù chủ đề sáng hay tối. */
private val CARD = Color(0xFF262626)
private val HEART = Color(0xFFFF6B81)

private enum class PoseFilter(@get:StringRes val label: Int) {
    FAVORITES(R.string.pose_filter_favorites),
    ALL(R.string.pose_filter_all),
    STANDING(R.string.pose_filter_standing),
    SITTING(R.string.pose_filter_sitting),
    ;

    fun accepts(pose: ModelPose, favorites: Set<String>) = when (this) {
        FAVORITES -> pose.id in favorites
        ALL -> true
        STANDING -> pose.posture == Posture.STANDING
        SITTING -> pose.posture != Posture.STANDING
    }
}

/** Kho dáng: xem tất cả, đánh dấu yêu thích, chạm để chọn. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PoseGallery(
    library: List<ModelPose>,
    favorites: Set<String>,
    pickedId: String?,
    mirrored: Boolean,
    onPick: (ModelPose) -> Unit,
    onFavorite: (id: String, favorite: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        PoseGrid(library, favorites, pickedId, mirrored, onPick, onFavorite)
    }
}

@Composable
internal fun PoseGrid(
    library: List<ModelPose>,
    favorites: Set<String>,
    pickedId: String?,
    mirrored: Boolean,
    onPick: (ModelPose) -> Unit,
    onFavorite: (id: String, favorite: Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    var filter by rememberSaveable { mutableStateOf(if (favorites.isEmpty()) PoseFilter.ALL else PoseFilter.FAVORITES) }
    // Bỏ tim một dáng thì nó vẫn ở nguyên chỗ cho tới khi đổi bộ lọc, để lỡ tay còn bấm lại được.
    val shown = remember(filter, library) { library.filter { filter.accepts(it, favorites) } }
    Column(modifier) {
        Text(
            text = stringResource(R.string.pose_gallery),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()).selectableGroup().padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for (option in PoseFilter.entries) {
                FilterChip(selected = option == filter, onClick = { filter = option }, label = { Text(stringResource(option.label)) })
            }
        }
        if (shown.isEmpty()) {
            Text(
                text = stringResource(R.string.pose_no_favorites),
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.fillMaxWidth().padding(16.dp),
            )
        }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(104.dp),
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(start = 12.dp, top = 4.dp, end = 12.dp, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(shown, key = { it.id }) { pose ->
                GalleryCard(
                    pose = pose,
                    number = remember(library, pose) { library.indexOf(pose) + 1 },
                    favorite = pose.id in favorites,
                    picked = pose.id == pickedId,
                    mirrored = mirrored,
                    onPick = { onPick(pose) },
                    onFavorite = { onFavorite(pose.id, it) },
                )
            }
        }
    }
}

@Composable
private fun GalleryCard(
    pose: ModelPose,
    number: Int,
    favorite: Boolean,
    picked: Boolean,
    mirrored: Boolean,
    onPick: () -> Unit,
    onFavorite: (Boolean) -> Unit,
) {
    val shape = RoundedCornerShape(16.dp)
    val label = stringResource(if (pose.figure.fromBehind) R.string.pose_number_behind else R.string.pose_number, number)
    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(0.72f)
            .clip(shape)
            .background(CARD)
            .then(if (picked) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, shape) else Modifier),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .selectable(picked, role = Role.Button, onClick = onPick)
                .semantics { contentDescription = label },
        ) {
            PoseThumbnail(pose, mirrored, Modifier.fillMaxSize().padding(start = 10.dp, top = 12.dp, end = 10.dp, bottom = 10.dp))
        }
        FavoriteButton(favorite, number, onFavorite, Modifier.align(Alignment.TopEnd))
    }
}

@Composable
private fun FavoriteButton(favorite: Boolean, number: Int, onChange: (Boolean) -> Unit, modifier: Modifier) {
    IconToggleButton(checked = favorite, onCheckedChange = onChange, modifier = modifier) {
        FavoriteIcon(favorite, stringResource(if (favorite) R.string.pose_unfavorite_number else R.string.pose_favorite_number, number))
    }
}

@Composable
internal fun FavoriteIcon(favorite: Boolean, label: String, modifier: Modifier = Modifier) {
    Icon(
        painter = painterResource(if (favorite) R.drawable.ic_heart_filled else R.drawable.ic_heart),
        contentDescription = label,
        tint = if (favorite) HEART else Color.White,
        modifier = modifier,
    )
}
