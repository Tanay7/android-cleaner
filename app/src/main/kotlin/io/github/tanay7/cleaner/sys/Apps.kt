package io.github.tanay7.cleaner.sys

import android.app.usage.StorageStatsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Process
import android.provider.Settings
import io.github.tanay7.cleaner.core.ApkInfo

/** An installed app, with its sizes and last use when usage access allows them (-1 / 0 when not known). */
class AppRow(val pkg: String, val label: String, val system: Boolean, val version: String, val updated: Long) {
    var appBytes = -1L
    var dataBytes = -1L
    var cacheBytes = -1L
    var lastUsed = 0L

    /** The app, its data and its cache. */
    val total: Long get() = if (appBytes < 0) -1 else appBytes + dataBytes.coerceAtLeast(0)
}

object Apps {
    /** For the screen tests: the apps and installers of the pretend phone. */
    @Volatile var forceInstalled: Set<String>? = null
    @Volatile var forceApkInfo: ((String) -> ApkInfo?)? = null

    /**
     * Every package the phone knows: installed, archived (Android 15+, coming back with its data) or removed but keeping
     * its data, as SD Maid SE counts them; empty if the list can't be read. None of their folders is a leftover.
     */
    fun installed(ctx: Context): Set<String> = forceInstalled ?: runCatching {
        val flags = PackageManager.MATCH_UNINSTALLED_PACKAGES.toLong() or PackageManager.MATCH_ARCHIVED_PACKAGES
        ctx.packageManager.getInstalledPackages(PackageManager.PackageInfoFlags.of(flags))
            .mapTo(HashSet()) { it.packageName }
    }.getOrDefault(emptySet())

    /** The apps you installed (and updated system apps), or all of them; sizes and last use if [usage] is allowed. */
    fun list(ctx: Context, withSystem: Boolean, usage: Boolean): List<AppRow> {
        val pm = ctx.packageManager
        val packages = runCatching { pm.getInstalledPackages(PackageManager.PackageInfoFlags.of(0)) }.getOrDefault(emptyList())
        val lastUsed = if (usage) lastUsed(ctx) else emptyMap()
        val ssm = if (usage) ctx.getSystemService(StorageStatsManager::class.java) else null
        val user = Process.myUserHandle()
        fun row(p: PackageInfo): AppRow? {
            val ai = p.applicationInfo ?: return null
            if (p.packageName == ctx.packageName) return null
            val system = (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0 && (ai.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0
            if (system && !withSystem) return null
            val row = AppRow(p.packageName, runCatching { ai.loadLabel(pm).toString() }.getOrDefault(p.packageName), system,
                p.versionName.orEmpty(), p.lastUpdateTime)
            if (ssm != null) runCatching {
                val st = ssm.queryStatsForPackage(ai.storageUuid, p.packageName, user)
                row.appBytes = st.appBytes
                row.dataBytes = st.dataBytes
                row.cacheBytes = st.cacheBytes
            }
            row.lastUsed = lastUsed[p.packageName] ?: 0
            return row
        }
        // Every app's name is read from its package and its sizes are a call to Android: several apps at a time.
        return packages.parallelStream().map { row(it) }.toList().filterNotNull()
    }

    private fun lastUsed(ctx: Context): Map<String, Long> = runCatching {
        val usm = ctx.getSystemService(UsageStatsManager::class.java)
        val now = System.currentTimeMillis()
        usm.queryAndAggregateUsageStats(now - 2 * 365 * 86_400_000L, now).mapValues { it.value.lastTimeUsed }
    }.getOrDefault(emptyMap())

    /** What an installer file is and whether its app is installed already (null: not a readable package). */
    fun apkInfo(ctx: Context, path: String): ApkInfo? {
        forceApkInfo?.let { return it(path) }
        val pm = ctx.packageManager
        val info = pm.getPackageArchiveInfo(path, PackageManager.PackageInfoFlags.of(0)) ?: return null
        info.applicationInfo?.let { it.sourceDir = path; it.publicSourceDir = path }
        val label = runCatching { info.applicationInfo?.loadLabel(pm)?.toString() }.getOrNull()?.takeIf { it != info.packageName }
        val have = runCatching { pm.getPackageInfo(info.packageName, PackageManager.PackageInfoFlags.of(0)) }.getOrNull()
        return ApkInfo(info.packageName, label, have != null && have.longVersionCode >= info.longVersionCode, have != null)
    }

    fun detailsIntent(pkg: String): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** Android's uninstall dialog for an app (it asks you to confirm). */
    fun uninstallIntent(pkg: String): Intent = Intent(Intent.ACTION_DELETE, Uri.parse("package:$pkg"))
}
