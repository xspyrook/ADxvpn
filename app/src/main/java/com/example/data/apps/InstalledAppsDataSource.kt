package com.example.data.apps

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class InstalledAppInfo(
    val packageName: String,
    val appName: String,
    val icon: Drawable? = null,
    val isExcluded: Boolean = false
)

class InstalledAppsDataSource(private val context: Context) {

    suspend fun getLaunchableApps(excludedPackages: Set<String>): List<InstalledAppInfo> =
        withContext(Dispatchers.IO) {
            val pm = context.packageManager
            val ownPackage = context.packageName
            val launcherIntent = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
            }

            val resolved = pm.queryIntentActivities(launcherIntent, PackageManager.MATCH_ALL)
            val seen = HashSet<String>()
            val apps = ArrayList<InstalledAppInfo>(resolved.size)

            for (info in resolved) {
                val pkg = info.activityInfo?.packageName ?: continue
                if (pkg == ownPackage || !seen.add(pkg)) continue

                val label = info.loadLabel(pm)?.toString()?.trim().takeUnless { it.isNullOrEmpty() } ?: pkg
                val icon = runCatching { info.loadIcon(pm) }.getOrNull()
                apps.add(
                    InstalledAppInfo(
                        packageName = pkg,
                        appName = label,
                        icon = icon,
                        isExcluded = excludedPackages.contains(pkg)
                    )
                )
            }

            apps.sortedWith(
                compareByDescending<InstalledAppInfo> { it.isExcluded }
                    .thenBy { it.appName.lowercase() }
            )
        }
}
