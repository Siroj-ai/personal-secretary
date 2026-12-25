package com.personalsecretary.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.WorkOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.personalsecretary.app.ui.theme.AccentGold
import com.personalsecretary.app.ui.theme.AccentGoldSoft
import com.personalsecretary.app.ui.theme.AuroraSapphire
import com.personalsecretary.app.ui.theme.CardBorder
import com.personalsecretary.app.ui.theme.CoralAccent
import com.personalsecretary.app.ui.theme.EmeraldAccent
import com.personalsecretary.app.ui.theme.GlassDockSurface
import com.personalsecretary.app.ui.theme.ObsidianBg
import com.personalsecretary.app.ui.theme.SkyAccent
import com.personalsecretary.app.ui.theme.TextMuted

enum class DockTab(val label: String, val icon: ImageVector) {
    HOME("Home", Icons.Default.Dashboard),
    WORK("Work", Icons.Default.WorkOutline),
    COMPANION("Clara", Icons.Default.AutoAwesome),
    MONEY("Money", Icons.Default.AccountBalanceWallet),
    LIFE("Life", Icons.Default.Favorite)
}

/**
 * Material 3 Expressive Floating Obsidian Aurora Glass Bottom Dock:
 * 4 crisp life pillars (`Home · Work · Money · Life`) anchored around a glowing center
 * `[✦]` Companion orb that summons Clara's conversational & voice hub from anywhere.
 */
@Composable
fun AuroraFloatingDock(
    selectedTab: DockTab,
    isSettingsOpen: Boolean,
    companionName: String,
    isCompanionSpeaking: Boolean,
    hasActiveAlert: Boolean,
    onSelectTab: (DockTab) -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 14.dp, vertical = 10.dp),
        contentAlignment = Alignment.BottomCenter
    ) {
        Surface(
            shape = RoundedCornerShape(30.dp),
            color = GlassDockSurface,
            border = BorderStroke(
                width = 0.85.dp,
                brush = Brush.horizontalGradient(
                    colors = listOf(
                        CardBorder.copy(alpha = 0.85f),
                        AccentGold.copy(alpha = 0.42f),
                        SkyAccent.copy(alpha = 0.35f),
                        CardBorder.copy(alpha = 0.85f)
                    )
                )
            ),
            shadowElevation = 14.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(66.dp)
                    .padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                DockPillarItem(
                    tab = DockTab.HOME,
                    selected = !isSettingsOpen && selectedTab == DockTab.HOME,
                    onClick = { onSelectTab(DockTab.HOME) },
                    modifier = Modifier.weight(1f)
                )
                DockPillarItem(
                    tab = DockTab.WORK,
                    selected = !isSettingsOpen && selectedTab == DockTab.WORK,
                    onClick = { onSelectTab(DockTab.WORK) },
                    modifier = Modifier.weight(1f)
                )

                // Center Glowing [✦] Digital Companion Orb
                val companionSelected = !isSettingsOpen && selectedTab == DockTab.COMPANION
                val orbSize by animateDpAsState(
                    targetValue = if (companionSelected || isCompanionSpeaking) 52.dp else 48.dp,
                    animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMedium),
                    label = "orb_size"
                )
                val ringColor = when {
                    isCompanionSpeaking -> EmeraldAccent
                    hasActiveAlert -> CoralAccent
                    companionSelected -> AccentGold
                    else -> SkyAccent
                }
                Box(
                    modifier = Modifier.weight(1.05f),
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        onClick = { onSelectTab(DockTab.COMPANION) },
                        shape = CircleShape,
                        color = ObsidianBg,
                        border = BorderStroke(1.6.dp, ringColor.copy(alpha = 0.85f)),
                        shadowElevation = 8.dp,
                        modifier = Modifier.size(orbSize)
                    ) {
                        Box(
                            modifier = Modifier
                                .background(
                                    Brush.linearGradient(
                                        colors = if (companionSelected) {
                                            listOf(AccentGold, Color(0xFFD19A3E))
                                        } else {
                                            listOf(
                                                AccentGold.copy(alpha = 0.28f),
                                                AuroraSapphire.copy(alpha = 0.34f)
                                            )
                                        }
                                    )
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.AutoAwesome,
                                contentDescription = "Ask $companionName",
                                tint = if (companionSelected) ObsidianBg else AccentGold,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }

                DockPillarItem(
                    tab = DockTab.MONEY,
                    selected = !isSettingsOpen && selectedTab == DockTab.MONEY,
                    onClick = { onSelectTab(DockTab.MONEY) },
                    modifier = Modifier.weight(1f)
                )
                DockPillarItem(
                    tab = DockTab.LIFE,
                    selected = !isSettingsOpen && selectedTab == DockTab.LIFE,
                    onClick = { onSelectTab(DockTab.LIFE) },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun DockPillarItem(
    tab: DockTab,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val contentColor by animateColorAsState(
        targetValue = if (selected) AccentGold else TextMuted,
        label = "dock_color"
    )
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(if (selected) AccentGoldSoft else Color.Transparent)
                .padding(horizontal = 12.dp, vertical = 4.dp),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = tab.icon,
                contentDescription = tab.label,
                tint = contentColor,
                modifier = Modifier.size(20.dp)
            )
        }
        Text(
            text = tab.label,
            style = MaterialTheme.typography.labelSmall,
            color = contentColor,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1
        )
    }
}
