package dev.assami.signaltrack.shared

import dev.assami.signaltrack.core.rooms.CalibrationSample
import dev.assami.signaltrack.core.rooms.SentinelReading
import dev.assami.signaltrack.core.scan.DeviceFilter
import dev.assami.signaltrack.core.scan.SortOrder
import dev.assami.signaltrack.core.sentinel.DeviceRole
import dev.assami.signaltrack.core.wifi.HeatPoint
import dev.assami.signaltrack.shared.auth.Account
import dev.assami.signaltrack.shared.auth.AuthService
import dev.assami.signaltrack.shared.auth.AuthState
import dev.assami.signaltrack.shared.auth.SocialProvider
import dev.assami.signaltrack.shared.platform.FileSharer
import dev.assami.signaltrack.shared.platform.PdfRenderer
import dev.assami.signaltrack.shared.platform.SecureStore
import dev.assami.signaltrack.shared.platform.WidgetBridge
import dev.assami.signaltrack.shared.platform.WidgetSnapshot
import dev.assami.signaltrack.shared.remote.VersionPolicy
import dev.assami.signaltrack.shared.store.InMemoryLocalStore
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private class FakeAuth : AuthService {
    override val state = MutableStateFlow<AuthState>(AuthState.Guest)
    var signedOut = false

    override suspend fun signInWithEmail(
        email: String,
        password: String,
    ) {
        state.value = AuthState.SignedIn(Account("user-1", email, listOf("email")))
    }

    override suspend fun signUpWithEmail(
        email: String,
        password: String,
    ) {}

    override suspend fun sendPasswordReset(email: String) {}

    override suspend fun resetPassword(
        email: String,
        code: String,
        newPassword: String,
    ) {}

    override suspend fun signInWith(provider: SocialProvider) {}

    override suspend fun signInWithIdToken(
        provider: SocialProvider,
        idToken: String,
        rawNonce: String?,
        authorizationCode: String?,
    ) {}

    override suspend fun storeGoogleToken(token: String) {}

    override suspend fun sendMagicLink(email: String) {}

    override suspend fun linkProvider(provider: SocialProvider) {}

    override suspend fun unlinkProvider(provider: String) {}

    override suspend fun signOut() {
        signedOut = true
        state.value = AuthState.Guest
    }

    override suspend fun deleteAccount() {
        state.value = AuthState.Guest
    }

    override fun accessToken(): String? = null
}

private class FakeScheduler : BackgroundScheduler {
    val calls = mutableListOf<String>()

    override fun schedulePeriodicSync() {
        calls += "sync"
    }

    override fun scheduleLineMonitor(intervalMinutes: Int) {
        calls += "line:$intervalMinutes"
    }

    override fun cancelLineMonitor() {
        calls += "line:off"
    }

    override fun startBackgroundTracking() {
        calls += "tracking:on"
    }

    override fun stopBackgroundTracking() {
        calls += "tracking:off"
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class AppGraphTest {
    private val clock = FakeClock()
    private val auth = FakeAuth()
    private val api = FakeApi().apply { policy = VersionPolicy("1.0.0", "1.2.0") }
    private val server = FakeServer(clock)
    private val scheduler = FakeScheduler()
    private val widgets = mutableListOf<WidgetSnapshot>()
    private val shared = mutableListOf<String>()

    private fun graph() =
        AppGraph(
            PlatformServices(
                clock,
                NoScanner(),
                FakeWifi(),
                FakeProber(),
                RecordingNotifier(),
                FakeInfo(battery = 10, charging = false),
                object : SecureStore {
                    private val values = mutableMapOf<String, String>()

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
                },
                SeqIds(),
                object : FileSharer {
                    override suspend fun share(
                        fileName: String,
                        mimeType: String,
                        bytes: ByteArray,
                    ) {
                        shared += fileName
                    }
                },
                object : PdfRenderer {
                    override suspend fun render(
                        title: String,
                        lines: List<String>,
                        chart: List<Double>,
                        unit: String,
                    ) = ByteArray(1)
                },
                object : WidgetBridge {
                    override fun publish(snapshot: WidgetSnapshot) {
                        widgets += snapshot
                    }
                },
                scheduler,
                InMemoryLocalStore(),
                auth,
                api,
                server.remote(),
                "example.test",
            ),
        )

    @Test fun noServerRequestBeforeConsent() =
        runTest {
            val g = graph()
            g.checkVersion()
            assertNull(g.status.value.updateAvailable)
            g.setSyncConsent(true)
            assertEquals("1.2.0", g.status.value.updateAvailable)
        }

    @Test fun lifecycleFromStartToAccountDeletion() =
        runTest {
            val g = graph()
            g.start(backgroundScope)
            g.start(backgroundScope)
            runCurrent()
            assertTrue(g.status.value.ready)

            g.completeOnboarding()
            g.setDemo(true)
            advanceTimeBy(5_000)
            g.setScanFilter(DeviceFilter(nameQuery = "clé", onlyInRange = true), SortOrder.SIGNAL)
            g.startScan()
            g.stopScan()
            g.setDemo(false)

            auth.signInWithEmail("a@example.test", "x")
            g.setSyncConsent(true)
            g.setSentinelConsent(true)
            g.setRole(DeviceRole.SENTINEL, "Salon")
            runCurrent()
            assertTrue(g.canSentinel())
            assertTrue("sync" in scheduler.calls && "tracking:on" in scheduler.calls)

            val device = g.repo.track("AA:BB", "tag", "Clés", "hash")
            g.repo.setLossRule(device.id, 60)
            g.setLineMonitoring(true, 5)
            g.setLineMonitoring(false, 5)
            repeat(61) {
                clock.advance(60_000)
                advanceTimeBy(60_000)
                runCurrent()
            }
            g.syncNow()
            assertTrue(server.tables.isNotEmpty())
            assertNull(g.readBattery(device.id).takeIf { it != 77 })
            g.sightings(device.id)

            val sample = CalibrationSample("Salon", listOf(SentinelReading("s1", "Salon", -50.0, 1)))
            g.addCalibrationSample(sample)
            assertEquals(listOf(sample), g.calibrationSamples())
            g.saveHeatPoints(listOf(HeatPoint(0.5f, 0.5f, -60, "Bureau")))
            assertEquals(1, g.heatPoints().size)
            g.shareImage("carte.svg", "<svg/>")
            assertEquals("carte.svg", shared.last())

            g.signOut(wipe = false)
            assertTrue(auth.signedOut)
            assertTrue(api.deletedTokens.isNotEmpty())
            auth.signInWithEmail("a@example.test", "x")
            g.eraseAllData()
            assertTrue(api.erased)
            g.deleteAccount()
            g.signOut(wipe = true)
            assertTrue(g.status.value.onboardingDone)
            assertNotNull(g.thisDevice())
            assertTrue(widgets.isNotEmpty())
        }

    @Test
    fun leavingDemoRemovesDemoDevices() =
        runTest {
            val g = graph()
            g.setDemo(true)
            g.repo.track("DEMO:00:00:00:00:01", "Clés", null, null)
            g.repo.track("AA:BB:CC:DD:EE:FF", "Montre", null, null)

            g.setDemo(false)

            assertEquals(listOf("AA:BB:CC:DD:EE:FF"), g.store.trackedDevices().map { it.platformId })
        }
}
