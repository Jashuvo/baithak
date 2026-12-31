package com.jubayed.baithak.work

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import com.jubayed.baithak.R

/**
 * What goes on right now, where Android 16 and newer shows it: beside the clock, on the lock screen and above every other
 * notification. Android calls that a Live Update and makes one of an ongoing notification that asks for it. Only the
 * running call and the notes that follow it ask; on an older Android both stand in the list as they always did.
 */
object LiveUpdate {
    /** The wish has gone by this name since the first Android 16; the constant for it came with a later one. */
    private const val WISH = "android.requestPromotedOngoing"
    private val here get() = Build.VERSION.SDK_INT >= 36

    /** Whether the owner lets Baithak show them, or null where Android has none. */
    fun allowed(c: Context): Boolean? = if (!here) null else runCatching { c.getSystemService(NotificationManager::class.java).canPostPromotedNotifications() }.getOrNull()
    /** Android's own page with the switch for them. */
    fun page(c: Context): Intent = Intent("android.settings.APP_NOTIFICATION_PROMOTION_SETTINGS").putExtra(Settings.EXTRA_APP_PACKAGE, c.packageName)
    /** Whether this phone has that page. A maker's own Android can be new enough and still show none. */
    fun known(c: Context): Boolean = here && page(c).resolveActivity(c.packageManager) != null

    /** Makes one of [b]. [chip] stands beside the clock, some seven letters at most; without it the running time stands there, if [b] has one. */
    fun of(b: Notification.Builder, chip: String?) { if (!here) return; b.extras.putBoolean(WISH, true); if (chip != null) b.setShortCriticalText(chip) }

    /**
     * [b] as a notification that Android takes for one. Today's rule wants the wish and no colour of its own over the whole
     * card; the first Android 16, which some phones still stand on, knew no wish and wanted just that colour. So
     * whichever this phone goes by is asked, not assumed.
     */
    fun built(b: Notification.Builder, may: Boolean): Notification {
        val n = b.build(); if (!here || !may || !n.extras.getBoolean(WISH) || n.hasPromotableCharacteristics()) return n
        val old = b.setColorized(true).build(); return if (old.hasPromotableCharacteristics()) old else b.setColorized(false).build()
    }

    /** The way to the notes as a line, [far] of 100 done, with a stretch for each step: as long as that step takes. */
    fun way(b: Notification.Builder, c: Context, far: Int, parts: List<Int>) {
        if (!here) { b.setProgress(100, far, false); return }
        val hue = intArrayOf(R.color.thread_0, R.color.thread_1, R.color.thread_2)
        b.setStyle(Notification.ProgressStyle().setProgressSegments(parts.mapIndexed { i, n -> Notification.ProgressStyle.Segment(n).setColor(c.getColor(hue[i % 3])) }).setProgress(far))
    }
}
