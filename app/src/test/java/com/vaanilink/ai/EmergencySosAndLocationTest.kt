package com.vaanilink.ai

import android.Manifest
import android.app.Application
import android.content.Context
import android.location.Location
import android.location.LocationManager
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.vaanilink.ai.data.local.VaaniLinkDatabase
import com.vaanilink.ai.emergency.EmergencyCategory
import com.vaanilink.ai.emergency.EmergencyDeliveryStage
import com.vaanilink.ai.emergency.EmergencyPriority
import com.vaanilink.ai.emergency.EmergencySosManager
import com.vaanilink.ai.emergency.LocationCaptureManager
import com.vaanilink.ai.emergency.OfflineLocationFix
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class EmergencySosAndLocationTest {

    private lateinit var app: Application
    private lateinit var db: VaaniLinkDatabase
    private lateinit var scope: CoroutineScope

    @Before
    fun setup() {
        app = ApplicationProvider.getApplicationContext()
        db = VaaniLinkDatabase.inMemory(app)
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }

    private suspend fun flushRoomAndLooper() {
        delay(60)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    @After
    fun tearDown() {
        scope.cancel()
        db.close()
    }

    @Test
    fun oneTapSosWorksWithoutTypingAssignsP0TriggersDiscoveryAndCapturesOfflineGps() = runBlocking {
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        val locationManager = app.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val shadowLoc = Shadows.shadowOf(locationManager)
        shadowLoc.setProviderEnabled(LocationManager.GPS_PROVIDER, true)
        @Suppress("DEPRECATION")
        shadowLoc.setLastKnownLocation(
            LocationManager.GPS_PROVIDER,
            Location(LocationManager.GPS_PROVIDER).apply {
                latitude = 12.9716
                longitude = 77.5946
                accuracy = 8.5f
                time = 1_734_500_000_000L
            }
        )

        val discoveryCalls = AtomicInteger(0)
        val locCapture = LocationCaptureManager(app, timeProviderMs = { 1_734_500_010_000L })
        val sosManager = EmergencySosManager(
            scope = scope,
            locationCaptureManager = locCapture,
            incidentDao = db.emergencyIncidentDao(),
            auditDao = db.emergencyAuditDao(),
            onStartDiscoveryRequested = { discoveryCalls.incrementAndGet() }
        )

        assertEquals(7, EmergencyCategory.entries.size)

        // Trigger SOS with blank custom description (no typing required)
        val incident = sosManager.triggerSos(
            category = EmergencyCategory.LOST_PERSON,
            customDescription = "",
            hasActiveRelayOrPeer = false
        )

        assertEquals(EmergencyPriority.P0, incident.priority)
        assertEquals(EmergencyCategory.LOST_PERSON.defaultSosMessage, incident.description)
        assertEquals(EmergencyDeliveryStage.SEARCHING_NEARBY, incident.stage)
        assertTrue(incident.isActive)
        assertEquals(1, discoveryCalls.get())
        assertEquals(12.9716, incident.location.latitude!!, 0.0001)
        assertEquals(77.5946, incident.location.longitude!!, 0.0001)
        assertTrue(incident.location.isAccuracyKnown)
        assertEquals(8.5f, incident.location.accuracyMeters!!, 0.01f)

        flushRoomAndLooper()
        val persisted = db.emergencyIncidentDao().getAllOnce()
        assertEquals(1, persisted.size)
        assertEquals("P0", persisted.first().priority)
        assertTrue(db.emergencyAuditDao().getAllOnce().any { it.eventType == "SOS_TRIGGERED" })

        sosManager.release()
    }

    @Test
    fun missingOrUnverifiedGpsNeverClaimsAccurateAndSupportsManualLandmarkFallback() = runBlocking {
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        val locationManager = app.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val shadowLoc = Shadows.shadowOf(locationManager)
        shadowLoc.setProviderEnabled(LocationManager.GPS_PROVIDER, true)
        @Suppress("DEPRECATION")
        shadowLoc.setLastKnownLocation(
            LocationManager.GPS_PROVIDER,
            Location(LocationManager.GPS_PROVIDER).apply {
                latitude = 13.1000
                longitude = 77.2000
                // Accuracy omitted intentionally -> accuracy == 0 / !hasAccuracy()
                time = 1_734_500_000_000L
            }
        )

        val locCapture = LocationCaptureManager(app, timeProviderMs = { 1_734_500_010_000L })
        val fix: OfflineLocationFix = locCapture.captureSnapshot()
        assertTrue(fix.hasCoordinates)
        assertNull(fix.accuracyMeters)
        assertFalse(fix.isAccuracyKnown)
        assertEquals("Accuracy unknown", fix.accuracyDisplay())

        val sosManager = EmergencySosManager(
            scope = scope,
            locationCaptureManager = locCapture,
            incidentDao = db.emergencyIncidentDao(),
            auditDao = db.emergencyAuditDao()
        )
        val incident = sosManager.triggerSos(
            category = EmergencyCategory.TRAPPED_PERSON,
            manualLandmark = "North ridge watchtower, 300m below waterfall"
        )
        assertEquals("North ridge watchtower, 300m below waterfall", incident.location.manualLandmark)

        // Cancel false SOS and confirm audit event is retained in Room
        val cancelled = sosManager.cancelFalseSos("Accidental button press")
        assertNotNull(cancelled)
        assertFalse(cancelled!!.isActive)
        assertEquals(EmergencyDeliveryStage.CANCELLED, cancelled.stage)

        flushRoomAndLooper()
        val activeAfterCancel = db.emergencyIncidentDao().observeActive().first()
        assertNull(activeAfterCancel)

        val audits = db.emergencyAuditDao().getAllOnce()
        assertTrue(audits.any { it.eventType == "SOS_TRIGGERED" })
        assertTrue(audits.any { it.eventType == "SOS_CANCELLED_FALSE_ALARM" && it.detail.contains("Accidental") })

        sosManager.release()
    }
}
