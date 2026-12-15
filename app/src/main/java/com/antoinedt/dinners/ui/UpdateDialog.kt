package com.antoinedt.dinners.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.antoinedt.dinners.update.AppUpdater
import com.antoinedt.dinners.update.UpdateState

/** "Nouvelle version" → téléchargement → (autoriser l'installation) → écran d'installation d'Android. */
@Composable
fun UpdateDialog() {
    val context = LocalContext.current
    val state by AppUpdater.state.collectAsStateWithLifecycle()
    when (val s = state) {
        is UpdateState.Available -> AlertDialog(
            onDismissRequest = { AppUpdater.dismiss() },
            title = { Text("Mise à jour disponible") },
            text = {
                Text(
                    "Repas build ${s.build} est disponible (vous avez le build ${AppUpdater.currentBuild(context)}). " +
                        "Vos données sont conservées."
                )
            },
            confirmButton = { TextButton(onClick = { AppUpdater.update(context) }) { Text("Mettre à jour") } },
            dismissButton = { TextButton(onClick = { AppUpdater.dismiss() }) { Text("Plus tard") } },
        )
        is UpdateState.Downloading -> AlertDialog(
            onDismissRequest = {},
            title = { Text("Téléchargement du build ${s.build}…") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    LinearProgressIndicator(progress = { s.progress }, modifier = Modifier.fillMaxWidth())
                    Text("${(s.progress * 100).toInt()} %")
                }
            },
            confirmButton = {},
        )
        is UpdateState.NeedsPermission -> AlertDialog(
            onDismissRequest = { AppUpdater.dismiss() },
            title = { Text("Autoriser Repas à installer ses mises à jour") },
            text = {
                Text(
                    "Android le demande une seule fois : activez « Autoriser cette source » pour Repas, " +
                        "puis revenez. La mise à jour continue toute seule."
                )
            },
            confirmButton = { TextButton(onClick = { AppUpdater.openInstallPermission(context) }) { Text("Ouvrir les réglages") } },
            dismissButton = { TextButton(onClick = { AppUpdater.dismiss() }) { Text("Plus tard") } },
        )
        is UpdateState.Failed -> AlertDialog(
            onDismissRequest = { AppUpdater.dismiss() },
            title = { Text("Mise à jour") },
            text = { Text(s.message) },
            confirmButton = { TextButton(onClick = { AppUpdater.dismiss() }) { Text("OK") } },
        )
        else -> Unit
    }
}
