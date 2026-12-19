package app.tabguard.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.tabguard.R

@Composable
fun SetupCard(
    state: MainState,
    onEnableService: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val running = state.serviceStatus == ServiceStatus.RUNNING
                Text(
                    stringResource(
                        when (state.serviceStatus) {
                            ServiceStatus.RUNNING -> R.string.setup_service_on
                            ServiceStatus.STUCK -> R.string.setup_service_stuck
                            ServiceStatus.OFF -> R.string.setup_service_off
                        },
                    ),
                    Modifier.weight(1f),
                    color = if (running) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
                )
                if (!running) Button(onClick = onEnableService) { Text(stringResource(R.string.setup_enable)) }
            }
            HorizontalDivider()
            Text(stringResource(R.string.local_filter_hint), style = MaterialTheme.typography.bodySmall)
        }
    }
}
