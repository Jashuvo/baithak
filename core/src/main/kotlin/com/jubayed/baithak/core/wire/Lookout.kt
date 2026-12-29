package com.jubayed.baithak.core.wire

/**
 * Decides when a call begins and ends. A call over the internet is the phone being in "communication" mode while one
 * app both plays a voice and uses the microphone; a voice message held to the ear does only the first. A call over the
 * phone's own network has a mode to itself.
 */
class Lookout(private val desk: EarDesk, private val io: Io) {
    /** What it can see and do on the phone. */
    interface Io {
        /** Whether Android's sound is in the mode that calls over the internet use. */
        val talking: Boolean
        /** Whether it is in the mode of the phone's own calls. */
        val phoning: Boolean get() = false
        /** The programs that play a call's voice and hold the microphone at once. */
        fun calling(): Set<Int>
        fun packages(uid: Int): List<String>
        /** Whether this is a game: people talk in those, but it is no call. */
        fun game(app: String): Boolean = false
        /** Whether Android has cut [uid]'s microphone off, which is what must never happen because of this helper. */
        fun silenced(uid: Int): Boolean
        /** Whether [uid] marks its sound as not to be captured by anyone. */
        fun refuses(uid: Int): Boolean = false
        val hasMic: Boolean
        fun giveMicBack()
        /** Starts hearing the present call, the phone's own one if [phone]; false when that cannot be. */
        fun hear(phone: Boolean): Boolean
        /** From now on the microphone is all there is: it holds everyone. */
        fun micAlone() = Unit
        fun stopHearing()
        fun wake(what: String, id: String = "")
        fun clock(): Long
        fun time(): Long
    }

    private var uid = -1; private var app = ""; private var leftAt = 0L; private var hearing = false; private var skipped = false
    /** While this is true it wants to be asked again in half a second. */
    val busy: Boolean get() = uid >= 0 || io.talking || io.phoning

    fun look() {
        if (uid < 0) {
            if (desk.auto == EarDesk.OFF) return
            var how = EarDesk.OFF
            if (io.phoning) { uid = OWN; app = Callers.PHONE; how = Callers.how(app, desk.auto, desk.rules) }
            else if (io.talking) for (u in io.calling()) {
                val all = io.packages(u); val a = all.firstOrNull { it in Callers.known || it in desk.rules } ?: all.firstOrNull() ?: continue
                uid = u; app = a; how = Callers.how(a, desk.auto, desk.rules, io.game(a)); break
            }
            if (uid < 0) return
            leftAt = 0; skipped = false; last = null
            when (how) {
                EarDesk.OFF -> Unit
                EarDesk.ASK, EarDesk.NEW -> { desk.asking = EarDesk.Asked(app, io.time(), fresh = how == EarDesk.NEW); io.wake("ask") }
                else -> hear()
            }
            return
        }
        desk.asking?.let { if (it.yes) { desk.asking = null; hear(it.after) } }
        // Told to stop in the middle of a call: the owner is offered to go on with it.
        if (hearing && desk.now == null) { io.stopHearing(); hearing = false; skipped = true; desk.asking = EarDesk.Asked(app, io.time(), last); io.wake("ask") }
        if (if (uid == OWN) io.phoning else io.talking || uid in io.calling()) {
            leftAt = 0
            if (uid != OWN && hearing) {
                if (io.hasMic && io.silenced(uid)) io.giveMicBack()
                // Its wish is kept. What is left is what the microphone hears, and the owner is told so.
                desk.now?.let { if (!it.refused && io.refuses(uid)) { it.refused = true; it.flat = true; io.micAlone() } }
            }
            return
        }
        // Apps leave the mode for a moment when the sound moves to a headset.
        val t = io.clock()
        if (leftAt == 0L) { leftAt = t; return }
        if (t - leftAt < 1_500) return
        val tell = hearing || skipped || desk.asking != null
        if (hearing) { io.stopHearing(); hearing = false }
        desk.finish(); uid = -1; if (tell) io.wake("over")
    }

    private var last: String? = null
    private fun hear(after: String? = null) {
        val call = desk.begin(app, io.time(), after); last = call.id; hearing = io.hear(uid == OWN)
        if (hearing) io.wake("call", call.id) else { desk.finish(); desk.discard(call.id) }
    }

    private companion object { const val OWN = 0 }
}
