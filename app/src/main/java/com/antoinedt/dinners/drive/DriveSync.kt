package com.antoinedt.dinners.drive

import android.content.Context
import com.antoinedt.dinners.IdeaStore
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInAccount
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.Scope
import com.google.api.client.googleapis.extensions.android.gms.auth.GoogleAccountCredential
import com.google.api.client.http.ByteArrayContent
import com.google.api.client.http.javanet.NetHttpTransport
import com.google.api.client.json.gson.GsonFactory
import com.google.api.services.drive.Drive
import com.google.api.services.drive.DriveScopes
import com.google.api.services.drive.model.File as DriveFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.time.LocalDate

/**
 * The copy of Repas's data in Google Drive, in a "Repas" folder of My Drive:
 *
 * - `repas-donnees.json` – everything (recipes, dinners, drinks), rewritten after each change.
 *   Same format as "Exporter la sauvegarde", so it can be imported on any phone.
 * - `historique/repas-AAAA-MM-JJ.json` – one copy per day, never deleted, so an earlier day can
 *   always be recovered.
 *
 * Only the `drive.file` permission is asked: the app sees the files it created, nothing else.
 * The Anthropic API key is never written to Drive.
 */
object DriveSync {
    const val FOLDER_NAME = "Repas"
    const val DATA_FILE = "repas-donnees.json"
    const val HISTORY_FOLDER = "historique"
    private const val FOLDER_MIME = "application/vnd.google-apps.folder"
    private const val JSON_MIME = "application/json"

    val scope = Scope(DriveScopes.DRIVE_FILE)

    fun signInOptions(): GoogleSignInOptions =
        GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
            .requestEmail()
            .requestScopes(scope)
            .build()

    /** The signed-in Google account, if it gave Drive access. */
    fun account(context: Context): GoogleSignInAccount? =
        GoogleSignIn.getLastSignedInAccount(context)?.takeIf { GoogleSignIn.hasPermissions(it, scope) }

    private fun drive(context: Context): Drive {
        val account = account(context)?.account ?: error("pas connecté à Google Drive")
        val credential = GoogleAccountCredential.usingOAuth2(context, listOf(DriveScopes.DRIVE_FILE))
            .also { it.selectedAccount = account }
        return Drive.Builder(NetHttpTransport(), GsonFactory.getDefaultInstance(), credential)
            .setApplicationName("Repas")
            .build()
    }

    /** Contents of `repas-donnees.json` in Drive, or null when there is none yet. */
    suspend fun download(context: Context): String? = withContext(Dispatchers.IO) {
        val drive = drive(context)
        val folder = findFolder(drive, FOLDER_NAME, "root") ?: return@withContext null
        val id = findFile(drive, DATA_FILE, folder) ?: return@withContext null
        ByteArrayOutputStream().also { drive.files().get(id).executeMediaAndDownloadTo(it) }.toString(Charsets.UTF_8.name())
    }

    /** Writes [json] as `repas-donnees.json` and as today's copy in `historique`. */
    suspend fun upload(context: Context, json: String, today: LocalDate = LocalDate.now()) = withContext(Dispatchers.IO) {
        val drive = drive(context)
        val store = IdeaStore(context)
        val folder = store.driveFolderId?.takeIf { exists(drive, it) }
            ?: (findFolder(drive, FOLDER_NAME, "root") ?: createFolder(drive, FOLDER_NAME, "root"))
                .also { store.driveFolderId = it }
        writeFile(drive, folder, DATA_FILE, json)
        val history = findFolder(drive, HISTORY_FOLDER, folder) ?: createFolder(drive, HISTORY_FOLDER, folder)
        writeFile(drive, history, "repas-$today.json", json)
    }

    private fun exists(drive: Drive, id: String): Boolean = runCatching {
        drive.files().get(id).setFields("id, trashed").execute().trashed != true
    }.getOrDefault(false)

    private fun query(drive: Drive, q: String): String? =
        drive.files().list().setQ(q).setSpaces("drive").setFields("files(id)").setPageSize(1)
            .execute().files?.firstOrNull()?.id

    private fun escape(name: String) = name.replace("\\", "\\\\").replace("'", "\\'")

    private fun findFolder(drive: Drive, name: String, parent: String): String? =
        query(drive, "name = '${escape(name)}' and mimeType = '$FOLDER_MIME' and '$parent' in parents and trashed = false")

    private fun findFile(drive: Drive, name: String, parent: String): String? =
        query(drive, "name = '${escape(name)}' and mimeType != '$FOLDER_MIME' and '$parent' in parents and trashed = false")

    private fun createFolder(drive: Drive, name: String, parent: String): String =
        drive.files().create(DriveFile().setName(name).setMimeType(FOLDER_MIME).setParents(listOf(parent)))
            .setFields("id").execute().id

    private fun writeFile(drive: Drive, parent: String, name: String, json: String) {
        val media = ByteArrayContent(JSON_MIME, json.toByteArray(Charsets.UTF_8))
        val existing = findFile(drive, name, parent)
        if (existing != null) {
            drive.files().update(existing, DriveFile(), media).execute()
        } else {
            drive.files().create(DriveFile().setName(name).setMimeType(JSON_MIME).setParents(listOf(parent)), media)
                .setFields("id").execute()
        }
    }
}
