package com.jubayed.baithak.core

/**
 * How hard a phone may work on notes just now. The work comes in short pieces with a rest after each, so the screen always gets its turn and
 * the heat has time to go. [rest] is how long that rest is, in sixteenths of the work before it, or less than nothing for a halt; [piece] how
 * long a piece of work is, in ms; [slow] whether the chip is asked to run slowly.
 */
data class Ease(val rest: Int, val piece: Int, val slow: Boolean = false) {
    val waits get() = rest < 0

    companion object {
        /** Nothing goes on until it is told otherwise. */
        val HALT = Ease(-1, SEEN, true)
        /** Pieces are this long while somebody looks at the screen: shorter than one picture of it; and else. */
        private const val SEEN = 6; private const val UNSEEN = 60
        /** From which warmth of the battery on, in tenths of a degree, each of the levels holds; the last one is a halt. */
        private val WARM = intArrayOf(340, 365, 385, 405, 430)
        private val LOOKED = intArrayOf(8, 12, 20, 36, 64); private val ALONE = intArrayOf(2, 5, 10, 22, 48)
        /** Once it has halted, it goes on when the battery has come down to this. */
        private const val COOL = 395

        /**
         * [warm]: the battery's temperature in tenths of a degree, 0 where nobody knows; [stress]: Android's own word for how hot the phone is, 0 to 6;
         * [near]: how near it is to being slowed down by Android, where 1 is there, or null; [looked]: the screen is on; [halted]: it has halted for the heat.
         */
        fun of(warm: Int, stress: Int, near: Float?, looked: Boolean, halted: Boolean): Ease {
            if (stress >= 3 || warm >= WARM.last() || near != null && near >= 1f || halted && (warm >= COOL || stress >= 2 || near != null && near >= .92f)) return HALT
            val level = maxOf(WARM.count { warm >= it }, if (stress == 2) 3 else if (stress == 1) 1 else 0, if (near == null) 0 else if (near >= .95f) 3 else if (near >= .85f) 2 else 0).coerceAtMost(4)
            return Ease((if (looked) LOOKED else ALONE)[level], if (looked) SEEN else UNSEEN, level >= 3)
        }
    }
}
