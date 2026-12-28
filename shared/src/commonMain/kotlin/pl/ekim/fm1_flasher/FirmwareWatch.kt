package pl.ekim.fm1_flasher

import kotlinx.serialization.json.*

enum class WatchScope { OFFER, REPOSITORY, STABLE, BETA }
enum class WatchChange { RELEASE, REPLACED, BLOCKED, RESTORED }

data class WatchRule(val source: String, val scope: WatchScope, val target: String) {
    fun matches(entry: CatalogEntry): Boolean = entry.sourceId == source && when (scope) {
        WatchScope.OFFER -> entry.id == target
        else -> entry.repo.equals(target, ignoreCase = true) && when (scope) {
            WatchScope.STABLE -> !entry.beta
            WatchScope.BETA -> entry.beta
            else -> true
        }
    }

    companion object {
        fun from(entry: CatalogEntry, scope: WatchScope): WatchRule {
            require(entry.sourceId != CatalogSource.LOCAL)
            if (scope != WatchScope.OFFER) require(validRepo(entry.repo))
            return WatchRule(entry.sourceId, scope, if (scope == WatchScope.OFFER) entry.id else entry.repo.lowercase())
        }
    }
}

data class WatchMark(val id: String, val product: String, val label: String, val hash: String, val blocked: Boolean) {
    constructor(e: CatalogEntry) : this(e.id, e.product, e.version.ifBlank { e.tag.orEmpty() }.ifBlank { e.product }.take(256),
        e.sha256, e.blocked)
}

data class Watched(val rule: WatchRule, val title: String, val marks: List<WatchMark>)
data class WatchEvent(val id: Long, val revision: Long, val time: Long, val rule: WatchRule,
    val title: String, val change: WatchChange, val before: WatchMark?, val after: WatchMark, val read: Boolean = false)

sealed interface WatchEdit {
    data class Follow(val rule: WatchRule, val key: String) : WatchEdit
    data class Stop(val rule: WatchRule) : WatchEdit
    data class Read(val id: Long) : WatchEdit
    data class Notify(val enabled: Boolean) : WatchEdit
}

/** Persist with the matching catalog snapshot. Missing offers never imply withdrawal. */
data class FirmwareWatch(
    val rules: List<Watched> = emptyList(), val events: List<WatchEvent> = emptyList(),
    val revision: Long = 0, val sequence: Long = 0, val notify: Boolean = false,
) {
    val unread get() = events.count { !it.read }

    fun edit(action: WatchEdit, catalog: Catalog): FirmwareWatch = when (action) {
        is WatchEdit.Follow -> {
            val entry = catalog.entries.single { it.key == action.key }
            require(WatchRule.from(entry, action.rule.scope) == action.rule && catalog.source(entry)?.active == true)
            if (rules.any { it.rule == action.rule }) this else {
                val baseline = catalog.entries.filter(action.rule::matches).map(::WatchMark)
                copy(rules = rules + Watched(action.rule, entry.name.take(160), baseline))
            }
        }
        is WatchEdit.Stop -> copy(rules = rules.filterNot { it.rule == action.rule })
        is WatchEdit.Read -> copy(events = events.map { if (it.id == action.id) it.copy(read = true) else it })
        is WatchEdit.Notify -> copy(notify = action.enabled)
    }

    fun sync(source: CatalogSource, entries: List<CatalogEntry>, time: Long): FirmwareWatch {
        if (!source.active || rules.none { it.rule.source == source.id }) return this
        val changes = mutableListOf<WatchEvent>()
        var serial = sequence
        val next = rules.map { watch ->
            val rule = watch.rule
            if (rule.source != source.id) return@map watch
            val matches = entries.filter { rule.matches(it) && (it.blocked || it.chip != "unsupported") }
                .sortedBy { it.id }
            val marks = watch.marks.associateBy { it.id }.toMutableMap()
            val known = watch.marks.map { it.product to it.hash }.toMutableSet()
            for (entry in matches) {
                val mark = WatchMark(entry)
                val old = marks[mark.id]
                val newBytes = known.add(mark.product to mark.hash)
                val change = when {
                    mark.blocked -> if (old?.blocked == true) null else WatchChange.BLOCKED
                    old?.blocked == true -> WatchChange.RESTORED
                    old == null -> if (newBytes) WatchChange.RELEASE else null
                    old.product == mark.product && old.hash == mark.hash -> null
                    old.label == mark.label && old.hash != mark.hash -> WatchChange.REPLACED
                    else -> WatchChange.RELEASE
                }
                if (change != null) {
                    val previous = old ?: watch.marks.lastOrNull { !it.blocked }
                    changes += WatchEvent(++serial, revision + 1, time, rule, entry.name.take(160), change, previous, mark)
                }
                if (old != mark) {
                    marks.remove(mark.id)
                    marks[mark.id] = mark
                }
            }
            watch.copy(title = if (rule.scope == WatchScope.OFFER) matches.singleOrNull()?.name?.take(160)
                ?: watch.title else watch.title, marks = marks.values.toList())
        }
        return copy(rules = next, events = (changes.asReversed() + events).take(200),
            revision = revision + 1, sequence = serial)
    }

    fun encode(): JsonObject = buildJsonObject {
        put("revision", revision); put("sequence", sequence); put("notify", notify)
        put("rules", JsonArray(rules.map { w -> buildJsonObject {
            rule(w.rule); put("title", w.title); put("marks", JsonArray(w.marks.map { it.json() }))
        } }))
        put("events", JsonArray(events.map { e -> buildJsonObject {
            rule(e.rule); put("title", e.title); put("id", e.id); put("revision", e.revision)
            put("time", e.time); put("change", e.change.name); put("read", e.read)
            e.before?.let { put("before", it.json()) }; put("after", e.after.json())
        } }))
    }

    companion object {
        private fun JsonObjectBuilder.rule(r: WatchRule) {
            put("source", r.source); put("scope", r.scope.name); put("target", r.target)
        }
        private fun JsonObject.rule() = WatchRule(string("source"), WatchScope.valueOf(string("scope")), string("target"))
        private fun WatchMark.json() = buildJsonObject {
            put("id", id); put("product", product); put("label", label); put("hash", hash); put("blocked", blocked)
        }
        private fun JsonObject.mark() = WatchMark(string("id"), string("product"), string("label"), string("hash"), flag("blocked"))
        fun decode(obj: JsonObject): FirmwareWatch = with(obj) {
            FirmwareWatch(array("rules").map { with(it.jsonObject) {
                Watched(rule(), string("title"), array("marks").map { m -> m.jsonObject.mark() })
            } }, array("events").map { with(it.jsonObject) {
                WatchEvent(number("id"), number("revision"), number("time"), rule(), string("title"),
                    WatchChange.valueOf(string("change")), get("before")?.jsonObject?.mark(), getValue("after").jsonObject.mark(), flag("read"))
            } }, number("revision"), number("sequence"), flag("notify"))
        }
        fun decode(text: String) = decode(Json.parseToJsonElement(text).jsonObject)
    }
}
