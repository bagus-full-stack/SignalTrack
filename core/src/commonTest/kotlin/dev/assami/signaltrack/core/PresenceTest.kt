package dev.assami.signaltrack.core

import dev.assami.signaltrack.core.alerts.AlertPolicy
import dev.assami.signaltrack.core.alerts.AlertRule
import dev.assami.signaltrack.core.alerts.NotificationKind
import dev.assami.signaltrack.core.alerts.QuietHours
import dev.assami.signaltrack.core.alerts.presenceConfigFor
import dev.assami.signaltrack.core.presence.PresenceConfig
import dev.assami.signaltrack.core.presence.PresenceEvent
import dev.assami.signaltrack.core.presence.PresenceState
import dev.assami.signaltrack.core.presence.PresenceStateMachine
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PresenceTest {
    private fun machine(
        threshold: Int? = -75,
        loss: Long = 30_000,
    ) = PresenceStateMachine(PresenceConfig(thresholdDbm = threshold, lossDelayMs = loss))

    @Test
    fun thresholdAlertFiresOnceAfterWeakDelay() {
        val m = machine()
        assertTrue(m.onSample(-60.0, 0).isEmpty())
        assertTrue(m.onSample(-80.0, 1_000).isEmpty())
        assertTrue(m.onSample(-80.0, 4_000).isEmpty())
        val events = m.onSample(-80.0, 6_000)
        assertEquals(1, events.size)
        assertTrue(events.single() is PresenceEvent.ThresholdCrossed)
        assertEquals(PresenceState.WEAK, m.state)
        // Toujours sous le seuil : pas de seconde alerte pendant l'épisode.
        assertTrue(m.onSample(-82.0, 20_000).isEmpty())
    }

    @Test
    fun hysteresisIsRequiredToLeaveWeakState() {
        val m = machine()
        m.onSample(-80.0, 0)
        m.onSample(-80.0, 6_000)
        assertEquals(PresenceState.WEAK, m.state)
        m.onSample(-74.0, 7_000) // au-dessus du seuil mais dans l'hystérésis
        m.onSample(-74.0, 20_000)
        assertEquals(PresenceState.WEAK, m.state)
        m.onSample(-70.0, 21_000)
        m.onSample(-70.0, 26_000)
        assertEquals(PresenceState.PRESENT, m.state)
    }

    @Test
    fun lossThenRecovery() {
        val m = machine(loss = 30_000)
        m.onSample(-60.0, 0)
        assertTrue(m.onTick(9_000).isEmpty())
        assertTrue(m.onTick(10_000).isEmpty())
        assertEquals(PresenceState.ABSENT, m.state)
        val lost = m.onTick(30_000)
        assertEquals(1, lost.size)
        assertEquals(0L, (lost.single() as PresenceEvent.Lost).lastSeenMs)
        assertTrue(m.onTick(60_000).isEmpty(), "une seule alerte de perte")
        val back = m.onSample(-62.0, 90_000)
        assertEquals(60_000L, (back.single() as PresenceEvent.Recovered).lostForMs)
        assertEquals(PresenceState.PRESENT, m.state)
    }

    @Test
    fun silenceDuringASuspensionIsNotALoss() {
        val m = machine(loss = 30_000)
        m.onSample(-60.0, 0)
        m.resume(100_000)
        assertTrue(m.onTick(101_000).isEmpty())
        assertEquals(PresenceState.PRESENT, m.state)
        // Toujours rien après le délai complet : la perte est alors réelle.
        val lost = m.onTick(130_000)
        assertEquals(0L, (lost.single() as PresenceEvent.Lost).lastSeenMs)
    }

    @Test
    fun snapshotRestoresState() {
        val m = machine()
        m.onSample(-60.0, 0)
        m.onTick(40_000)
        val copy = machine()
        copy.restore(m.snapshot())
        assertEquals(PresenceState.LOST, copy.state)
        assertTrue(copy.onSample(-60.0, 50_000).single() is PresenceEvent.Recovered)
    }

    @Test
    fun configIsValidated() {
        assertFailsWith<IllegalArgumentException> { PresenceConfig(lossDelayMs = 5_000) }
        assertFailsWith<IllegalArgumentException> { PresenceConfig(lossDelayMs = 700_000) }
        assertFailsWith<IllegalArgumentException> { PresenceConfig(thresholdDbm = -10) }
    }

    @Test
    fun rulesBuildTheConfiguration() {
        val rules =
            listOf(
                AlertRule.Threshold("1", "d", -80),
                AlertRule.Threshold("2", "d", -70),
                AlertRule.Loss("3", "d", 45),
                AlertRule.Loss("4", "d", 20, enabled = false),
            )
        val config = presenceConfigFor(rules)
        assertEquals(-70, config.thresholdDbm)
        assertEquals(45_000, config.lossDelayMs)
        assertNull(presenceConfigFor(emptyList()).thresholdDbm)
    }

    @Test
    fun quietHoursWrapAroundMidnight() {
        val q = QuietHours(22 * 60, 7 * 60)
        assertTrue(q.contains(23 * 60))
        assertTrue(q.contains(3 * 60))
        assertTrue(!q.contains(12 * 60))
        val day = QuietHours(12 * 60, 14 * 60)
        assertTrue(day.contains(13 * 60) && !day.contains(15 * 60))
    }

    @Test
    fun policyAppliesQuietHoursAndDiscreetMode() {
        val policy = AlertPolicy(quietHours = QuietHours(0, 60), discreet = true, utcOffsetMinutes = 60)
        // 23:30 UTC = 00:30 à UTC+1 : silencieux.
        val quiet = policy.toNotification("d", "Clés", PresenceEvent.Lost(23 * 3_600_000L + 30 * 60_000L, 0))
        assertNull(quiet)
        val n = assertNotNull(policy.toNotification("d", "Clés", PresenceEvent.Lost(12 * 3_600_000L, 0)))
        assertEquals(NotificationKind.LOST, n.kind)
        assertTrue("Clés" !in n.body, "mode discret : pas de nom d'appareil")
    }
}
