package com.theveloper.pixelplay.listenparty

/** Small repeatable randomness for the simulations (xorshift). */
class Dice(seed: Long) {
    private var state = if (seed == 0L) 88_172_645_463_325_252L else seed
    fun next(bound: Long): Long {
        state = state xor (state shl 13)
        state = state xor (state ushr 7)
        state = state xor (state shl 17)
        return ((state % bound) + bound) % bound
    }
    fun around(spread: Long): Long = next(2 * spread + 1) - spread
}

/**
 * A guest's player with the faults of a real one: it takes time to load, starts late by an amount it does not know, runs on
 * a crystal of its own, and its readings wobble. [truePos] is what is really heard.
 */
class SimulatedPlayer(
    private val dice: Dice,
    private val startLatencyUs: Long,
    private val latencyWobbleUs: Long = 4_000,
    private val crystalPpm: Long = 0,
    private val readingWobbleUs: Long = 2_000,
    private val loadUs: Long = 400_000,
    private val leadUs: Long = 250_000,
) {
    var key: String? = null
    var queued: String? = null
    var audible = true
    var starts = 0
    var loads = 0
    var failNext = false
    private var failed = false
    private var readyAtUs = 0L
    private var anchorPos = 0L
    private var anchorUs = 0L
    private var soundFromUs = Long.MAX_VALUE
    private var ratePpm = 1_000_000L

    fun truePos(nowUs: Long): Long =
        if (nowUs < soundFromUs) anchorPos else anchorPos + (nowUs - anchorUs) * (ratePpm + crystalPpm) / 1_000_000

    fun isPlaying(nowUs: Long): Boolean = nowUs >= soundFromUs

    fun snapshot(nowUs: Long): PlayerSnapshot = PlayerSnapshot(
        key = key,
        nextKey = queued,
        ready = key != null && !failed && nowUs >= readyAtUs,
        playing = isPlaying(nowUs),
        posUs = maxOf(truePos(nowUs) + dice.around(readingWobbleUs), 0),
        failed = failed,
    )

    fun carryOut(command: PlayerCommand, nowUs: Long) {
        when (command) {
            is PlayerCommand.Load -> {
                loads++
                key = command.key
                queued = null
                failed = failNext
                readyAtUs = nowUs + loadUs
                anchorPos = command.posUs
                soundFromUs = Long.MAX_VALUE
            }
            is PlayerCommand.Start -> {
                starts++
                if (key != command.key) { key = command.key; queued = null }
                val aim = nowUs + leadUs
                val begins = aim + startLatencyUs + dice.around(latencyWobbleUs)
                anchorPos = command.line.posAt(aim)
                anchorUs = begins
                soundFromUs = begins
                ratePpm = command.line.ratePpm
            }
            is PlayerCommand.Pause -> {
                key = command.key
                anchorPos = command.posUs
                soundFromUs = Long.MAX_VALUE
            }
            is PlayerCommand.Rate -> {
                anchorPos = truePos(nowUs)
                anchorUs = nowUs
                ratePpm = command.ratePpm
            }
            is PlayerCommand.Audible -> audible = command.on
        }
    }

    /** The song ended and the queued one follows by itself, as a gapless player does. */
    fun goOn(nowUs: Long) {
        key = queued
        queued = null
        anchorPos = 0
        anchorUs = nowUs
        soundFromUs = nowUs
    }

    /** The network dried up, or a call took the sound. */
    fun stall(nowUs: Long) {
        anchorPos = truePos(nowUs)
        soundFromUs = Long.MAX_VALUE
    }
}
