package pl.ekim.fm1_flasher

import android.util.AtomicFile
import java.io.File

class AndroidPopularity internal constructor(
    private val cache: PopularityCache,
    private val online: () -> Boolean,
    private val get: (String, Int, (String) -> Boolean, () -> Boolean) -> CatalogResponse =
        { url, limit, permits, active -> SourceNetwork.request(url, limit, permits, active = active) },
) {
    internal companion object {
        fun create(database: CatalogDatabase): AndroidPopularity {
            val file by lazy { AtomicFile(File(database.context.filesDir, PopularityCache.PATH)) }
            val cache = PopularityCache(read = {
                file.openRead().use {
                    require(it.channel.size() <= PopularityCache.LIMIT)
                    it.readBytes()
                }
            }, write = { bytes ->
                val stream = file.startWrite()
                try {
                    stream.write(bytes)
                    stream.fd.sync()
                    file.finishWrite(stream)
                } catch (failure: Throwable) {
                    file.failWrite(stream)
                    throw failure
                }
            })
            return AndroidPopularity(cache, { !database.settings().offline })
        }
    }

    fun cached() = cache.cached()

    fun refresh(now: Long, sourceId: String?, sources: List<CatalogSource>) {
        cache.refreshForSync(now, sourceId, sources, online()) {
            val response = get(PopularityIndex.URL, PopularityIndex.LIMIT, { it == PopularityIndex.URL }, online)
            check(response.code == 200 && online())
            response.bytes
        }
    }
}
