package com.francorolhaiser.digi.core

import java.util.UUID
import kotlin.random.Random

enum class PetForm { COCOON, SERAPH, OPHANIM, CHERUB }
data class Pet(val form: PetForm = PetForm.COCOON, val evolvedWallMs: Long? = null) {
    init {
        require((form == PetForm.COCOON) == (evolvedWallMs == null))
        require(evolvedWallMs == null || evolvedWallMs >= 0L)
    }
}
object PetEvolution {
    const val REQUIRED_DAYS = 7
    const val MINUTES_PER_DAY = 240L
    fun productiveDays(records: List<Record>): Set<String> =
        records.asSequence().distinctBy { it.id }.filter { it.validFocus && it.origin == Origin.WEAR }
            .groupBy { it.localDate }.filterValues { day ->
                day.sumOf { it.activeMs } >= MINUTES_PER_DAY * MINUTE
            }.keys
    /** Deterministic for retry of the same event, uniformly bounded RNG. Do not derive form from habits. */
    fun choose(event: UUID): PetForm {
        val seed = event.mostSignificantBits xor event.leastSignificantBits
        return listOf(PetForm.SERAPH, PetForm.OPHANIM, PetForm.CHERUB)[Random(seed).nextInt(3)]
    }
    fun consider(current: Pet, records: List<Record>, event: UUID, wallMs: Long): Pet =
        if (current.form == PetForm.COCOON && productiveDays(records).size >= REQUIRED_DAYS)
            Pet(choose(event),wallMs) else current
}
