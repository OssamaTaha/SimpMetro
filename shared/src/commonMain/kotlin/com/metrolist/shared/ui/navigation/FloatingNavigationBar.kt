@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.metrolist.shared.ui.navigation

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ShortNavigationBarDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.ui.components.focusOutline

val LocalFloatingNavBar = compositionLocalOf { false }

private val FloatingBarHeight = 64.dp
private val FloatingItemHeight = 48.dp
private val FloatingCompactItemHeight = 52.dp
private val FloatingBarShadow = 6.dp

@Composable
internal fun <T> FloatingNavigation(
    items: List<AdaptiveNavigationItem<T>>,
    selectedKey: T?,
    onSelect: (T) -> Unit,
    navigationVisible: Boolean,
    separateKey: T?,
    itemModifier: @Composable (T) -> Modifier,
    onBarHeightChanged: (Dp) -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    AnimatedVisibility(
        visible = navigationVisible,
        modifier = modifier,
        enter =
            expandVertically(
                animationSpec = spring(dampingRatio = 0.9f, stiffness = 700f),
                expandFrom = Alignment.Bottom,
            ),
        exit =
            shrinkVertically(
                animationSpec = spring(dampingRatio = 0.9f, stiffness = 700f),
                shrinkTowards = Alignment.Bottom,
            ),
    ) {
        FloatingNavigationBar(
            items = items,
            selectedKey = selectedKey,
            onSelect = onSelect,
            separateKey = separateKey,
            itemModifier = itemModifier,
            modifier =
                Modifier.onSizeChanged { size ->
                    onBarHeightChanged(with(density) { size.height.toDp() })
                },
        )
    }
}

@Composable
private fun <T> FloatingNavigationBar(
    items: List<AdaptiveNavigationItem<T>>,
    selectedKey: T?,
    onSelect: (T) -> Unit,
    separateKey: T?,
    itemModifier: @Composable (T) -> Modifier,
    modifier: Modifier = Modifier,
) {
    val pillItems = items.filter { it.key != separateKey }
    val separateItem = items.firstOrNull { it.key == separateKey }

    val liquidGlass = Settings.shared.enableLiquidGlass
    val barColor =
        if (liquidGlass) {
            MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.58f)
        } else {
            MaterialTheme.colorScheme.surfaceContainer
        }
    val glassBorder =
        if (liquidGlass) {
            BorderStroke(1.dp, Color.White.copy(alpha = 0.24f))
        } else {
            null
        }

    BoxWithConstraints(
        modifier =
            modifier
                .wrapContentWidth()
                .windowInsetsPadding(ShortNavigationBarDefaults.windowInsets)
                .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
    ) {
        val separateReservation = if (separateItem != null) FloatingBarHeight + 12.dp else 0.dp
        val pillMaxWidth = (maxWidth - separateReservation).coerceAtLeast(0.dp)
        val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        // Switch to stacked compact tabs on narrow screens so trailing items (e.g. Library) are never pushed off-screen.
        val compact = pillItems.isNotEmpty() && pillMaxWidth < (132f * fontScale).dp * pillItems.size

        Row(
            modifier = Modifier.wrapContentWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (pillItems.isNotEmpty()) {
                val pillSurfaceModifier =
                    if (compact) {
                        val targetWidth = ((92f * pillItems.size).dp).coerceAtLeast(180.dp).coerceAtMost(pillMaxWidth)
                        Modifier.width(targetWidth).height(FloatingBarHeight)
                    } else {
                        Modifier.wrapContentWidth().widthIn(max = pillMaxWidth).height(FloatingBarHeight)
                    }
                Surface(
                    modifier = pillSurfaceModifier,
                    shape = CircleShape,
                    color = barColor,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    border = glassBorder,
                    shadowElevation = if (liquidGlass) 12.dp else FloatingBarShadow,
                ) {
                    Row(
                        modifier =
                            if (compact) {
                                Modifier.fillMaxSize().padding(horizontal = 6.dp)
                            } else {
                                Modifier.wrapContentWidth().padding(horizontal = 8.dp)
                            },
                        horizontalArrangement = Arrangement.spacedBy(if (compact) 2.dp else 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        pillItems.forEach { item ->
                            FloatingNavigationItem(
                                item = item,
                                selected = item.key == selectedKey,
                                onClick = { onSelect(item.key) },
                                compact = compact,
                                modifier =
                                    if (compact) {
                                        Modifier.weight(1f).then(itemModifier(item.key))
                                    } else {
                                        Modifier.weight(1f, fill = false).then(itemModifier(item.key))
                                    },
                            )
                        }
                    }
                }
            }

            if (separateItem != null) {
                val selected = separateItem.key == selectedKey
                val container by animateColorAsState(
                    if (selected) {
                        MaterialTheme.colorScheme.secondaryContainer.copy(alpha = if (liquidGlass) 0.88f else 1f)
                    } else {
                        barColor
                    },
                    label = "floatingSearchContainer",
                )
                val content by animateColorAsState(
                    if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface,
                    label = "floatingSearchContent",
                )
                Surface(
                    onClick = { onSelect(separateItem.key) },
                    modifier = Modifier.size(FloatingBarHeight).then(itemModifier(separateItem.key)),
                    shape = CircleShape,
                    color = container,
                    contentColor = content,
                    border = glassBorder,
                    shadowElevation = if (liquidGlass) 12.dp else FloatingBarShadow,
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                        Icon(
                            imageVector = if (selected) separateItem.selectedIcon else separateItem.icon,
                            contentDescription = separateItem.label,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun <T> FloatingNavigationItem(
    item: AdaptiveNavigationItem<T>,
    selected: Boolean,
    onClick: () -> Unit,
    compact: Boolean,
    modifier: Modifier = Modifier,
) {
    val indicator by animateColorAsState(
        if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0f),
        label = "floatingItemIndicator",
    )
    val contentColor by animateColorAsState(
        if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
        label = "floatingItemContent",
    )
    val containerModifier =
        modifier
            .height(if (compact) FloatingCompactItemHeight else FloatingItemHeight)
            .clip(CircleShape)
            .background(indicator)
            .focusOutline(CircleShape)
            .selectable(
                selected = selected,
                onClick = onClick,
                role = Role.Tab,
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(),
            ).padding(horizontal = if (compact) 6.dp else 14.dp)

    if (compact) {
        Column(
            modifier = containerModifier,
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = if (selected) item.selectedIcon else item.icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = item.label,
                color = contentColor,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }
    } else {
        Row(
            modifier = containerModifier,
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = if (selected) item.selectedIcon else item.icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = item.label,
                color = contentColor,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
