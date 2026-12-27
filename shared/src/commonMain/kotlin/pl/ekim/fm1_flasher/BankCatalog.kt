package pl.ekim.fm1_flasher

enum class BankSlot { A, B, C, D }

data class BankEntry(
    val key: String, val name: String, val author: String, val tags: String, val revision: String,
    val sha256: String, val url: String, val origin: String, val license: String,
    val size: Int = Dx7Bank.SIZE, val format: String = "syx",
)

data class BankRef(
    val id: String, val name: String, val sha256: String, val payloadHash: String,
    val source: String, val revision: String, val created: Long, val provenance: String = "",
)
data class BankSetRef(val id: String, val name: String, val slots: Map<BankSlot, BankRef>, val created: Long)

data class BankLibraryView(
    val catalog: List<BankEntry> = emptyList(), val local: List<BankRef> = emptyList(),
    val sets: List<BankSetRef> = emptyList(), val favorites: Set<String> = emptySet(),
    val voices: Map<String, List<String>> = emptyMap(), val query: String = "", val filter: Int = 0,
    val sources: List<String> = emptyList(), val catalogError: Boolean = false,
    private val decoded: Map<String, Dx7Bank> = emptyMap(),
) {
    fun compare(original: BankSetRef, slot: BankSlot, replacementId: String): List<Int>? {
        val saved = decoded[original.slots[slot]?.id] ?: return null
        return decoded[replacementId]?.let(saved::differences)
    }
}

enum class BankOp {
    IMPORT_FILE, SYX, PACKED, ZIP, EXPORT, EXPORT_SET, DOWNLOAD, FAVORITE, FILTER, SAVE_SET, CLEAR, FACTORY,
    REFRESH_SOURCE, REMOVE_SOURCE, EDIT, RECEIVE, ARM, CANCEL, PLAN, CONFIRM, DECLARE, MANUAL,
}

data class BankAction(
    val op: BankOp, val id: String = "", val name: String = "",
    val slots: Map<BankSlot, String> = emptyMap(), val edits: List<VoiceEdit> = emptyList(),
    val portId: String = "",
) {
    fun targets(endpoint: Endpoint) = portId == "${endpoint.id}:${endpoint.usbPath}:${endpoint.generation}"
}

fun BankLibraryView.matches(ref: BankRef, text: String): List<Int> =
    voices[ref.id].orEmpty().mapIndexedNotNull { i, name -> i.takeIf { name.contains(text, true) } }
