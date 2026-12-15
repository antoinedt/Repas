package com.antoinedt.dinners.ui

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.antoinedt.dinners.DinnersViewModel
import com.antoinedt.dinners.drive.DriveSync
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInStatusCodes
import com.google.android.gms.common.api.ApiException
import java.time.Instant
import java.time.ZoneId

/**
 * Google Drive: the one-time question after the update, the status dialog from the menu, and the
 * Google sign-in and permission screens behind "Connecter".
 */
@Composable
fun DriveDialogs(vm: DinnersViewModel) {
    val status by vm.driveStatus.collectAsStateWithLifecycle()
    val ask by vm.askDrive.collectAsStateWithLifecycle()
    val show by vm.showDrive.collectAsStateWithLifecycle()
    val consent by vm.driveConsent.collectAsStateWithLifecycle()

    val signIn = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val task = GoogleSignIn.getSignedInAccountFromIntent(result.data)
        if (task.isSuccessful) {
            vm.connectDrive()
        } else {
            val code = (task.exception as? ApiException)?.statusCode
            val detail = code?.takeIf { it != GoogleSignInStatusCodes.SIGN_IN_CANCELLED }
                ?.let { " (code $it : ${GoogleSignInStatusCodes.getStatusCodeString(it)})" } ?: "."
            vm.driveSignInFailed(detail)
        }
    }
    val consentLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) vm.connectDrive()
        else vm.driveSignInFailed(" : accès à Google Drive refusé.")
    }
    LaunchedEffect(consent) {
        consent?.let {
            vm.driveConsentShown()
            consentLauncher.launch(it)
        }
    }
    val connect = { signIn.launch(vm.driveSignInIntent()) }

    if (ask && !status.enabled) {
        AlertDialog(
            onDismissRequest = vm::driveAsked,
            title = { Text("Copie dans Google Drive") },
            text = {
                Text(
                    "Repas peut garder une copie de toutes vos données (recettes, repas, alcool) dans un dossier " +
                        "« ${DriveSync.FOLDER_NAME} » de votre Google Drive, mise à jour après chaque modification. " +
                        "Rien n'est effacé du téléphone. Votre clé API reste sur le téléphone."
                )
            },
            confirmButton = { TextButton(onClick = { vm.driveAsked(); connect() }) { Text("Connecter") } },
            dismissButton = { TextButton(onClick = vm::driveAsked) { Text("Plus tard") } },
        )
    }

    if (show) {
        AlertDialog(
            onDismissRequest = vm::closeDriveDialog,
            title = { Text("Google Drive") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (status.enabled) {
                        Text("Connecté : ${status.email ?: "compte Google"}")
                        Text(
                            "Dossier « ${DriveSync.FOLDER_NAME} » : ${DriveSync.DATA_FILE}, et une copie par jour dans " +
                                "« ${DriveSync.HISTORY_FOLDER} ».",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            if (status.lastSync > 0) "Dernière copie : ${formatTime(status.lastSync)}"
                            else "Pas encore de copie.",
                        )
                    } else {
                        Text(
                            "Pas connecté. Une fois connecté, toutes vos données (recettes, repas, alcool) sont copiées " +
                                "dans un dossier « ${DriveSync.FOLDER_NAME} » de votre Google Drive. Ce qui est déjà dans " +
                                "ce dossier est ajouté au téléphone, rien n'est effacé."
                        )
                    }
                    status.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = {
                if (status.enabled) {
                    TextButton(onClick = { vm.syncDriveNow(); vm.closeDriveDialog() }) { Text("Copier maintenant") }
                } else {
                    TextButton(onClick = { vm.closeDriveDialog(); connect() }) { Text("Connecter") }
                }
            },
            dismissButton = {
                if (status.enabled) {
                    TextButton(onClick = { vm.disconnectDrive(); vm.closeDriveDialog() }) { Text("Déconnecter") }
                } else {
                    TextButton(onClick = vm::closeDriveDialog) { Text("Fermer") }
                }
            },
        )
    }
}

private fun formatTime(millis: Long): String =
    Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).format(frDate("d MMMM 'à' HH:mm"))
