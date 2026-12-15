package com.antoinedt.dinners

import android.content.Context
import androidx.core.content.edit
import com.antoinedt.dinners.data.DinnerIdea

/** App settings, the latest Claude idea and the Drive copy status, kept in private app storage. */
class IdeaStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("repas", Context.MODE_PRIVATE)

    var apiKey: String?
        get() = prefs.getString(KEY_API, null)?.takeIf { it.isNotBlank() }
        set(value) = prefs.edit { putString(KEY_API, value?.trim()) }

    var dailyIdea: Boolean
        get() = prefs.getBoolean(KEY_DAILY, false)
        set(value) = prefs.edit { putBoolean(KEY_DAILY, value) }

    var lastIdea: DinnerIdea?
        get() = prefs.getString(KEY_IDEA, null)?.let { runCatching { DinnerIdea.fromJson(it) }.getOrNull() }
        set(value) = prefs.edit { putString(KEY_IDEA, value?.toJson()) }

    /** Folder (document tree URI) where the backup file is rewritten after every change. */
    var autoBackupFolder: String?
        get() = prefs.getString(KEY_BACKUP_FOLDER, null)
        set(value) = prefs.edit { putString(KEY_BACKUP_FOLDER, value) }

    // ---- Copy in Google Drive (the API key above never goes there) ----

    /** On once Google Drive is connected: every change is copied to the Drive folder. */
    var driveEnabled: Boolean
        get() = prefs.getBoolean(KEY_DRIVE_ENABLED, false)
        set(value) = prefs.edit { putBoolean(KEY_DRIVE_ENABLED, value) }

    /** The one-time "keep a copy in Drive?" question was answered. */
    var driveAsked: Boolean
        get() = prefs.getBoolean(KEY_DRIVE_ASKED, false)
        set(value) = prefs.edit { putBoolean(KEY_DRIVE_ASKED, value) }

    var driveFolderId: String?
        get() = prefs.getString(KEY_DRIVE_FOLDER, null)
        set(value) = prefs.edit { putString(KEY_DRIVE_FOLDER, value) }

    /** When the last copy reached Drive (epoch millis), 0 if never. */
    var driveLastSync: Long
        get() = prefs.getLong(KEY_DRIVE_LAST, 0L)
        set(value) = prefs.edit { putLong(KEY_DRIVE_LAST, value) }

    /** Why the last copy failed, null when it worked. */
    var driveError: String?
        get() = prefs.getString(KEY_DRIVE_ERROR, null)
        set(value) = prefs.edit { putString(KEY_DRIVE_ERROR, value) }

    fun registerListener(listener: android.content.SharedPreferences.OnSharedPreferenceChangeListener) =
        prefs.registerOnSharedPreferenceChangeListener(listener)

    fun unregisterListener(listener: android.content.SharedPreferences.OnSharedPreferenceChangeListener) =
        prefs.unregisterOnSharedPreferenceChangeListener(listener)

    private companion object {
        const val KEY_API = "anthropic_api_key"
        const val KEY_DAILY = "daily_idea"
        const val KEY_IDEA = "last_idea"
        const val KEY_BACKUP_FOLDER = "auto_backup_folder"
        const val KEY_DRIVE_ENABLED = "drive_enabled"
        const val KEY_DRIVE_ASKED = "drive_asked"
        const val KEY_DRIVE_FOLDER = "drive_folder_id"
        const val KEY_DRIVE_LAST = "drive_last_sync"
        const val KEY_DRIVE_ERROR = "drive_error"
    }
}
