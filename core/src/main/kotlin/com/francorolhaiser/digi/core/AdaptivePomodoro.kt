package com.francorolhaiser.digi.core

import java.util.UUID

/** Locally ordered history cursor. A proposal survives app closure until explicitly resolved.
 * The Wear history is append-only; synchronization must not reorder it or inject phone records. */
data class Adaptation(val afterRecordCount: Int = 0, val proposal: FocusProposal? = null) {
    init { require(afterRecordCount >= 0) }
}
data class FocusProposal(val fromMinutes: Int, val toMinutes: Int, val evidence: List<UUID>) {
    init {
        require(fromMinutes in 10..90 && toMinutes in 10..90 && fromMinutes != toMinutes)
        require(evidence.size == 3 && evidence.distinct().size == 3)
    }
}
object AdaptivePomodoro {
    fun consider(state: State): Adaptation {
        val old = state.adaptation
        if (old.proposal != null) return old
        val current = state.settings.focusMinutes
        val recent = state.records.drop(old.afterRecordCount).filter {
            it.validFocus && it.plannedMs == current * MINUTE && it.origin == state.origin
        }.takeLast(3)
        if (recent.size != 3) return old
        val evaluations = recent.map { it.evaluation!! }
        val increment = when {
            evaluations.all { it.score!! >= 8 && it.canContinue == true } -> 5
            evaluations.count { it.score!! <= 5 } >= 2 -> -5
            else -> 0
        }
        val target = (current + increment).coerceIn(10, 90)
        if (target == current) return old
        return old.copy(proposal = FocusProposal(current, target, recent.map { it.id }))
    }
}
