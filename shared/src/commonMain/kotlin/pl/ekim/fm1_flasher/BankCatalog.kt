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
)
