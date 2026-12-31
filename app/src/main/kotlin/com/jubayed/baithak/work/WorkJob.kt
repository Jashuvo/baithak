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
        if (app.bench.busy || !app.bench.due) return false
        // The service holds on longer than a job may, where Android lets it start from here; if not, the work goes on in the job's own time.
        CallService.start(this, CallService.WORK); app.bench.whenIdle { jobFinished(p, app.bench.due) }; return true
    }
    override fun onStopJob(p: JobParameters?) = true

    companion object {
        private const val ID = 5; private const val PLUGGED = 7
        /** [due]: something waits that is to be done soon. Else it is only newer notes for calls that have some, and these wait for the charger. */
        fun plan(c: Context, due: Boolean) {
            val s = c.getSystemService(JobScheduler::class.java) ?: return; val at = ComponentName(c, WorkJob::class.java); if (!due) s.cancel(ID)
            if (s.getPendingJob(if (due) ID else PLUGGED) == null) runCatching { s.schedule(if (due) JobInfo.Builder(ID, at).setPeriodic(15 * 60_000L).setPersisted(true).build() else JobInfo.Builder(PLUGGED, at).setRequiresCharging(true).setPersisted(true).build()) }
        }
        fun over(c: Context) { runCatching { c.getSystemService(JobScheduler::class.java)?.run { cancel(ID); cancel(PLUGGED) } } }
        /** A new version may do what the last one could not: calls whose notes went wrong get another try, once. What belonged to calls that are gone goes too. */
        private fun fresh(c: Context) = runCatching {
            val v = c.packageManager.getPackageInfo(c.packageName, 0).longVersionCode; if (c.app.prefs.ran == v) return@runCatching; val s = c.app.store
            s.calls("stage='READY' AND trouble IN (?,?)", Bench.FAILED, Bench.NO_ROOM).forEach { c.app.prefs.tries("now:${it.id}", 1); s.stage(it.id, Stage.NOTES) }
            // A model that did not run is tried again. Notes that are there stay as they are: to write them anew is a lot of work, and its owner's to ask for.
            c.app.prefs.broken = "";
            // Before 3.1 the big model was offered for "fuller summaries". What it does now, notes by topic, is worth asking once more.
            if (c.app.prefs.ran == 0L) c.app.prefs.fullerNo = false
            java.io.File(c.filesDir, "half").listFiles()?.forEach { if (s.call(it.name.toLongOrNull() ?: 0) == null) it.deleteRecursively() }; c.app.prefs.ran = v
        }
        /** Whatever waits is taken up: when the app is opened, after an update, after a restart. */
        fun resume(c: Context) { Thread({ fresh(c); val s = c.app.store; s.calls("stage='WORDS' AND trouble=?", Bench.NO_WORDS).forEach { s.stage(it.id, Stage.WORDS) }; if (!c.app.bench.busy && c.app.bench.due) CallService.start(c, CallService.WORK) }, "resume").start() }
    }
}
