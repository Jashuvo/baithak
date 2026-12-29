package com.jubayed.baithak.core.adb

import java.math.BigInteger
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * The password handshake Android's Wireless debugging pairs with: SPAKE2 over edwards25519 as BoringSSL has it.
 * Both ends know the six-digit code; each ends up with the same key only if the codes match, and someone
 * listening learns nothing to guess with. Written from the description in BoringSSL's spake25519.cc.
 *
 * It runs twice in a phone's life, against the phone itself, so it is plain and slow and not hardened against
 * timing.
 */
class Spake2(private val first: Boolean, private val myName: ByteArray, private val theirName: ByteArray, password: ByteArray, random: SecureRandom = SecureRandom()) {
    private val secret: BigInteger = BigInteger(1, ByteArray(64).also(random::nextBytes)).mod(L).shiftLeft(3)
    private val passwordHash = sha512(password)
    private val scalar: BigInteger
    val message: ByteArray

    init {
        // The low three bits are cleared by adding the group's order, as BoringSSL does to keep old peers working.
        var s = le(passwordHash).mod(L); var order = L
        for (bit in 0..2) { if (s.testBit(bit)) s = s.add(order); order = order.shiftLeft(1) }
        scalar = s
        message = (BASE * secret + (if (first) M else N) * scalar).encode()
    }

    /** The 64-byte key both ends share, given what the other side sent. */
    fun key(theirs: ByteArray): ByteArray {
        val q = requireNotNull(Point.decode(theirs)) { "not a point" }
        val shared = ((q - (if (first) N else M) * scalar) * secret).encode()
        val d = MessageDigest.getInstance("SHA-512")
        fun part(b: ByteArray) { d.update(ByteArray(8) { (b.size.toLong() ushr (8 * it)).toByte() }); d.update(b) }
        if (first) { part(myName); part(theirName); part(message); part(theirs) } else { part(theirName); part(myName); part(theirs); part(message) }
        part(shared); part(passwordHash)
        return d.digest()
    }

    /** A point of the curve, in extended coordinates. */
    class Point(private val x: BigInteger, private val y: BigInteger, private val z: BigInteger, private val t: BigInteger) {
        operator fun plus(o: Point): Point {
            val a = (y - x) * (o.y - o.x) % P; val b = (y + x) * (o.y + o.x) % P; val c = t * D2 % P * o.t % P; val d = z * o.z * TWO % P
            val e = b - a; val f = d - c; val g = d + c; val h = b + a
            return Point((e * f).mod(P), (g * h).mod(P), (f * g).mod(P), (e * h).mod(P))
        }
        operator fun minus(o: Point) = this + Point(P - o.x, o.y, o.z, (P - o.t).mod(P))
        operator fun times(k: BigInteger): Point { var r = ZERO; for (i in k.bitLength() - 1 downTo 0) { r += r; if (k.testBit(i)) r += this }; return r }
        fun encode(): ByteArray { val i = z.modInverse(P); val ax = x * i % P; val ay = y * i % P; return out(ay).also { if (ax.testBit(0)) it[31] = (it[31].toInt() or 0x80).toByte() } }

        companion object {
            fun decode(b: ByteArray): Point? {
                if (b.size != 32) return null
                val sign = b[31].toInt() and 0x80 != 0; val y = le(b).clearBit(255)
                if (y >= P) return null
                val y2 = y * y % P; val u = (y2 - ONE).mod(P); val v = (D * y2 + ONE).mod(P)
                val x2 = u * v.modInverse(P) % P
                var x = x2.modPow((P + BigInteger.valueOf(3)).shiftRight(3), P)
                if ((x * x - x2).mod(P).signum() != 0) x = x * I % P
                if ((x * x - x2).mod(P).signum() != 0) return null
                if (x.signum() == 0 && sign) return null
                if (x.testBit(0) != sign) x = P - x
                return Point(x, y, ONE, x * y % P)
            }
        }
    }

    companion object {
        private val ONE = BigInteger.ONE; private val TWO = BigInteger.TWO
        private val P = ONE.shiftLeft(255) - BigInteger.valueOf(19)
        private val L = ONE.shiftLeft(252) + BigInteger("27742317777372353535851937790883648493")
        private val D = (BigInteger.valueOf(-121665) * BigInteger.valueOf(121666).modInverse(P)).mod(P)
        private val D2 = (D * TWO).mod(P)
        private val I = TWO.modPow((P - ONE).shiftRight(2), P)
        private val ZERO = Point(BigInteger.ZERO, ONE, ONE, BigInteger.ZERO)
        private val BASE = Point.decode(ByteArray(32) { 0x66 }.also { it[0] = 0x58 })!!
        val M: Point; val N: Point

        /** M and N are the first points found by hashing a name, so nobody can know how they relate. */
        private fun found(seed: String): Point { var v = MessageDigest.getInstance("SHA-256").digest(seed.toByteArray()); while (true) { Point.decode(v)?.let { return it }; v = MessageDigest.getInstance("SHA-256").digest(v) } }
        init { M = found("edwards25519 point generation seed (M)"); N = found("edwards25519 point generation seed (N)") }

        private fun sha512(b: ByteArray) = MessageDigest.getInstance("SHA-512").digest(b)
        private fun le(b: ByteArray) = BigInteger(1, b.reversedArray())
        private fun out(n: BigInteger): ByteArray { val b = n.toByteArray(); val o = ByteArray(32); for (i in b.indices) { val j = b.size - 1 - i; if (j < 32) o[j] = b[i] }; return o }
    }
}
