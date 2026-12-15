package com.antoinedt.dinners.drive

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.antoinedt.dinners.IdeaStore
import com.antoinedt.dinners.data.AppDatabase
import com.antoinedt.dinners.data.Backup
import com.antoinedt.dinners.data.Repository
import com.google.api.client.googleapis.extensions.android.gms.auth.GoogleAuthIOException
import com.google.api.client.googleapis.extensions.android.gms.auth.UserRecoverableAuthIOException
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Copies the phone's data to Google Drive. Runs in the background (WorkManager), waits for a
 * network connection and retries on its own, so a change made offline still reaches Drive.
 */
class DriveSyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val context = applicationContext
        val store = IdeaStore(context)
        if (!store.driveEnabled || DriveSync.account(context) == null) return Result.success()
        val repo = Repository(AppDatabase.get(context))
        return try {
            // An empty phone (new install, data cleared) never replaces a Drive copy that has data.
            if (repo.isEmpty()) {
                val remote = DriveSync.download(context)
                if (remote != null && runCatching { !Backup.parse(remote).isEmpty }.getOrDefault(true)) {
                    store.driveError = "Le téléphone est vide : la copie dans Drive n'a pas été remplacée."
                    return Result.success()
                }
            }
            DriveSync.upload(context, repo.backupJson())
            store.driveLastSync = System.currentTimeMillis()
            store.driveError = null
            Result.success()
        } catch (e: UserRecoverableAuthIOException) {
            store.driveError = "Google Drive demande une nouvelle autorisation (menu ⋮ → Google Drive)."
            Result.failure()
        } catch (e: GoogleAuthIOException) {
            store.driveError = "Connexion Google refusée : ${describe(e)}"
            Result.failure()
        } catch (e: IOException) {
            store.driveError = "Copie vers Drive en attente : ${describe(e)}"
            if (runAttemptCount < 8) Result.retry() else Result.failure()
        } catch (e: Exception) {
            store.driveError = "Échec de la copie vers Drive : ${describe(e)}"
            Result.failure()
        }
    }

    companion object {
        private const val WORK = "drive-sync"

        fun enqueue(context: Context) {
            val request = OneTimeWorkRequestBuilder<DriveSyncWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(WORK, ExistingWorkPolicy.REPLACE, request)
        }
    }
}

/** A readable reason even when an exception has no message. */
fun describe(e: Throwable?): String {
    if (e == null) return "erreur inconnue"
    return generateSequence(e) { it.cause }.take(3)
        .map { t -> t.message?.takeIf { it.isNotBlank() } ?: t.javaClass.simpleName }
        .distinct()
        .joinToString(" ← ")
}
