package de.lulurobb.nckalender.platform.place

import android.location.LocationManager
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The choice of the location provider for "Mein Standort" (TE-03). The rest of the class needs a device. */
class DeviceLocationTest {

    private val fused = LocationManager.FUSED_PROVIDER
    private val gps = LocationManager.GPS_PROVIDER
    private val network = LocationManager.NETWORK_PROVIDER

    @Test
    fun `the fused provider comes first, with or without the precise permission`() {
        assertEquals(fused, DeviceLocation.chooseProvider(precise = true, available = setOf(gps, network, fused)))
        assertEquals(fused, DeviceLocation.chooseProvider(precise = false, available = setOf(gps, network, fused)))
        assertEquals(fused, DeviceLocation.chooseProvider(precise = false, available = setOf(fused)))
    }

    @Test
    fun `without the fused provider GPS is used only with the precise permission`() {
        assertEquals(gps, DeviceLocation.chooseProvider(precise = true, available = setOf(gps, network)))
        assertEquals(gps, DeviceLocation.chooseProvider(precise = true, available = setOf(gps)))
        assertEquals(network, DeviceLocation.chooseProvider(precise = false, available = setOf(gps, network)))
    }

    @Test
    fun `the network provider is the last choice`() {
        assertEquals(network, DeviceLocation.chooseProvider(precise = true, available = setOf(network)))
        assertEquals(network, DeviceLocation.chooseProvider(precise = false, available = setOf(network)))
    }

    @Test
    fun `no usable provider gives null`() {
        assertNull(DeviceLocation.chooseProvider(precise = true, available = emptySet()))
        assertNull(DeviceLocation.chooseProvider(precise = false, available = setOf(gps)))
        assertNull(DeviceLocation.chooseProvider(precise = true, available = setOf(LocationManager.PASSIVE_PROVIDER)))
    }
}
