package com.zuii.rambo

import android.content.Context
import android.content.Intent

data class AppMatch(val label: String, val intent: Intent)

/** Finds an installed app by (roughly) its name. */
object Apps {
    @Suppress("DEPRECATION")
    fun find(c: Context, name: String): AppMatch? {
        if (name.isBlank()) return null
        val pm = c.packageManager
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        var bestLabel = ""
        var bestPkg = ""
        var bestScore = 0
        for (ri in pm.queryIntentActivities(launcher, 0)) {
            val pkg = ri.activityInfo.packageName
            if (pkg == c.packageName) continue
            val label = ri.loadLabel(pm).toString()
            val s = maxOf(Fuzzy.score(name, label), Fuzzy.score(name, pkg.substringAfterLast('.')) - 10)
            if (s > bestScore) {
                bestScore = s; bestLabel = label; bestPkg = pkg
            }
        }
        if (bestScore < 55) return null
        val intent = pm.getLaunchIntentForPackage(bestPkg) ?: return null
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return AppMatch(bestLabel, intent)
    }
}
