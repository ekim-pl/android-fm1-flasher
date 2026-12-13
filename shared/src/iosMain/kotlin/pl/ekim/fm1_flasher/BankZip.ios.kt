@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)
package pl.ekim.fm1_flasher

import kotlinx.cinterop.*
import platform.zlib.*

internal actual fun inflateBankEntry(raw: ByteArray, size: Int): ByteArray = memScoped {
    val stream = alloc<z_stream>()
    stream.zalloc = null
    stream.zfree = null
    stream.opaque = null
    require(inflateInit2(stream.ptr, -15) == Z_OK)
    try {
        val bytes = ByteArray(size + 1)
        raw.usePinned { input ->
            bytes.usePinned { output ->
                stream.next_in = input.addressOf(0).reinterpret()
                stream.avail_in = raw.size.toUInt()
                stream.next_out = output.addressOf(0).reinterpret()
                stream.avail_out = bytes.size.toUInt()
                require(inflate(stream.ptr, Z_FINISH) == Z_STREAM_END && stream.avail_in == 0u && stream.avail_out == 1u)
            }
        }
        bytes.copyOf(size)
    } finally { inflateEnd(stream.ptr) }
}
