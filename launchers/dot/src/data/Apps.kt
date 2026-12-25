package dev.mrrosoff.tv.dot.data

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.text.Collator

/** An app on the wheel. [source] is where its APK is, which changes with every update. */
data class App(val packageName: String, val activity: String, val label: String, val color: Int, val source: String) {

    fun launchIntent(context: Context): Intent =
        (context.packageManager.getLeanbackLaunchIntentForPackage(packageName)
            ?: Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER)
                .setComponent(ComponentName(packageName, activity)))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}

object Apps {

    /** The apps as [load] last found them, so Home can draw the wheel at once; empty the first time. */
    fun cached(prefs: Prefs): List<App> = try {
        val saved = JSONArray(prefs.appsJson ?: "[]")
        List(saved.length()) { i ->
            saved.getJSONObject(i).run {
                App(getString("package"), getString("activity"), getString("label"), getInt("color"), getString("source"))
            }
        }
    } catch (e: JSONException) {
        emptyList()
    }

    /**
     * Every app with a TV launcher entry, one per package, alphabetical by name. Slow, as it opens each app's
     * resources: call it off the main thread. An app's colour is only worked out again once the app is updated.
     */
    fun load(context: Context, prefs: Prefs): List<App> {
        val pm = context.packageManager
        val query = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER)
        val before = cached(prefs).associateBy { it.packageName }
        val seen = HashSet<String>()
        val apps = ArrayList<App>()
        for (ri in pm.queryIntentActivities(query, 0)) {
            val info = ri.activityInfo
            val pkg = info.packageName
            if (pkg == context.packageName || !seen.add(pkg)) continue
            val label = ri.loadLabel(pm)?.toString()?.trim().orEmpty().ifEmpty { pkg }
            val source = info.applicationInfo.sourceDir.orEmpty()
            val color = BrandColors.known(pkg)
                ?: before[pkg]?.takeIf { it.source == source }?.color
                ?: BrandColors.of(info.loadBanner(pm) ?: info.applicationInfo.loadBanner(pm) ?: info.loadIcon(pm))
            apps += App(pkg, info.name, label, color, source)
        }
        val collator = Collator.getInstance().apply { strength = Collator.PRIMARY }
        apps.sortWith { a, b -> collator.compare(a.label, b.label) }
        prefs.appsJson = JSONArray(apps.map {
            JSONObject().put("package", it.packageName).put("activity", it.activity).put("label", it.label)
                .put("color", it.color).put("source", it.source)
        }).toString()
        return apps
    }
}
