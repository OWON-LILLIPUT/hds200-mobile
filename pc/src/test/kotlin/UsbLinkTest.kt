package local.openhds.mobile

import org.junit.Assert.*
import org.junit.Test

class UsbLinkTest {
    @Test fun detectionPreservesThePreviousResultUntilThereIsANewOne() {
        val link = UsbLink(initial = UsbPhase.Missing)
        link.retry()
        assertTrue(link.phase.detecting)
        assertEquals(UsbPhase.Missing, link.display.phase)
        link.change(UsbPhase.Opening)
        assertEquals(UsbPhase.Missing, link.display.phase)
        link.fail(IllegalStateException("USB 正在被占用"))
        val failure = UsbPresentation(UsbPhase.Failed, "USB 正在被占用")
        assertEquals(failure, link.display)
        link.retry()
        assertEquals(failure, link.display)
        link.home()
        assertEquals(UsbPresentation(UsbPhase.Idle), link.display)
    }

    @Test fun homeIgnoresCableEventsAndLatePermissionResults() {
        val link = UsbLink(phone = true)
        link.deviceChanged(attached = true)
        link.deviceChanged(attached = false)
        link.retry()
        assertFalse(link.inspect("scope", true) { fail() })
        assertEquals(UsbPhase.Idle, link.phase)
        assertEquals(0, link.revision)

        link.detect()
        link.inspect("scope", false) { fail() }
        link.retry()
        link.inspect("scope", false) {}
        assertEquals(UsbPhase.Permission, link.phase)
        assertFalse(link.phase.detecting)
        assertEquals(UsbPhase.Permission, link.display.phase)
        val request = link.revision
        link.home()
        link.permissionResult(request, "scope", true)
        assertEquals(UsbPhase.Idle, link.phase)
        link.detect()
        link.inspect("scope", false) { fail() }
        assertEquals(UsbPhase.Ready, link.phase)
    }

    @Test fun missingDeviceDoesNotRequestPermission() {
        val link = UsbLink(phone = true)
        link.detect()
        assertFalse(link.inspect(null, false) { fail() })
        assertEquals(UsbPhase.Missing, link.phase)
        link.retry()
        assertEquals(UsbPhase.Checking, link.phase)
        assertFalse(link.inspect(null, false) { fail() })
        assertEquals(UsbPhase.Missing, link.phase)
        assertNull(link.reason)
    }

    @Test fun permissionRequiresActionAndGrantRequiresAnotherDeviceCheck() {
        val link = UsbLink(phone = true)
        link.detect()
        val requests = mutableListOf<String>()
        fun inspect() = link.inspect("scope", false) { requests += it }
        assertFalse(inspect())
        assertEquals(UsbPhase.Ready, link.phase)
        assertTrue(requests.isEmpty())
        link.retry()
        assertFalse(inspect())
        assertEquals(UsbPhase.Permission, link.phase)
        val first = link.revision
        link.retry()
        assertEquals(first, link.revision)
        link.permissionResult(first, "scope", false)
        assertEquals(UsbPhase.Denied, link.phase)
        link.retry()
        assertFalse(inspect())
        link.permissionResult(first, "scope", true)
        assertEquals(UsbPhase.Permission, link.phase)
        link.permissionResult(link.revision, "scope", true)
        assertEquals(UsbPhase.Checking, link.phase)
        assertTrue(link.inspect("scope", true) { fail() })
        assertEquals(listOf("scope", "scope"), requests)
    }

    @Test fun detachOrReplacementInvalidatesAuthorization() {
        val link = UsbLink(phone = true, initial = UsbPhase.Ready)
        link.retry()
        link.inspect("scope", false) {}
        val request = link.revision
        link.disconnect()
        link.permissionResult(request, "scope", true)
        assertEquals(UsbPhase.Disconnected, link.phase)
        link.retry()
        link.inspect("scope", false) {}
        link.permissionResult(link.revision, "other", true)
        assertEquals(UsbPhase.Disconnected, link.phase)
    }

    @Test fun openingFailureAndLossAreDifferentFromMissingDevice() {
        val link = UsbLink(initial = UsbPhase.Checking)
        link.fail(UsbNotFound())
        assertEquals(UsbPhase.Missing, link.phase)
        link.retry()
        link.change(UsbPhase.Opening)
        link.fail(IllegalStateException("USB 正在被占用"))
        assertEquals(UsbPhase.Failed, link.phase)
        assertEquals("USB 正在被占用", link.reason)
        link.retry()
        assertNull(link.reason)
        link.change(UsbPhase.Connected)
        link.fail(IllegalStateException("USB 通信中断"))
        assertEquals(UsbPhase.Lost, link.phase)
    }
}
