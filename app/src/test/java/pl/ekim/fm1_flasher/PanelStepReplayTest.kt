package pl.ekim.fm1_flasher

import org.junit.Assert.*
import org.junit.Test

class PanelStepReplayTest {
    @Test fun hundredStepsPerDirectionBetweenModifierEdges() {
        for (model in InstrumentModel.entries) for (sign in listOf(1,-1)) {
            val fm = model == InstrumentModel.FM1
            val wire = mutableListOf<ByteArray>()
            val stream = PanelStream(FleetDevice("1","Fixture",model=model),
                if (fm) PanelMode.REMOTE else PanelMode.BASE,null,{},{},wire::add)
            stream.tick(0)
            wire.clear()
            if (fm) stream.receive(Protocol.hex("f0 7d 46 53 01 00 00 00 00 01 00 00 00 f7"))
            else {
                stream.receive(Protocol.frame(0x50,byteArrayOf(4,1,-17,-17)))
                stream.receive(Protocol.frame(0x52,byteArrayOf(0,0,1,1,0,0,0)))
            }
            val queue = PanelCommands()
            queue.offer { press(10,ControlId(PanelKind.BUTTON,if (fm) 7 else 5)) }
            repeat(100) { queue.offer(PanelAction(ControlId(PanelKind.ENCODER,0),sign)) }
            queue.offer { release(10) }
            while (queue.runNext(stream)) Unit
            if (fm) {
                assertArrayEquals(Protocol.hex("f0 7d 46 53 07 07 01 f7"),wire.first())
                assertArrayEquals(Protocol.hex("f0 7d 46 53 07 07 00 f7"),wire.last())
                assertEquals(100*sign,wire.drop(1).dropLast(1).sumOf {
                    val delta = it[6].toInt()
                    if (delta > 63) delta-128 else delta
                })
            } else {
                for (n in 1..4) {
                    stream.tick(n*20L)
                    val op = if (n == 1 || n == 4) 1 else 3
                    val expected = listOf(1,63*sign,37*sign,0)[n-1]
                    assertArrayEquals(Protocol.frame(0x54, byteArrayOf(n.toByte(),op.toByte(),
                        if (op == 1) 5 else 3,expected.toByte(),0)),wire.last())
                    stream.receive(Protocol.frame(0x54,byteArrayOf(n.toByte(),op.toByte(),1)))
                }
            }
            assertEquals(4, wire.size)
        }
    }
}
