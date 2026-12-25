package com.personalsecretary.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.personalsecretary.app.data.ExecutiveSnapshot
import com.personalsecretary.app.data.SecretaryProfile
import com.personalsecretary.app.health.StepPermissionStatus
import com.personalsecretary.app.ui.theme.AccentGold
import com.personalsecretary.app.ui.theme.CardSurface
import com.personalsecretary.app.ui.theme.CardSurfaceElevated
import com.personalsecretary.app.ui.theme.TextSecondary

enum class HubSubTab(val label: String) {
    STEPS("Body & Watch"),
    HABITS("Digital Habits")
}

@Composable
fun HealthHubScreen(
    selectedSubTab: HubSubTab,
    onSelectSubTab: (HubSubTab) -> Unit,
    snapshot: ExecutiveSnapshot,
    profile: SecretaryProfile,
    stepPermissions: StepPermissionStatus,
    statusToast: String?,
    isImportingHabits: Boolean = false,
    isSyncingMusic: Boolean = false,
    onOpenSettings: () -> Unit = {},
    onRequestHealthConnectPermissions: () -> Unit,
    onRequestActivityRecognition: () -> Unit,
    onOpenColorOsBatterySettings: () -> Unit,
    onOpenHealthConnectSettings: () -> Unit,
    onOpenUsageAccessSettings: () -> Unit = {},
    onRefreshDigitalHabits: () -> Unit = {},
    onSyncOnePlusMusic: () -> Unit = {},
    onImportTakeoutHistory: () -> Unit = {},
    onDeleteDigitalActivityItem: (String) -> Unit = {},
    onClearDigitalActivityItems: () -> Unit = {},
    onAskClaraAboutHabits: (String) -> Unit = {},
    onSyncSteps: () -> Unit,
    onLogManualSteps: (Long) -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(CardSurface),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PrimaryTabRow(
                selectedTabIndex = selectedSubTab.ordinal,
                containerColor = CardSurface,
                contentColor = AccentGold,
                modifier = Modifier.weight(1f)
            ) {
                HubSubTab.entries.forEach { tab ->
                    Tab(
                        selected = selectedSubTab == tab,
                        onClick = { onSelectSubTab(tab) },
                        text = { Text(tab.label, style = MaterialTheme.typography.labelMedium, maxLines = 1) }
                    )
                }
            }
            IconButton(onClick = onOpenSettings) {
                Icon(
                    imageVector = Icons.Default.Settings,
                    contentDescription = "Open Settings",
                    tint = TextSecondary
                )
            }
        }

        if (!statusToast.isNullOrBlank()) {
            Surface(
                color = CardSurfaceElevated,
                border = BorderStroke(1.dp, AccentGold.copy(alpha = 0.45f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text(
                    text = statusToast,
                    style = MaterialTheme.typography.bodySmall,
                    color = AccentGold,
                    modifier = Modifier.padding(10.dp)
                )
            }
        }

        when (selectedSubTab) {
            HubSubTab.STEPS -> SamsungStyleStepsTabContent(
                snapshot = snapshot,
                profile = profile,
                stepPermissions = stepPermissions,
                onRequestHealthConnectPermissions = onRequestHealthConnectPermissions,
                onRequestActivityRecognition = onRequestActivityRecognition,
                onOpenColorOsBatterySettings = onOpenColorOsBatterySettings,
                onOpenHealthConnectSettings = onOpenHealthConnectSettings,
                onSyncSteps = onSyncSteps,
                onLogManualSteps = onLogManualSteps
            )

            HubSubTab.HABITS -> DigitalHabitsTabContent(
                snapshot = snapshot,
                profile = profile,
                isImportingHabits = isImportingHabits,
                isSyncingMusic = isSyncingMusic,
                onOpenUsageAccessSettings = onOpenUsageAccessSettings,
                onOpenAppInfoSettings = onOpenColorOsBatterySettings,
                onRefreshDigitalHabits = onRefreshDigitalHabits,
                onSyncOnePlusMusic = onSyncOnePlusMusic,
                onImportTakeoutHistory = onImportTakeoutHistory,
                onDeleteDigitalActivityItem = onDeleteDigitalActivityItem,
                onClearDigitalActivityItems = onClearDigitalActivityItems,
                onAskClaraAboutHabits = onAskClaraAboutHabits
            )
        }
    }
}
