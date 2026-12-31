package local.openhds.mobile

import org.junit.Assert.*
import org.junit.Test

class DeviceSessionTest {
    @Test fun fieldsStayInTheirOriginalSlots() {
        val id = DeviceIdentity.parse("OWON, HDS272S, , V1.2\r\n")
        assertNull(id.serial)
        assertEquals("V1.2", id.firmware)
        assertNull(DeviceIdentity.parse("OWON,HDS272S").firmware)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectUnknownDevice() {
        DeviceIdentity.parse("OWON,OTHER,S123,V1")
    }

    @Test fun queriesCannotReplaceAnInFlightRequest() {
        val device = DeviceSession()
        device.request(DeviceQuery.IDENTITY)
        device.request(DeviceQuery.MODE)
        assertEquals(DeviceQuery.IDENTITY, device.pending)
        device.complete(DeviceQuery.IDENTITY, "OWON,HDS272S,S123,V1")
        assertEquals("S123", device.identity?.serial)
        device.request(DeviceQuery.MODE)
        device.complete(DeviceQuery.MODE, "OSC\n")
        assertEquals("OSC", device.result)
        assertEquals("V1", device.identity?.firmware)
        assertNull(device.pending)
    }
}
