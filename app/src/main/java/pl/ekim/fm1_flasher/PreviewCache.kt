package pl.ekim.fm1_flasher

import java.io.File

internal fun trimPreviewCache(directory: File, limit: Long = 24 * 1024 * 1024) {
    val files = directory.listFiles().orEmpty().filter { it.extension == "img" }.sortedBy { it.lastModified() }
    var bytes = files.sumOf { it.length() }
    for (file in files) {
        if (bytes <= limit) break
        val size = file.length()
        if (file.delete()) bytes -= size
    }
}
