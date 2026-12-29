package com.jubayed.baithak.data

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.telecom.TelecomManager
import com.jubayed.baithak.R
import com.jubayed.baithak.core.wire.Callers
import java.util.concurrent.ConcurrentHashMap

/** What the calling apps are called and look like, from the phone itself. */
object Apps {
    private val labels = ConcurrentHashMap<String, String>(); private val icons = ConcurrentHashMap<String, Bitmap>(); private val none = ConcurrentHashMap.newKeySet<String>()

    fun label(c: Context, app: String): String = labels.getOrPut(app) { if (app == Callers.PHONE) c.getString(R.string.app_phone) else Callers.known[app] ?: runCatching { c.packageManager.run { getApplicationLabel(getApplicationInfo(app, 0)).toString() } }.getOrNull() ?: app.substringAfterLast('.').replaceFirstChar(Char::uppercase) }

    /** The app's own icon as a square picture that shape can be cut from, or null when the phone no longer has the app. */
    fun icon(c: Context, app: String): Bitmap? {
        icons[app]?.let { return it }; if (app in none) return null
        val pkg = if (app == Callers.PHONE) dialler(c) else app
        val d = pkg?.let { runCatching { c.packageManager.getApplicationIcon(it) }.getOrNull() }; if (d == null) { none += app; return null }
        // An adaptive icon is drawn without its mask, a third larger than what is seen of it; an older one brings its own shape.
        val b = Bitmap.createBitmap(PX, PX, Bitmap.Config.ARGB_8888); val k = Canvas(b)
        if (d is android.graphics.drawable.AdaptiveIconDrawable) { val e = PX / 4; for (l in listOf(d.background, d.foreground)) l?.run { setBounds(-e, -e, PX + e, PX + e); draw(k) } } else { d.setBounds(0, 0, PX, PX); d.draw(k) }
        icons[app] = b; return b
    }
    private fun dialler(c: Context): String? = runCatching { c.getSystemService(TelecomManager::class.java).defaultDialerPackage }.getOrNull()

    /** The apps on this phone that people call with, the known ones first, then any that the owner has spoken about. */
    fun here(c: Context, rules: Map<String, String>): List<String> {
        val there = runCatching { @Suppress("DEPRECATION") c.packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0).map { it.activityInfo.packageName }.toSet() }.getOrDefault(emptySet())
        return Callers.known.keys.filter { it in there } + rules.keys.filter { it !in Callers.known && it != Callers.PHONE }.sorted()
    }
    private const val PX = 144
}
