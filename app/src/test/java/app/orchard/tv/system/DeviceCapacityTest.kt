package app.orchard.tv.system

import app.orchard.tv.ui.device.DeviceInfoState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceCapacityTest {
    @Test fun memorySampleUsesDecimalGigabytesAndRoundFraction() {
        val cap = CapacityFormat.capacity(2_300_000_000L, 4_000_000_000L)
        assertNotNull(cap)
        assertEquals("2.3", cap!!.used)
        assertEquals("4", cap.total)
        assertEquals(SizeUnit.GB, cap.unit)
        assertEquals(0.575f, cap.fraction, 1e-4f)
    }

    @Test fun storageSampleUsesDecimalGigabytes() {
        val cap = CapacityFormat.capacity(12_000_000_000L, 32_000_000_000L)
        assertNotNull(cap)
        assertEquals("12", cap!!.used)
        assertEquals("32", cap.total)
        assertEquals(SizeUnit.GB, cap.unit)
        assertEquals(0.375f, cap.fraction, 1e-4f)
    }

    @Test fun belowOneGigabyteUsesMegabytesForBothValues() {
        val cap = CapacityFormat.capacity(250_000_000L, 800_000_000L)
        assertNotNull(cap)
        assertEquals(SizeUnit.MB, cap!!.unit)
        assertEquals("250", cap.used)
        assertEquals("800", cap.total)
    }

    @Test fun invalidReadingsAreRejectedInsteadOfDrawingZeroOrFullBars() {
        assertNull(CapacityFormat.capacity(0L, 0L))
        assertNull(CapacityFormat.capacity(-1L, 4_000_000_000L))
        assertNull(CapacityFormat.capacity(1_000_000_000L, -4L))
        assertNull(CapacityFormat.amount(-1L))
    }

    @Test fun overflowAndOverTotalAreClamped() {
        val cap = CapacityFormat.capacity(Long.MAX_VALUE, Long.MAX_VALUE)
        assertNotNull(cap)
        assertTrue(cap!!.fraction in 0f..1f)
        assertEquals(1f, cap.fraction, 1e-4f)
        val over = CapacityFormat.capacity(9_000_000_000L, 4_000_000_000L)
        assertNotNull(over)
        assertEquals("4", over!!.used)
        assertEquals(1f, over.fraction, 1e-4f)
    }

    @Test fun numberFormattingKeepsAtMostOneDecimal() {
        assertEquals("2", CapacityFormat.number(2.0))
        assertEquals("2.3", CapacityFormat.number(2.34))
        assertEquals("0.8", CapacityFormat.number(0.75))
        assertEquals("0", CapacityFormat.number(-1.0))
        assertEquals("0", CapacityFormat.number(Double.NaN))
    }

    @Test fun uptimeSplitsDaysHoursMinutes() {
        val (d, h, m) = DeviceInfoState.uptimeParts((2L * 24 * 60 + 3 * 60 + 7) * 60_000L)
        assertEquals(2L, d)
        assertEquals(3L, h)
        assertEquals(7L, m)
        assertEquals(Triple(0L, 0L, 0L), DeviceInfoState.uptimeParts(-5L))
    }

    @Test fun modelCleaningDropsUnknownAndDuplicateBrand() {
        assertEquals("Xiaomi MiTV-MFTR0", DeviceInfoRepository.brandModel("Xiaomi", "Xiaomi", "MiTV-MFTR0"))
        assertEquals("Xiaomi TV", DeviceInfoRepository.brandModel("Xiaomi", "Xiaomi", "Xiaomi TV"))
        assertEquals("TCL 75Q9K", DeviceInfoRepository.brandModel("TCL", "TCL", "75Q9K"))
        assertEquals("TV Box X4", DeviceInfoRepository.brandModel("unknown", "TV Box", "X4"))
        assertNull(DeviceInfoRepository.brandModel("unknown", "unsupported", ""))
    }

    @Test fun wifiBandNamesCommonChannels() {
        assertEquals("2.4", DeviceInfoRepository.wifiBand(2437))
        assertEquals("5", DeviceInfoRepository.wifiBand(5180))
        assertEquals("6", DeviceInfoRepository.wifiBand(6135))
        assertNull(DeviceInfoRepository.wifiBand(0))
        assertNull(DeviceInfoRepository.wifiBand(null))
    }

    @Test fun codecProfileLabelsAreReadable() {
        assertEquals("High L4.1", CodecCapabilities.profileLevelLabel("video/avc", 100, 4096))
        assertEquals("Main 10 L5.1", CodecCapabilities.profileLevelLabel("video/hevc", 2, 2048))
        assertEquals("Profile 0", CodecCapabilities.profileLevelLabel("video/vp9", 1, 0))
        assertEquals("Main 10-bit", CodecCapabilities.profileLevelLabel("video/av01", 2, 0))
    }

    @Test fun lanAddressRulesExcludeUnusableRanges() {
        assertTrue(LanNetwork.isUsableIpv4(java.net.InetAddress.getByName("192.168.1.100")))
        assertFalse(LanNetwork.isUsableIpv4(java.net.InetAddress.getByName("127.0.0.1")))
        assertFalse(LanNetwork.isUsableIpv4(java.net.InetAddress.getByName("169.254.1.2")))
        assertFalse(LanNetwork.isUsableIpv4(java.net.InetAddress.getByName("0.0.0.0")))
        assertFalse(LanNetwork.isUsableIpv4(java.net.InetAddress.getByName("198.18.0.1")))
        assertFalse(LanNetwork.isUsableIpv4(java.net.InetAddress.getByName("198.19.255.1")))
        assertFalse(LanNetwork.isUsableIpv4(java.net.InetAddress.getByName("fe80::1")))
    }
}
