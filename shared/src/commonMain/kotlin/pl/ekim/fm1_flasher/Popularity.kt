package pl.ekim.fm1_flasher

import kotlinx.serialization.json.*
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

data class PopularityStats(val stars: Long, val downloads: Long?, val forks: Long, val score: Double, val observedAt: Long)

class PopularityIndex private constructor(
    val updated: Long, private val repositories: Map<String, PopularityStats>,
) {
    fun lookup(repo: String) = repositories[repo.lowercase()]

    companion object {
        const val URL = "https://raw.githubusercontent.com/ekim-pl/awesome-fm1/main/popularity.json"
        const val LIMIT = 2 * 1024 * 1024
        val EMPTY = PopularityIndex(Long.MIN_VALUE, emptyMap())
        private val key = Regex("[a-z0-9-]+/[a-z0-9_.-]+")
        private val timestamp = Regex("""[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}Z""")
        private val integer = Regex("0|[1-9][0-9]*")
        private val number = Regex("""-?(0|[1-9][0-9]*)(\.[0-9]+)?([eE][+-]?[0-9]+)?""")

        private fun validKey(value: String) = key.matches(value) && value.substringAfter('/') !in setOf(".", "..")
        private fun JsonElement.string() = jsonPrimitive.also { require(it.isString) }.content
        private fun JsonElement.numeric(pattern: Regex) = jsonPrimitive.also {
            require(!it.isString && pattern.matches(it.content))
        }.content
        private fun JsonElement.count() = numeric(integer).toLong()

        @OptIn(ExperimentalTime::class)
        private fun JsonElement.time(): Long {
            val value = string()
            require(timestamp.matches(value))
            val instant = Instant.parse(value)
            require(instant.toString() == value)
            return instant.toEpochMilliseconds()
        }

        fun parse(bytes: ByteArray): PopularityIndex {
            require(bytes.size <= LIMIT)
            val root = parseObject(bytes.decodeToString(throwOnInvalidSequence = true), LIMIT)
            require(root.getValue("schemaVersion").count() == 1L && root.getValue("algorithmVersion").count() == 1L)
            val updated = root.getValue("updated").time()
            val records = root.getValue("repositories").jsonObject
            require(records.isNotEmpty())
            val stats = mutableMapOf<String, PopularityStats>()
            for ((repo, record) in records) {
                require(validKey(repo))
                val fields = record.jsonObject
                val observed = fields.getValue("observedAt").time()
                val score = fields.getValue("score").numeric(number).toDouble()
                require(observed <= updated && score in 0.0..100.0)
                stats[repo] = PopularityStats(fields.getValue("stars").count(),
                    fields.getValue("downloads").takeUnless { it is JsonNull }?.count(),
                    fields.getValue("forks").count(), score, observed)
            }
            for ((alias, target) in root.getValue("aliases").jsonObject) {
                val canonical = target.string()
                require(validKey(alias) && alias !in records && canonical in records)
                stats[alias] = stats.getValue(canonical)
            }
            return PopularityIndex(updated, stats)
        }
    }
}

/** Owned by the library worker. Publish in memory only after the atomic write succeeds. */
class PopularityCache(private val read: () -> ByteArray?, private val write: (ByteArray) -> Unit) {
    companion object {
        const val PATH = "library/popularity-v1.json"
        const val LIMIT = PopularityIndex.LIMIT + 4096
    }

    private data class Snapshot(val fetchedAt: Long, val index: PopularityIndex)
    private var memory: Snapshot? = null

    private inline fun optional(block: () -> Snapshot): Snapshot? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    fun cached(): PopularityIndex {
        memory?.let { return it.index }
        memory = optional {
            val bytes = requireNotNull(read())
            require(bytes.size <= LIMIT)
            val root = parseObject(bytes.decodeToString(throwOnInvalidSequence = true), LIMIT)
            val time = root.getValue("fetchedAt").jsonPrimitive
            require(!time.isString && time.long >= 0)
            Snapshot(time.long, PopularityIndex.parse(root.getValue("document").jsonObject.toString().encodeToByteArray()))
        } ?: Snapshot(0, PopularityIndex.EMPTY)
        return checkNotNull(memory).index
    }

    fun refresh(now: Long, fetch: () -> ByteArray): PopularityIndex {
        val old = cached()
        val last = checkNotNull(memory).fetchedAt
        if (old !== PopularityIndex.EMPTY && now >= last && now - last < 24 * CatalogSource.HOUR) return old
        val next = optional {
            val bytes = fetch()
            val index = PopularityIndex.parse(bytes)
            require(index.updated >= old.updated)
            write("""{"fetchedAt":$now,"document":""".encodeToByteArray() + bytes + "}".encodeToByteArray())
            Snapshot(now, index)
        } ?: return old
        memory = next
        return next.index
    }
}

private val popularitySources = setOf("awesome-fm1", CatalogSource.AWESOME_TFH,
    CatalogSource.AWESOME_MUTANT, CatalogSource.AWESOME_UNSTABLE)

fun PopularityCache.refreshForSync(now: Long, sourceId: String?, sources: List<CatalogSource>,
                                   online: () -> Boolean, fetch: () -> ByteArray) {
    if (sourceId == null && sources.any { it.active && it.builtin && it.id in popularitySources }) {
        refresh(now) {
            check(online())
            fetch()
        }
    }
}
