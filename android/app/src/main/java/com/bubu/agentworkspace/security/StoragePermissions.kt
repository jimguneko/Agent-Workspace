package com.bubu.agentworkspace.security

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat

/**
 * Storage permissions, scoped per Android version (docs/11).
 *
 * - Android 12 and below (API <= 32): READ_EXTERNAL_STORAGE (the
 *   manifest caps it with maxSdkVersion="32", so newer Android
 *   never even sees it).
 * - Android 13 (API 33): granular READ_MEDIA_IMAGES / VIDEO / AUDIO.
 * - Android 14+ (API 34+): the same three, plus the system may grant
 *   READ_MEDIA_VISUAL_USER_SELECTED instead ("selected photos only"
 *   — partial access). The app must keep working on partial access.
 *
 * Deliberately NOT requested: WRITE_EXTERNAL_STORAGE (legacy, ignored
 * on modern Android) and MANAGE_EXTERNAL_STORAGE ("All files access"
 * — a Play policy risk the app does not need). Reading happens through
 * the Storage Access Framework picker (OpenDocument), which needs NO
 * broad permission on Android 13+; saving/exporting must go through
 * MediaStore or SAF for the same reason. The runtime request below
 * therefore only fires on Android 12 and below, where the legacy
 * permission is still the way to read shared storage.
 */
object StoragePermissions {

    /** Permissions this OS version needs for reading shared media. */
    fun requiredPermissions(): Array<String> = when {
        Build.VERSION.SDK_INT >= 34 -> arrayOf(
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VIDEO,
            Manifest.permission.READ_MEDIA_AUDIO,
            Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
        )
        Build.VERSION.SDK_INT >= 33 -> arrayOf(
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VIDEO,
            Manifest.permission.READ_MEDIA_AUDIO,
        )
        else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    }

    /**
     * True only when a runtime request is needed BEFORE opening the
     * file picker: Android 12 and below. On Android 13+ the SAF
     * picker (OpenDocument) grants per-file access by itself, so no
     * permission prompt is shown at all.
     */
    fun needsRuntimeRequestBeforePicker(): Boolean = Build.VERSION.SDK_INT <= 32

    fun hasLegacyReadPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_EXTERNAL_STORAGE,
        ) == PackageManager.PERMISSION_GRANTED

    /**
     * True when the user granted only "selected photos/videos" on
     * Android 14+ (READ_MEDIA_VISUAL_USER_SELECTED granted, full
     * media permissions denied). The app keeps working: the SAF
     * picker still lets the user choose any single file.
     */
    fun isPartialPhotoAccess(granted: Map<String, Boolean>): Boolean {
        if (Build.VERSION.SDK_INT < 34) return false
        val partial = granted[Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED] == true
        val full = granted[Manifest.permission.READ_MEDIA_IMAGES] == true ||
            granted[Manifest.permission.READ_MEDIA_VIDEO] == true ||
            granted[Manifest.permission.READ_MEDIA_AUDIO] == true
        return partial && !full
    }
}
