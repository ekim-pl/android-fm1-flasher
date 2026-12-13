package pl.ekim.fm1_flasher

/** Separate port type so ordinary firmware sessions keep the smaller SysEx limit. */
interface BankInput {
    @Throws(Exception::class) fun openBank(port: ProbePort): MidiConnection
}

class BankCapture(private val input: BankInput, private val port: ProbePort, private val alive: () -> Unit) {
    private var endpoint: Endpoint? = null

    private fun <T> connected(action: (MidiConnection) -> T): T {
        alive()
        val result = input.openBank(port).use { link ->
            alive()
            check(link.endpoint.id == port.id && link.endpoint.generation == port.generation)
            check(endpoint == null || endpoint == link.endpoint)
            endpoint = link.endpoint
            link.send(Protocol.identityQuery)
            check(Protocol.identity(checkNotNull(link.receive(2000))) == Dx7Transfer.profile)
            check(link.receive(200) == null)
            alive()
            action(link)
        }
        alive()
        return result
    }

    fun probe() = connected { }

    fun receive(arm: () -> Unit, listening: () -> Unit): Dx7Bank {
        check(endpoint != null)
        arm()
        return connected { link ->
            listening()
            val until = monotonicTimeMillis() + 60_000
            var data: ByteArray? = null
            while (data == null && monotonicTimeMillis() < until) {
                alive()
                data = link.receive(200)
            }
            val bank = Dx7Bank.parseSyx(checkNotNull(data))
            check(link.receive(200) == null)
            bank
        }
    }
}
