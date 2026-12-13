package pl.ekim.fm1_flasher

internal object PanelVectors {
    fun fs(body: String) = Protocol.hex("F0 7D 46 53 $body F7")
    fun bs(body: String) = Protocol.hex("F0 7D 42 53 $body F7")
    val corner = fs("01 6f 01 6f 01 01 00 70 03")
    val home = fs("07 08 01")
    val lights = fs("05 01 00 00 20 00 02")
}
