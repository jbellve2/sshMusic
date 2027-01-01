package vicent.Bellver.sshmusic.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import vicent.Bellver.sshmusic.update.UpdateUiState

@Composable
fun UpdateDialog(
    state: UpdateUiState,
    onDismiss: () -> Unit,
    onRetryCheck: () -> Unit,
    onOpenPermissionSettings: () -> Unit,
    onRetryInstall: () -> Unit
) {
    when (state) {
        UpdateUiState.Hidden -> return
        UpdateUiState.Checking -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("Actualitzacions") },
            text = { Text("Comprovant l'última versió publicada a GitHub…") },
            confirmButton = {}
        )

        is UpdateUiState.UpToDate -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("Al dia") },
            text = {
                Text("Ja tens la última versió de sshMusic (v${state.currentVersion}).")
            },
            confirmButton = {
                TextButton(onClick = onDismiss) { Text("Tanca") }
            }
        )

        is UpdateUiState.Downloading -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("Actualitzant a la versió ${state.release.versionName}") },
            text = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    val percent = state.progressPercent
                    if (percent != null) {
                        Text("Descarregant l'APK… $percent%")
                    } else {
                        Text("Descarregant l'APK…")
                    }
                    Spacer(Modifier.height(12.dp))
                    if (percent != null) {
                        LinearProgressIndicator(
                            progress = { percent / 100f },
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                    if (state.release.notes.isNotBlank()) {
                        Spacer(Modifier.height(14.dp))
                        Text(
                            text = state.release.notes,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 8,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            },
            confirmButton = {}
        )

        is UpdateUiState.ReadyToInstall -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("Actualització descarregada") },
            text = {
                Text(
                    "S'ha obert l'instal·lador del sistema per instal·lar la versió " +
                        "${state.release.versionName}. Segueix les instruccions de la pantalla."
                )
            },
            confirmButton = {
                TextButton(onClick = onRetryInstall) { Text("Torna a obrir") }
            },
            dismissButton = {
                TextButton(onClick = onDismiss) { Text("Tanca") }
            }
        )

        is UpdateUiState.PermissionRequired -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("Cal permís d'instal·lació") },
            text = {
                Text(
                    "Per actualitzar sshMusic cal permetre la instal·lació d'aplicacions " +
                        "desconegudes per a aquesta app. Obre la configuració, activa el permís " +
                        "i torna a aquesta pantalla: la instal·lació continuarà automàticament."
                )
            },
            confirmButton = {
                TextButton(onClick = onOpenPermissionSettings) { Text("Obre la configuració") }
            },
            dismissButton = {
                TextButton(onClick = onDismiss) { Text("Tanca") }
            }
        )

        is UpdateUiState.Failed -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("No s'ha pogut actualitzar") },
            text = { Text(state.message) },
            confirmButton = {
                TextButton(onClick = onRetryCheck) { Text("Torna-ho a provar") }
            },
            dismissButton = {
                TextButton(onClick = onDismiss) { Text("Tanca") }
            }
        )
    }
}
