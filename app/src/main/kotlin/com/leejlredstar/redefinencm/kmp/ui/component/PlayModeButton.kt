package com.leejlredstar.redefinencm.kmp.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconToggleButtonColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.leejlredstar.redefinencm.kmp.i18n.strings
import com.leejlredstar.redefinencm.kmp.player.PlatformPlayer
import com.leejlredstar.redefinencm.kmp.ui.icon.AppIcons
import com.redstar.redefinencm.PlayMode

internal fun playModeIcon(mode: PlayMode?): ImageVector = when (mode) {
    PlayMode.LIST_LOOP, null -> AppIcons.Repeat
    PlayMode.SHUFFLE -> AppIcons.Shuffle
    PlayMode.SINGLE_LOOP -> AppIcons.RepeatOne
    PlayMode.AI -> AppIcons.HeartPulse
    PlayMode.FOCUS -> AppIcons.CenterFocus
    PlayMode.SEQUENTIAL -> AppIcons.PlaylistPlay
    PlayMode.INFINITE -> AppIcons.Infinite
}

/** One gesture owner: opening the native sheet must not also cycle mode on release. */
@Composable
internal fun PlayModeButton(
    player: PlatformPlayer,
    modifier: Modifier,
    colors: IconToggleButtonColors,
    shape: Shape = CircleShape,
    iconSize: Dp = 24.dp,
    interactionSource: MutableInteractionSource? = null,
    onReveal: () -> Unit = {},
) {
    val enabled = player.canChangeMode
    val mode = player.playMode
    val shuffled = mode == PlayMode.SHUFFLE
    val container = when {
        !enabled -> colors.disabledContainerColor
        shuffled -> colors.checkedContainerColor
        else -> colors.containerColor
    }
    val ink = when {
        !enabled -> colors.disabledContentColor
        shuffled -> colors.checkedContentColor
        else -> colors.contentColor
    }
    // A pending press belongs to the occurrence and mode that received DOWN, not its successor.
    key(player.selection, mode) {
        Box(
            modifier.clip(shape).background(container)
                .semantics { contentDescription = mode?.label ?: strings.playbackMode }
                .combinedClickable(
                    enabled = enabled,
                    role = Role.Button,
                    interactionSource = interactionSource,
                    onClickLabel = strings.changePlaybackMode,
                    onLongClickLabel = if (player.canOpenShuffleSettings) strings.openShuffleSettings else null,
                    onLongClick = if (player.canOpenShuffleSettings) {
                        { onReveal(); player.openShuffleSettings() }
                    } else null,
                    onClick = { onReveal(); player.changeMode() },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = playModeIcon(mode),
                contentDescription = null,
                modifier = Modifier.size(iconSize),
                tint = ink,
            )
        }
    }
}
