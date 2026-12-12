package pl.ekim.fm1_flasher

import kotlinx.serialization.json.*

/** One serialized I/O owner. Callers isolate diagnostic failures from device operations. */
class OperationLog(private val storage: AppStorage, private val dayFor: (Long) -> Long, private val clock: () -> Long) {
    constructor(storage: AppStorage, clock: () -> Long) : this(storage, ::localCalendarDay, clock)
    companion object {
        const val LIMIT = 256 * 1024 // Preserve the per-day bound on rewriting diagnostic data.
        const val TOTAL_LIMIT = 10 * 1024 * 1024
        const val PATH = "diagnostics/operations.jsonl" // Legacy single-file log.
        val DEFAULT_RETENTION = RetentionPeriod.SEVEN_DAYS
        val RETENTION_PERIODS = listOf(RetentionPeriod.ONE_HOUR, RetentionPeriod.ONE_DAY,
            RetentionPeriod.SEVEN_DAYS, RetentionPeriod.FOURTEEN_DAYS, RetentionPeriod.THIRTY_DAYS)
        private const val SETTINGS = "diagnostics/retention.json"
    }
    private fun path(day: Long) = "diagnostics/operations-$day.jsonl"
    private fun files(): List<Pair<Long, String>> = storage.list("diagnostics").mapNotNull { name ->
        Regex("operations-(-?[0-9]+)\\.jsonl").matchEntire(name)?.groupValues?.get(1)?.toLongOrNull()?.let { it to "diagnostics/$name" }
    }.sortedBy { it.first }
    fun retention(): RetentionPeriod = runCatching {
        val id = storage.read(SETTINGS, 128)?.decodeToString()
        RETENTION_PERIODS.find { it.id == id }
    }.getOrNull() ?: DEFAULT_RETENTION
    fun setRetention(id: String) {
        require(RETENTION_PERIODS.any { it.id == id })
        storage.write(SETTINGS, id.encodeToByteArray())
        maintain()
    }
    private fun read(path: String): List<String> = storage.read(path, LIMIT)?.decodeToString()
        ?.lineSequence()?.filter(String::isNotBlank)?.toList().orEmpty()
    private fun write(path: String, lines: List<String>) {
        var bytes = lines.sumOf { it.encodeToByteArray().size + 1 }
        var first = 0
        while (bytes > LIMIT && first < lines.size) { bytes -= lines[first].encodeToByteArray().size + 1; first++ }
        storage.write(path, lines.drop(first).joinToString("\n", postfix = "\n").encodeToByteArray())
    }
    private fun timestamp(line: String): Long? = runCatching {
        Json.parseToJsonElement(line).jsonObject.getValue("timeEpochMs").jsonPrimitive.long
    }.getOrNull()
    private fun migrate(keep: (Long) -> Boolean) {
        if (storage.size(PATH) == null) return
        val groups = read(PATH).mapNotNull { line ->
            timestamp(line)?.takeIf(keep)?.let { dayFor(it) to line }
        }.groupBy({ it.first }, { it.second })
        groups.forEach { (day, lines) ->
            // Retry after a failed migration must not duplicate previously copied records.
            val existing = read(path(day))
            write(path(day), (lines + existing).distinct())
        }
        storage.remove(PATH)
    }
    private fun enforceSizeLimit() {
        val remaining = files()
        var bytes = remaining.sumOf { storage.size(it.second) ?: 0 }
        for ((_, file) in remaining) {
            if (bytes <= TOTAL_LIMIT) break
            val size = storage.size(file) ?: 0
            storage.remove(file)
            bytes -= size
        }
    }
    fun maintain() = maintain(clock())

    private fun maintain(now: Long) {
        val period = retention()
        val hours = checkNotNull(period.hours)
        if (hours <= 24) {
            val duration = checkNotNull(period.millis)
            val cutoff = now.coerceAtLeast(Long.MIN_VALUE + duration) - duration
            migrate { it >= cutoff }
            for ((_, file) in files()) {
                val lines = read(file)
                val recent = lines.filter { line -> timestamp(line)?.let { it >= cutoff } == true }
                if (recent.isEmpty()) storage.remove(file)
                else if (recent.size != lines.size) write(file, recent)
            }
        } else {
            val oldest = dayFor(now) - hours / 24 + 1
            migrate { dayFor(it) >= oldest }
            files().filter { it.first < oldest }.forEach { storage.remove(it.second) }
        }
        enforceSizeLimit()
    }
    fun append(level: String, event: String, message: String = "") {
        val timestamp = clock()
        maintain(timestamp)
        val clean = message
            .replace(Regex("([A-Za-z][A-Za-z0-9+.-]*://[^\\s?#]+)[?#][^\\s]*"), "$1[redacted]")
            .replace(Regex("(?i)(authorization\\s*[:=]\\s*)[^\\r\\n]+"), "$1[redacted]")
            .replace(Regex("(?i)(\"?(?:access_token|refresh_token|client_secret|password)\"?\\s*[:=]\\s*)(\"[^\"]*\"|[^\\s,}]+)"), "$1[redacted]")
            .take(2048)
        val line = buildJsonObject { put("timeEpochMs", timestamp); put("level", level); put("event", event.take(80)); put("message", clean) }.toString()
        val file = path(dayFor(timestamp))
        write(file, read(file) + line)
        enforceSizeLimit()
    }
    fun export(): String {
        maintain()
        return files().flatMap { read(it.second) }.joinToString("\n").let { if (it.isEmpty()) it else "$it\n" }
    }
    fun clear() {
        files().forEach { storage.remove(it.second) }
        storage.remove(PATH)
    }
}
