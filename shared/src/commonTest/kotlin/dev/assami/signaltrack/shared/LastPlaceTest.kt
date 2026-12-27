package dev.assami.signaltrack.shared

import dev.assami.signaltrack.core.model.ProximityLevel
import dev.assami.signaltrack.shared.engine.LastPlaceService
import dev.assami.signaltrack.shared.model.TrackedDeviceRecord
import dev.assami.signaltrack.shared.platform.GeoPoint
import dev.assami.signaltrack.shared.platform.LocationProvider
import dev.assami.signaltrack.shared.platform.SecureStore
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LastPlaceTest {
    private val values = HashMap<String, String>()
    private val secure =
        object : SecureStore {
            override fun get(key: String) = values[key]

            override fun put(
                key: String,
                value: String,
            ) {
                values[key] = value
            }

            override fun remove(key: String) {
                values.remove(key)
            }
        }
    private val location =
        object : LocationProvider {
            override suspend fun current() = GeoPoint(48.5, 2.25)

            override fun mapUrl(point: GeoPoint) = "geo:${point.latitude},${point.longitude}"
        }

    @Test
    fun recordsOnlyWhenEnabledAndForgetsWhenDisabled() =
        runTest {
            val places = LastPlaceService(secure, location, kotlinx.coroutines.CoroutineScope(UnconfinedTestDispatcher(testScheduler)))
            val device = TrackedDeviceRecord("d1", "p1", "Clés", null, null, null, 0, null, modifiedMs = 0)
            places.onSeen(device, -50.0, ProximityLevel.CLOSE, 100_000)
            assertNull(places.last(device.id))

            assertEquals(true, places.available)
            places.setEnabled(device.id, true)
            assertEquals(true, places.anyEnabled)
            places.onSeen(device, -50.0, ProximityLevel.CLOSE, 200_000)
            assertEquals(GeoPoint(48.5, 2.25), places.last(device.id)?.point)
            assertEquals("geo:48.5,2.25", places.mapUrl(places.last(device.id)!!))

            places.setEnabled(device.id, false)
            assertNull(places.last(device.id))
            assertEquals(false, places.anyEnabled)
        }
}
