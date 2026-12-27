package io.github.agaruppa.miniscrm.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.agaruppa.miniscrm.ui.settings.MinisBottomSheet
import io.github.agaruppa.miniscrm.ui.settings.SectionHeader

internal fun formatTabOrderSummary(tabOrder: List<String>, pinnedTabs: List<String>): String {
    val pinned = MainTab.resolvePinned(pinnedTabs)
    val ordered = MainTab.resolveOrder(tabOrder, pinnedTabs)
    val preview = ordered.take(3).joinToString(", ") { it.label }
    return if (pinned.isNotEmpty()) {
        "Закреплено: ${pinned.size} · $preview…"
    } else {
        ordered.joinToString(", ") { it.label }
    }
}

@Composable
internal fun TabOrderSheet(
    tabOrder: List<String>,
    pinnedTabs: List<String>,
    onTogglePin: (MainTab) -> Unit,
    onMove: (MainTab, Int) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit,
) {
    val pinned = MainTab.resolvePinned(pinnedTabs)
    val ordered = MainTab.resolveOrder(tabOrder, pinnedTabs)
    val unpinned = ordered.filterNot { it in pinned }

    MinisBottomSheet(
        title = "Вкладки и порядок",
        subtitle = "Закрепите нужные разделы — они всегда будут в начале. Порядок меняется стрелками.",
        onDismiss = onDismiss,
    ) {
        if (pinned.isNotEmpty()) {
            SectionHeader("Закреплённые (${pinned.size})")
            pinned.forEachIndexed { index, tab ->
                TabOrderRow(
                    tab = tab,
                    isPinned = true,
                    canMoveUp = index > 0,
                    canMoveDown = index < pinned.lastIndex,
                    onTogglePin = { onTogglePin(tab) },
                    onMoveUp = { onMove(tab, -1) },
                    onMoveDown = { onMove(tab, 1) },
                )
            }
            if (unpinned.isNotEmpty()) {
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
            }
        }

        if (unpinned.isNotEmpty()) {
            SectionHeader(if (pinned.isNotEmpty()) "Остальные" else "Все вкладки")
            unpinned.forEachIndexed { index, tab ->
                TabOrderRow(
                    tab = tab,
                    isPinned = false,
                    canMoveUp = index > 0,
                    canMoveDown = index < unpinned.lastIndex,
                    onTogglePin = { onTogglePin(tab) },
                    onMoveUp = { onMove(tab, -1) },
                    onMoveDown = { onMove(tab, 1) },
                )
            }
        }

        Spacer(Modifier.height(14.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedButton(
                onClick = onReset,
                modifier = Modifier.weight(1f),
            ) {
                Text("Сбросить")
            }
            Button(
                onClick = onDismiss,
                modifier = Modifier.weight(1f),
            ) {
                Text("Готово")
            }
        }
    }
}

@Composable
private fun TabOrderRow(
    tab: MainTab,
    isPinned: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onTogglePin: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onTogglePin) {
            Icon(
                imageVector = if (isPinned) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                contentDescription = if (isPinned) "Открепить ${tab.label}" else "Закрепить ${tab.label}",
                tint = if (isPinned) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                },
                modifier = Modifier.size(20.dp),
            )
        }
        Spacer(Modifier.width(4.dp))
        Text(
            text = tab.label,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = if (isPinned) FontWeight.Medium else FontWeight.Normal,
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = onMoveUp, enabled = canMoveUp) {
            Icon(
                imageVector = Icons.Filled.KeyboardArrowUp,
                contentDescription = "Выше: ${tab.label}",
            )
        }
        IconButton(onClick = onMoveDown, enabled = canMoveDown) {
            Icon(
                imageVector = Icons.Filled.KeyboardArrowDown,
                contentDescription = "Ниже: ${tab.label}",
            )
        }
    }
}
