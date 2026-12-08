package io.github.tanay7.cleaner.sys

import android.app.AppOpsManager
import android.app.usage.StorageStatsManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.os.Process
import android.os.StatFs
import android.os.storage.StorageManager
import android.provider.Settings
import io.github.tanay7.cleaner.core.Volume

/** The phone's storage: its volumes, how full they are, and the two kinds of access the app asks for. */
object Storage {
    /** Tests set these to see the screens as they are with or without access. */
    @Volatile var forceFiles: Boolean? = null
    @Volatile var forceUsage: Boolean? = null
    @Volatile var forceVolumes: List<Volume>? = null
    @Volatile var forceSpace: LongArray? = null

    /** Mounted volumes: the phone's own storage first, then memory cards and USB drives. */
    fun volumes(ctx: Context): List<Volume> {
        forceVolumes?.let { return it }
        val out = ArrayList<Volume>()
        runCatching {
            val sm = ctx.getSystemService(StorageManager::class.java)
            for (v in sm.storageVolumes) {
                if (v.state != Environment.MEDIA_MOUNTED) continue
                val dir = v.directory ?: continue
                val name = if (v.isPrimary) "Phone" else v.getDescription(ctx).orEmpty().ifBlank { "Storage" }
                // The real path (deleting checks that nothing on the way is a link).
                out += Volume(name, runCatching { dir.canonicalPath }.getOrDefault(dir.absolutePath), v.isRemovable)
            }
        }
        if (out.none { !it.removable }) {
            runCatching { Environment.getExternalStorageDirectory() }.getOrNull()?.let {
                out.add(0, Volume("Phone", runCatching { it.canonicalPath }.getOrDefault(it.absolutePath)))
            }
        }
        return out.distinctBy { it.path }.sortedBy { if (it.removable) 1 else 0 }
    }

    /** The phone's storage as Settings shows it: {total, free} bytes (system included). */
    fun space(ctx: Context): LongArray = forceSpace ?: runCatching {
        val ssm = ctx.getSystemService(StorageStatsManager::class.java)
        longArrayOf(ssm.getTotalBytes(StorageManager.UUID_DEFAULT), ssm.getFreeBytes(StorageManager.UUID_DEFAULT))
    }.getOrElse {
        runCatching { StatFs(Environment.getDataDirectory().path).let { longArrayOf(it.totalBytes, it.availableBytes) } }.getOrElse { longArrayOf(0, 0) }
    }

    /** {total, free} of a memory card or drive. */
    fun space(path: String): LongArray = forceSpace ?:
        runCatching { StatFs(path).let { longArrayOf(it.totalBytes, it.availableBytes) } }.getOrElse { longArrayOf(0, 0) }

    fun hasAllFiles(): Boolean = forceFiles ?: runCatching { Environment.isExternalStorageManager() }.getOrDefault(false)

    fun allFilesIntent(ctx: Context): Intent =
        Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:" + ctx.packageName))

    fun allFilesFallback(): Intent = Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)

    /** Usage access: what lets the app read every app's size, cache and when it was last used. */
    fun hasUsage(ctx: Context): Boolean = forceUsage ?: runCatching {
        val ops = ctx.getSystemService(AppOpsManager::class.java)
        val mode = ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        if (mode == AppOpsManager.MODE_DEFAULT) ctx.checkSelfPermission(android.Manifest.permission.PACKAGE_USAGE_STATS) == android.content.pm.PackageManager.PERMISSION_GRANTED
        else mode == AppOpsManager.MODE_ALLOWED
    }.getOrDefault(false)

    fun usageIntent(ctx: Context): Intent = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, Uri.parse("package:" + ctx.packageName))

    fun usageFallback(): Intent = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)

    /** Android's own dialog that clears every app's cache in shared storage at once (needs all files access). */
    fun clearCachesIntent(): Intent = Intent(StorageManager.ACTION_CLEAR_APP_CACHE)
}
