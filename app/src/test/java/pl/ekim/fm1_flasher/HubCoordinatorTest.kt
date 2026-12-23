package pl.ekim.fm1_flasher

import org.junit.Assert.*
import org.junit.Test

class HubCoordinatorTest {
    @Test fun threeIdenticalNamesPrivateAndLoader() {
        val ports = List(3) { PanelPort(Endpoint(it,"/usb/$it",5),true,0,"JIANT") }
        val candidates = usbClockRoutes(ports + listOf(ports[0].copy(toInstrument=false),
            ports[1].copy(portNumber=1,name="SMK-37 Pro Private")),emptySet()) { 10 }
        assertEquals(3,candidates.map { it.target.id }.distinct().size)
        assertEquals(2,usbClockRoutes(ports,setOf("/usb/1")) { 10 }.size)
        assertNotEquals(candidates,usbClockRoutes(ports,emptySet()) { 11 })
    }

    @Test fun sameNameAndChannelKeepIndependentPositionsAcrossReordering() {
        val group = List(3) { i ->
            val route = HubRoute(ClockTarget("usb:$i", ClockTransport.USB, "/usb/$i"))
            HubOutput(route, "FM-1", "USB", selected = true)
        }
        val points = listOf(XyPoint(0,127), XyPoint(25,49), XyPoint(127,0))
        var state = HubState(outputs = group, phase = HubPhase.READY)
        for (i in group.indices) state = state.withPosition(group[i].id, points[i])
        state = state.copy(outputs = state.outputs.reversed(), phase = HubPhase.PLAYING)
        assertEquals(points.reversed(), state.selected.map { it.position })
        assertEquals(state, state.withPosition("disconnected", XyPoint(1,1)))
    }

    @Test fun staleGrantAndDetachStorm() {
        val gate = HubReservation()
        val token = gate.reserve()!!
        assertNull(gate.reserve())
        gate.release()
        val later = gate.reserve()!!
        assertFalse(gate.isCurrent(token))
        assertTrue(gate.isCurrent(later))
    }

    @Test fun threeRadiosRepeatedAdvertisementsAndStaleResults() {
        val found = BleCandidates<String>()
        val scan = found.begin()
        for (i in listOf(1,2,2,3)) found.observe(scan,"radio$i")
        assertEquals(3,found.devices.size)
        found.end()
        found.observe(scan,"late")
        assertEquals(3,found.devices.size)
        found.begin()
        found.observe(scan,"old")
        assertTrue(found.devices.isEmpty())
    }
}
