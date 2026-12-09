package com.theveloper.pixelplay.presentation.social

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.theveloper.pixelplay.data.social.web.SpotifyWebSession
import com.theveloper.pixelplay.data.social.web.WebPlayerSecret
import com.theveloper.pixelplay.data.spotify.mirror.MirrorTestReport
import com.theveloper.pixelplay.data.spotify.mirror.SpotifyMirror
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Developer mode: "Test Spotify sharing" and the friend feed's web-player secret. */
@HiltViewModel
class SpotifySharingDiagnosticsViewModel @Inject constructor(
    private val mirror: SpotifyMirror,
    private val webSession: SpotifyWebSession,
) : ViewModel() {
    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running.asStateFlow()

    private val _report = MutableStateFlow<MirrorTestReport?>(null)
    val report: StateFlow<MirrorTestReport?> = _report.asStateFlow()

    fun test() {
        if (_running.value) return
        viewModelScope.launch {
            _running.value = true
            _report.value = runCatching { mirror.runSelfTest() }.getOrNull()
            _running.value = false
        }
    }

    fun secretSummary(): String {
        val s = webSession.secret()
        val source = when {
            webSession.manualSecret() != null -> "manual"
            s == WebPlayerSecret.BUNDLED -> "bundled"
            else -> "found in the web player"
        }
        return "Friend feed secret: v${s.version} ($source)"
    }

    fun setManualSecret(version: String, secret: String) {
        val v = version.trim().toIntOrNull()
        webSession.setManualSecret(if (v != null && v > 0 && secret.isNotEmpty()) WebPlayerSecret(v, secret) else null)
    }
}

@Composable
fun SpotifySharingDiagnosticsCard(viewModel: SpotifySharingDiagnosticsViewModel = hiltViewModel()) {
    val running by viewModel.running.collectAsStateWithLifecycle()
    val report by viewModel.report.collectAsStateWithLifecycle()
    var version by remember { mutableStateOf("") }
    var secret by remember { mutableStateOf("") }
    var summary by remember { mutableStateOf(viewModel.secretSummary()) }

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Spotify sharing (developer)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                FilledTonalButton(onClick = viewModel::test, enabled = !running) { Text("Test Spotify sharing") }
                if (running) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            }
            report?.let { r ->
                Text(if (r.passed) "Passed: this phone shares silently." else "Not passed.", fontWeight = FontWeight.Medium)
                r.stages.forEach { stage ->
                    Text(
                        (if (stage.ok) "✓ " else "✗ ") + stage.name + (if (stage.detail.isNotBlank()) " — ${stage.detail}" else ""),
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
            Text(summary, style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(value = version, onValueChange = { version = it }, label = { Text("totpVer") }, singleLine = true)
            OutlinedTextField(value = secret, onValueChange = { secret = it }, label = { Text("Secret") }, singleLine = true)
            TextButton(onClick = {
                viewModel.setManualSecret(version, secret)
                summary = viewModel.secretSummary()
            }) { Text(if (version.isBlank() || secret.isBlank()) "Clear manual secret" else "Use this secret") }
        }
    }
}
