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
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.platform.LocalContext
import app.tabguard.container
import app.tabguard.service.ModelState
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
            val running = state.serviceStatus == ServiceStatus.RUNNING
            Row(verticalAlignment = Alignment.CenterVertically) {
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
            val model = LocalContext.current.container.neural.state.collectAsState().value
            if (running && model != ModelState.IDLE) {
                Text(stringResource(if (model == ModelState.READY) R.string.neural_ready else R.string.neural_unavailable),
                    style = MaterialTheme.typography.bodySmall)
            }
            Text(stringResource(R.string.local_filter_hint), style = MaterialTheme.typography.bodySmall)
        }
    }
}
