package com.personalsecretary.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.personalsecretary.app.data.BalanceAnomaly
import com.personalsecretary.app.data.ExecutiveAnalyticsEngine
import com.personalsecretary.app.ui.theme.AccentGold
import com.personalsecretary.app.ui.theme.CardBorder
import com.personalsecretary.app.ui.theme.CardSurface
import com.personalsecretary.app.ui.theme.CardSurfaceElevated
import com.personalsecretary.app.ui.theme.CoralAccent
import com.personalsecretary.app.ui.theme.EmeraldAccent
import com.personalsecretary.app.ui.theme.TextMuted
import com.personalsecretary.app.ui.theme.TextPrimary
import com.personalsecretary.app.ui.theme.TextSecondary

@Composable
fun BalanceGapListSection(
    anomalies: List<BalanceAnomaly>,
    currencySymbol: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        anomalies.asReversed().forEach { anomaly ->
            val gapColor = if (anomaly.difference < 0.0) CoralAccent else EmeraldAccent
            val missingHint = if (anomaly.difference < 0.0) {
                "Possible missing debit"
            } else {
                "Possible missing credit"
            }
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = CardSurfaceElevated,
                border = BorderStroke(1.dp, CardBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = anomaly.dateIso.ifBlank { "Unknown date" },
                            style = MaterialTheme.typography.labelMedium,
                            color = AccentGold,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = ExecutiveAnalyticsEngine.formatSignedMoney(currencySymbol, anomaly.difference),
                            style = MaterialTheme.typography.labelMedium,
                            color = gapColor,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Text(
                        text = anomaly.description.ifBlank { "Unnamed transaction row" },
                        style = MaterialTheme.typography.bodySmall,
                        color = TextPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Expected ${ExecutiveAnalyticsEngine.formatMoney(currencySymbol, anomaly.expectedBalance)} · Recorded ${ExecutiveAnalyticsEngine.formatMoney(currencySymbol, anomaly.actualBalance)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary
                    )
                    Text(
                        text = "$missingHint — verify bank statement around this date",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted
                    )
                }
            }
        }
    }
}

@Composable
fun BalanceGapDetailsDialog(
    anomalies: List<BalanceAnomaly>,
    currencySymbol: String,
    onDismiss: () -> Unit,
    onOpenFinances: (() -> Unit)? = null,
    onAskAdvisor: (() -> Unit)? = null
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardSurface,
        icon = {
            Icon(
                imageVector = Icons.Default.Warning,
                contentDescription = null,
                tint = CoralAccent,
                modifier = Modifier.size(24.dp)
            )
        },
        title = {
            Text(
                text = "Balance Gap Alert (${anomalies.size})",
                style = MaterialTheme.typography.titleMedium,
                color = TextPrimary
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 380.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = "These Debit rows show a jump between the expected running balance (previous balance + credit − debit) and the recorded balance in your Day Book. Newest first:",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                Spacer(Modifier.height(10.dp))
                BalanceGapListSection(
                    anomalies = anomalies,
                    currencySymbol = currencySymbol
                )
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (onAskAdvisor != null) {
                    TextButton(onClick = {
                        onDismiss()
                        onAskAdvisor()
                    }) {
                        Text("Ask Advisor", color = AccentGold)
                    }
                }
                if (onOpenFinances != null) {
                    TextButton(onClick = {
                        onDismiss()
                        onOpenFinances()
                    }) {
                        Text("Finances", color = TextSecondary)
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) {
                Text("Close")
            }
        }
    )
}
