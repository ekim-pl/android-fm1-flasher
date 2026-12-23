package pl.ekim.fm1_flasher

enum class ClockTransport { USB, BLE }
enum class ClockDecision { EMPTY, LIMIT, DUPLICATE, CONFIRM, READY }
data class ClockTarget(val id: String, val transport: ClockTransport, val deviceKey: String, val unitKey: String? = null)

object ClockSelection {
    fun validate(targets: List<ClockTarget>, confirmedIds: Set<String>): ClockDecision {
        if (targets.isEmpty()) return ClockDecision.EMPTY
        if (targets.size > 3) return ClockDecision.LIMIT
        val ids = targets.map { it.id }.toSet()
        val known = targets.mapNotNull { it.unitKey }
        if (ids.size != targets.size || known.distinct().size != known.size ||
            targets.distinctBy { it.transport to it.deviceKey }.size != targets.size) return ClockDecision.DUPLICATE
        if (targets.any { it.transport != targets.first().transport } && ids != confirmedIds)
            return ClockDecision.CONFIRM
        return ClockDecision.READY
    }
}
