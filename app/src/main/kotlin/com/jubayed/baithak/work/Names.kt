package com.jubayed.baithak.work

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.jubayed.baithak.app
import com.jubayed.baithak.core.wire.Callers
import com.jubayed.baithak.data.Apps

/**
 * Reads one thing: the name on a calling app's own "ongoing call" notification, so that notes say "Leo" and not "the
 * other person". Every other notification is passed over unread, and none is kept.
 */
class Names : NotificationListenerService() {
    data class Seen(val name: String, val group: Boolean, val at: Long, val app: String = "com.whatsapp")

    override fun onListenerConnected() { here = this; runCatching { activeNotifications?.forEach(::look) } }
    override fun onListenerDisconnected() { here = null }
    override fun onNotificationPosted(n: StatusBarNotification) = look(n)
    override fun onNotificationRemoved(n: StatusBarNotification) { if (n.key == told) told = null }
    private var told: String? = null

    private fun look(n: StatusBarNotification) {
        val x = n.notification; if (!n.isOngoing || n.packageName == packageName) return
        val known = n.packageName in Callers.known
        if (!(x.category == Notification.CATEGORY_CALL || x.extras.getString(Notification.EXTRA_TEMPLATE)?.endsWith("CallStyle") == true || known && x.channelId?.contains("voip", true) == true)) return
        if (known && n.key != told && !Live.on && app.prefs.rules[n.packageName] != "off") { told = n.key; app.helper.missed() }
        name(x, Apps.label(this, n.packageName))?.let { last = Seen(it, x.extras.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION) || people(it).size > 1, System.currentTimeMillis(), n.packageName) }
    }

    companion object {
        @Volatile private var here: Names? = null
        @Volatile private var last: Seen? = null

        /** Words that speak of the call and not of the person: WhatsApp puts the name first, Telegram puts it below such a line. */
        private val about = Regex("\\b(call|calls|calling|ringing|ongoing|on-?going|connecting|connected|reconnecting|incoming|outgoing|dialing|dialling|tap|return|meeting|voice|video|microphone|muted|joining|joined|unknown|private number|hold)\\b|কল|রিং|মিটিং", RegexOption.IGNORE_CASE)

        fun name(n: Notification, app: String = "WhatsApp"): String? {
            @Suppress("DEPRECATION") val person = n.extras.getParcelable<android.app.Person>("android.callPerson")?.name?.toString()?.trim()
            // A number, or the app's own words, is no name to call someone by.
            fun ok(t: String) = t.length in 1..60 && t.any(Char::isLetter) && !t.equals(app, true) && !t.startsWith("WhatsApp")
            person?.takeIf(::ok)?.let { return it }
            return listOf(Notification.EXTRA_TITLE, Notification.EXTRA_TEXT, Notification.EXTRA_SUB_TEXT).mapNotNull { n.extras.getCharSequence(it)?.toString()?.trim() }.firstOrNull { t -> ok(t) && !about.containsMatchIn(t) && !t.contains(app, true) }
        }

        /** "Leo, Priya & 2 others": the names in it, where a title is a list of people. */
        fun people(title: String): List<String> { if (',' !in title && '&' !in title) return listOf(title); return title.split(',', '&').map { it.trim().removePrefix("and ").trim() }.filter { t -> t.isNotEmpty() && !t.first().isDigit() && t.length < 30 && !t.contains("other", true) } }

        /** The name for a call from [app] that began at [began], if one was seen around then. */
        fun now(began: Long, app: String? = null): Seen? { runCatching { here?.activeNotifications?.forEach { here?.look(it) } }; return last?.takeIf { it.at > began - 90_000 && (app == null || app == it.app || app == Callers.PHONE && it.app !in Callers.known) } }
        /** For tests, and for nothing else. */
        internal fun set(s: Seen?) { last = s }
    }
}
