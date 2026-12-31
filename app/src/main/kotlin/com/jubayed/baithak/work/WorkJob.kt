package com.jubayed.baithak.work

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import com.jubayed.baithak.app
import com.jubayed.baithak.data.Stage

/**
 * Comes back for notes that are not finished. Phones stop apps, some of them after a few minutes with the screen off, and
 * then nobody is left to go on. Android calls this one again after a while, until there is nothing left to do.
 */
class WorkJob : JobService() {
    override fun onStartJob(p: JobParameters?): Boolean {
        if (app.bench.busy) return false
        // The service holds on longer than a job may, where Android lets it start from here; if not, the work goes on in the job's own time.
        CallService.start(this, CallService.WORK); app.bench.whenIdle { jobFinished(p, app.store.waiting() > 0) }; return true
    }
    override fun onStopJob(p: JobParameters?) = true

    companion object {
        private const val ID = 5; private const val REPAIRED = 11L
        fun plan(c: Context) { val s = c.getSystemService(JobScheduler::class.java) ?: return; if (s.getPendingJob(ID) != null) return; runCatching { s.schedule(JobInfo.Builder(ID, ComponentName(c, WorkJob::class.java)).setPeriodic(15 * 60_000L).setPersisted(true).build()) } }
        fun over(c: Context) { runCatching { c.getSystemService(JobScheduler::class.java)?.cancel(ID) } }
        /** A new version may do what the last one could not: calls whose notes went wrong get another try, once. What belonged to calls that are gone goes too. */
        private fun fresh(c: Context) = runCatching {
            val v = c.packageManager.getPackageInfo(c.packageName, 0).longVersionCode; if (c.app.prefs.ran == v) return@runCatching; val s = c.app.store
            s.calls("stage='READY' AND trouble IN (?,?)", Bench.FAILED, Bench.NO_ROOM).forEach { s.stage(it.id, Stage.NOTES) }
            // Since 3.5 misheard names are put right before the notes are written, and it is known which model wrote them: the latest calls get that by
            // themselves. Where all voices came through one microphone, more is understood too, so these are listened to again. A model that did not run is tried again.
            c.app.prefs.broken = ""; if (c.app.prefs.ran in 1 until REPAIRED && c.app.bench.models.brain != null && c.app.prefs.fuller) s.calls("stage='READY' AND began>?", System.currentTimeMillis() - 7 * 86_400_000L).filter { s.notes(it.id)?.let { n -> n.told && n.made == 0L } == true && it.ms > 120_000 }.take(3).forEach { if (it.flat && s.sound(it.id).exists()) { c.app.bench.hearAgain(it.id); CallService.start(c, CallService.WORK) } else s.stage(it.id, Stage.NOTES) }
            // Before 3.1 the big model was offered for "fuller summaries". What it does now, notes by topic, is worth asking once more.
            if (c.app.prefs.ran == 0L) c.app.prefs.fullerNo = false
            java.io.File(c.filesDir, "half").listFiles()?.forEach { if (s.call(it.name.toLongOrNull() ?: 0) == null) it.deleteRecursively() }; c.app.prefs.ran = v
        }
        /** Whatever waits is taken up: when the app is opened, after an update, after a restart. */
        fun resume(c: Context) { Thread({ fresh(c); val s = c.app.store; s.calls("stage='WORDS' AND trouble=?", Bench.NO_WORDS).forEach { s.stage(it.id, Stage.WORDS) }; if (c.app.store.waiting() > 0 && !c.app.bench.busy) CallService.start(c, CallService.WORK) }, "resume").start() }
    }
}
