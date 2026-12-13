package pl.ekim.fm1_flasher

import org.junit.Assert.*
import org.junit.Test
import java.io.Closeable

class PanelUsbPortsTest {
    private val selected = Endpoint(1, "/one", 3)
    private val second = Endpoint(2, "/one", 4)
    private val other = Endpoint(3, "/two", 5)
    private val input = PanelPort(selected, true, 2, "Private")
    private val output = PanelPort(second, false, 0, "Private")

    @Test fun allInterfacesAndPortNumbersOnOneAttachment() {
        val ports = listOf(input, input.copy(portNumber = 1), input.copy(portNumber = 0), output,
            output.copy(endpoint = other), input.copy(endpoint = other))
        val routes = panelRoutes(selected, 9, ports)
        assertEquals(listOf(2, 1, 0), routes.map { it.to.portNumber })
        assertTrue(routes.all { it.from == output && it.usbEpoch == 9L })
        assertTrue(panelRoutes(selected, 9, listOf(input)).isEmpty())
        assertTrue(panelRoutes(selected.copy(generation = 6), 9, ports).isEmpty())
        assertFalse(routes.first() in panelRoutes(selected, 10, ports))
        assertFalse(routes.first() in panelRoutes(selected, 9, listOf(input, output.copy(endpoint = second.copy(generation = 7)))))
    }

    private val route = PanelRoute(selected, 1, input, output)
    private val events = mutableListOf<String>()
    private fun port(label: String) = Closeable { events += label }

    private fun open(request: PanelRoute, valid: () -> Boolean = { true }, busy: Boolean = false) =
        openPanelPorts(request, valid, { endpoint ->
            events += "open ${endpoint.id}"
            port("device ${endpoint.id}")
        }, { _, number -> port("input $number") }, { _, number -> if (busy) null else port("output $number") })

    @Test fun rejectsCrossDeviceAndRevokedRequestsBeforeOpening() {
        assertTrue(runCatching { open(route.copy(from = output.copy(endpoint = other))) }.isFailure)
        assertTrue(runCatching { open(route, { false }) }.isFailure)
        assertTrue(events.isEmpty())
    }

    @Test fun busySecondPortUnwindsBothDevicesOnce() {
        assertTrue(runCatching { open(route, busy = true) }.isFailure)
        assertEquals(listOf("open 1","open 2","input 2","device 2","device 1"), events)
    }

    @Test fun deviceOpenedOnceAndClosedOnce() {
        val ports = open(route.copy(from = output.copy(endpoint = selected)))
        ports.close()
        ports.close()
        assertEquals(listOf("open 1","output 0","input 2","device 1"), events)
    }

    @Test fun cancellationRechecksAfterEachOpenAndClosesLateHandle() {
        assertTrue(runCatching { open(route, { events.isEmpty() }) }.isFailure)
        assertEquals(listOf("open 1","device 1"), events)
        val pending = PanelOpen<Closeable>()
        assertTrue(runCatching { pending.await { false } }.isFailure)
        pending.complete(port("late"))
        assertEquals("late", events.last())
    }
}
