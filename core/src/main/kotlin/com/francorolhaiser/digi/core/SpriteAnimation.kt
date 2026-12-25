package com.francorolhaiser.digi.core

/** Row order of the approved 64px sprite atlases. Timings match the v4 source GIFs. */
enum class SpriteAnimation(private val durations: List<Long>) {
    IDLE(listOf(720,450,720,450)),
    FOCUS(listOf(700,440,760)),
    REST(listOf(900,700,1100)),
    PAUSE(listOf(650,450,650)),
    TALK(listOf(260,260,300)),
    APPROVE(listOf(450,280,600)),
    HAPPY(listOf(240,220,340)),
    ENCOURAGE(listOf(450,350,550)),
    CELEBRATE(listOf(230,220,340));

    data class Frame(val column: Int, val remainingMs: Long)
    fun at(elapsedMs: Long, form: PetForm): Frame {
        val times = if (this == IDLE && form == PetForm.OPHANIM) durations.take(3) else durations
        var offset = elapsedMs.coerceAtLeast(0) % times.sum()
        for ((i, duration) in times.withIndex()) {
            if (offset < duration) return Frame(if (i == 3) 1 else i, duration-offset)
            offset -= duration
        }
        error("Invalid sprite timing")
    }
}
