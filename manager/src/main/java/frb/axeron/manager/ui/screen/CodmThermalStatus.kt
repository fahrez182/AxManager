package frb.axeron.manager.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import frb.axeron.manager.R
import frb.axeron.manager.codm.CodmThermal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun CodmThermalStatus() {
    val scope = rememberCoroutineScope()
    var reading by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<Int?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        FilledTonalButton(modifier = Modifier.fillMaxWidth(), enabled = !reading, onClick = {
            reading = true
            scope.launch {
                try {
                    status = withContext(Dispatchers.IO) { CodmThermal.readStatus() }
                } finally {
                    reading = false
                }
            }
        }) { Text(stringResource(R.string.codm_thermal_check)) }
        status?.let {
            val resource = when (it) {
                0 -> R.string.codm_thermal_none
                1 -> R.string.codm_thermal_light
                2 -> R.string.codm_thermal_moderate
                3 -> R.string.codm_thermal_severe
                4 -> R.string.codm_thermal_critical
                5 -> R.string.codm_thermal_emergency
                6 -> R.string.codm_thermal_shutdown
                else -> R.string.codm_thermal_unavailable
            }
            Text(stringResource(resource))
        }
    }
}
