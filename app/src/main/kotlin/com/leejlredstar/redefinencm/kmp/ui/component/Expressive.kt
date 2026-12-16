// RedefineNCM_KMP@8c2cc52 (ui/component/Expressive.kt, ExpressivePageHeader.kt) — NPatch Android port, 2026-12-15. SPDX-License-Identifier: AGPL-3.0-only
package com.leejlredstar.redefinencm.kmp.ui.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.leejlredstar.redefinencm.kmp.i18n.strings
import com.leejlredstar.redefinencm.kmp.ui.theme.ContentAccentPalette

/** Shared dimensions for the app's Material 3 Expressive layout language. */
object ExpressiveLayout {
    val PageHorizontalPadding = 16.dp
    val PageVerticalPadding = 16.dp
    val SectionSpacing = 32.dp
    // Material segmented lists: separate the group silhouette from its tight inner joints.
    val ConnectedItemGap = 2.dp
    val ConnectedOuterCorner = 16.dp
    val ConnectedInnerCorner = 4.dp
    val FeatureCorner = 32.dp
    val MinimumTouchTarget = 48.dp
    val ReadingContentMaxWidth = 840.dp
    val BrowseContentMaxWidth = 1200.dp

    /**
     * Bottom inset reserved for the floating nav toolbar.
     *
     * The toolbar is an overlay, not a Scaffold `bottomBar`: content scrolls *underneath* it,
     * which is the point of a floating toolbar. Scaffold therefore contributes no bottom
     * padding of its own, so screens are handed this clearance instead: enough that the last
     * list item can be scrolled clear of the pill rather than being permanently hidden by it.
     */
    val FloatingNavClearance = 96.dp
}

/** App-specific timings for legacy choreography that does not yet use Material springs. */
object ExpressiveMotion {
    const val FastMillis = 120
    const val QuickMillis = 160
    const val ShortMillis = 180
    const val StandardMillis = 220
    const val MediumMillis = 260
    const val EmphasizedMillis = 280
    const val LongMillis = 320
    const val EnterDelayMillis = 60
    const val StaggerDelayMillis = 90
}

@Immutable
enum class ExpressiveStateTone {
    Neutral,
    Error,
}

/** Unified Material state panel for empty, error and informational screen states. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ExpressiveStatePanel(
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    tone: ExpressiveStateTone = ExpressiveStateTone.Neutral,
    accentPalette: ContentAccentPalette? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val isError = tone == ExpressiveStateTone.Error
    val containerColor = if (isError) scheme.errorContainer else scheme.surfaceContainerLow
    val contentColor = if (isError) scheme.onErrorContainer else scheme.onSurface
    val supportingContentColor = if (isError) scheme.onErrorContainer else scheme.onSurfaceVariant
    Surface(
        shape = MaterialTheme.shapes.largeIncreased,
        color = containerColor,
        contentColor = contentColor,
        modifier = modifier
            .fillMaxWidth()
            .semantics {
                liveRegion = LiveRegionMode.Polite
                stateDescription = if (isError) strings.errorStateDescription(title) else title
            },
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            icon?.let {
                ExpressiveFeatureIcon(
                    icon = it,
                    containerColor = if (isError) scheme.error else scheme.secondaryContainer,
                    contentColor = if (isError) scheme.onError else scheme.onSecondaryContainer,
                )
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleMediumEmphasized,
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = supportingContentColor,
                textAlign = TextAlign.Center,
            )
            if (actionLabel != null && onAction != null) {
                Button(
                    onClick = onAction,
                    modifier = Modifier.heightIn(min = ExpressiveLayout.MinimumTouchTarget),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = accentPalette?.accent ?: scheme.primary,
                        contentColor = accentPalette?.onAccent ?: scheme.onPrimary,
                    ),
                ) {
                    Text(actionLabel, style = MaterialTheme.typography.labelLargeEmphasized)
                }
            }
        }
    }
}

/** A lightweight in-place status, rather than a second hero competing with the page. */
@Composable
fun ExpressiveLoadingState(
    label: String,
    modifier: Modifier = Modifier,
    accentColor: Color = MaterialTheme.colorScheme.primary,
) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            LoadingIndicator(color = accentColor, modifier = Modifier.size(32.dp))
            Text(text = label, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** A decorative marker for an editorial panel or a status, not a second action. */
@Composable
internal fun ExpressiveFeatureIcon(
    icon: ImageVector,
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.tertiaryContainer,
    contentColor: Color = MaterialTheme.colorScheme.onTertiaryContainer,
) {
    Surface(
        modifier = modifier.size(48.dp),
        shape = MaterialTheme.shapes.large,
        color = containerColor,
        contentColor = contentColor,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null)
        }
    }
}
