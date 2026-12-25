package com.personalsecretary.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.personalsecretary.app.data.ExecutiveSnapshot
import com.personalsecretary.app.data.SecretaryProfile
import com.personalsecretary.app.health.StepPermissionStatus
import com.personalsecretary.app.ui.components.AuroraHubTopBar
import com.personalsecretary.app.ui.components.AuroraPillSegmentBar
import com.personalsecretary.app.ui.theme.AccentGold
import com.personalsecretary.app.ui.theme.CardSurfaceElevated

enum class HubSubTab(val label: String) {
    STEPS("Body & Watch"),
    HABITS("Habits"),
    MUSIC("Music")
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
    onOpenSearch: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onRequestHealthConnectPermissions: () -> Unit,
    onRequestActivityRecognition: () -> Unit,
    onOpenColorOsBatterySettings: () -> Unit,
    onOpenHealthConnectSettings: () -> Unit,
    onOpenUsageAccessSettings: () -> Unit = {},
    onRefreshDigitalHabits: () -> Unit = {},
    onSyncOnePlusMusic: () -> Unit = {},
    onControlOnePlusMusic: (action: String, query: String?, sleepMinutes: Int?) -> Unit = { _, _, _ -> },
    onImportTakeoutHistory: () -> Unit = {},
    onDeleteDigitalActivityItem: (String) -> Unit = {},
    onClearDigitalActivityItems: () -> Unit = {},
    onAskClaraAboutHabits: (String) -> Unit = {},
    onSyncSteps: () -> Unit,
    onLogManualSteps: (Long) -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        AuroraHubTopBar(
            title = "Life & Wellness",
            subtitle = "Watch Vitals · Habits · OnePlus Music",
            onOpenSearch = onOpenSearch,
            onOpenSettings = onOpenSettings
        )

        AuroraPillSegmentBar(
            items = HubSubTab.entries,
            selectedItem = selectedSubTab,
            labelOf = { it.label },
            onSelect = onSelectSubTab,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
        )

        if (!statusToast.isNullOrBlank()) {
            Surface(
                color = CardSurfaceElevated,
                border = BorderStroke(0.75.dp, AccentGold.copy(alpha = 0.45f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                shape = RoundedCornerShape(14.dp)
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

            HubSubTab.MUSIC -> MusicHubTabContent(
                snapshot = snapshot,
                isSyncingMusic = isSyncingMusic,
                onSyncOnePlusMusic = onSyncOnePlusMusic,
                onControlMusic = onControlOnePlusMusic,
                onAskClaraAboutMusic = onAskClaraAboutHabits
            )
        }
    }
}
