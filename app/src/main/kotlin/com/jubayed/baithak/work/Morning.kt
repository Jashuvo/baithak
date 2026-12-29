package com.jubayed.baithak.work

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.jubayed.baithak.App
import com.jubayed.baithak.R
import com.jubayed.baithak.app
import com.jubayed.baithak.core.Owner
import com.jubayed.baithak.ui.MainActivity
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/** Once in the morning: what the owner has promised for today, when there is something. */
class Morning : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) { val later = goAsync(); java.lang.Thread { try { runCatching { show(c.app) }; plan(c) } finally { later.finish() } }.start() }

    companion object {
        private const val ID = 5
        /** Sets the next morning. Android may move it by some minutes to save battery, which here does not matter. */
        fun plan(c: Context, now: LocalDateTime = LocalDateTime.now()) {
            val a = c.getSystemService(AlarmManager::class.java); val go = PendingIntent.getBroadcast(c, 11, Intent(c, Morning::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT); val at = c.app.prefs.morning
            if (at < 0) { a.cancel(go); return }; val today = now.toLocalDate().atTime(LocalTime.of(at / 60, at % 60)); val next = if (today > now) today else today.plusDays(1)
            a.setWindow(AlarmManager.RTC_WAKEUP, next.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), 15 * 60_000L, go)
        }
        fun show(app: App, today: LocalDate = LocalDate.now()) {
            val due = app.store.open().filter { (it.task.owner == Owner.ME || it.task.owner == Owner.BOTH) && it.task.due != null && it.task.due!!.date <= today }.sortedByDescending { it.task.due!!.date }; val n = app.getSystemService(NotificationManager::class.java); if (due.isEmpty()) { n.cancel(ID); return }
            val open = PendingIntent.getActivity(app, 12, Intent(app, MainActivity::class.java).setAction(Intent.ACTION_VIEW).putExtra("todo", true).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val style = Notification.InboxStyle(); due.take(6).forEach { j -> style.addLine(j.task.text.trimEnd('.') + (j.name?.let { "  ·  " + it.substringBefore(' ') } ?: "")) }
            n.notify(ID, Notification.Builder(app, App.DUE).setSmallIcon(R.drawable.ic_note).setColor(app.getColor(R.color.thread_0)).setContentTitle(app.resources.getQuantityString(R.plurals.due_now, due.size, due.size)).setContentText(due[0].task.text.trimEnd('.')).setStyle(style).setContentIntent(open).setAutoCancel(true).setVisibility(Notification.VISIBILITY_PRIVATE).build())
        }
    }
}
