package com.vaanilink.ai

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.vaanilink.ai.data.local.VaaniLinkDatabase
import com.vaanilink.ai.data.local.entity.ExperimentTrialEntity
import com.vaanilink.ai.data.local.entity.MLPredictionEntity
import com.vaanilink.ai.data.repository.TransportRepository
import com.vaanilink.ai.domain.model.TransportType
import com.vaanilink.ai.messaging.FramedStreamSession
import com.vaanilink.ai.transport.bluetooth.BluetoothManager
import com.vaanilink.ai.transport.wifidirect.WifiDirectManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.io.path.createTempDirectory

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class RoomMigrationAndLifecycleQaTest {

    @Test
    fun roomMigrationsFromVersion1To4PreserveDataAndValidateSchema() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tempDir = createTempDirectory("vaanilink_migration_qa").toFile()
        val dbFile = tempDir.resolve("migration_qa.db")

        // Create authentic v1 SQLite tables and seed data before Room opens it.
        val v1Helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbFile.absolutePath)
                .callback(object : SupportSQLiteOpenHelper.Callback(1) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS `messages` (
                                `messageId` TEXT NOT NULL,
                                `senderId` TEXT NOT NULL,
                                `receiverId` TEXT NOT NULL,
                                `senderName` TEXT NOT NULL,
                                `content` TEXT NOT NULL,
                                `timestampMs` INTEGER NOT NULL,
                                `isOutgoing` INTEGER NOT NULL,
                                `transport` TEXT NOT NULL,
                                `messageType` TEXT NOT NULL,
                                `sequenceNumber` INTEGER NOT NULL,
                                `deliveryStatus` TEXT NOT NULL,
                                `retryCount` INTEGER NOT NULL,
                                `ackLatencyMs` INTEGER,
                                PRIMARY KEY(`messageId`)
                            )
                            """.trimIndent()
                        )
                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS `devices` (
                                `deviceKey` TEXT NOT NULL,
                                `address` TEXT NOT NULL,
                                `name` TEXT NOT NULL,
                                `transport` TEXT NOT NULL,
                                `isPairedOrSaved` INTEGER NOT NULL,
                                `isGroupOwner` INTEGER,
                                `lastRssiDbm` INTEGER,
                                `lastStatusLabel` TEXT NOT NULL,
                                `lastSeenMs` INTEGER NOT NULL,
                                PRIMARY KEY(`deviceKey`)
                            )
                            """.trimIndent()
                        )
                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS `network_measurements` (
                                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                                `bluetoothAvailable` INTEGER NOT NULL,
                                `wifiDirectAvailable` INTEGER NOT NULL,
                                `bluetoothDiscoveryTimeMs` INTEGER,
                                `wifiDirectDiscoveryTimeMs` INTEGER,
                                `bluetoothConnectionTimeMs` INTEGER,
                                `wifiDirectConnectionTimeMs` INTEGER,
                                `bluetoothLatencyMs` INTEGER,
                                `wifiDirectLatencyMs` INTEGER,
                                `bluetoothThroughputKbps` REAL,
                                `wifiDirectThroughputKbps` REAL,
                                `bluetoothRssiDbm` INTEGER,
                                `wifiDirectRssiDbm` INTEGER,
                                `messageSizeBytes` INTEGER,
                                `selectedTransport` TEXT NOT NULL,
                                `ackStatus` TEXT NOT NULL,
                                `deliveryOutcome` TEXT NOT NULL,
                                `retryCount` INTEGER NOT NULL,
                                `timestampMs` INTEGER NOT NULL
                            )
                            """.trimIndent()
                        )
                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS `ml_predictions` (
                                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                                `modelName` TEXT NOT NULL,
                                `predictedTransport` TEXT NOT NULL,
                                `confidencePercent` REAL,
                                `timestampMs` INTEGER NOT NULL
                            )
                            """.trimIndent()
                        )
                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS `experiments` (
                                `experimentId` TEXT NOT NULL,
                                `transportMode` TEXT NOT NULL,
                                `payloadBytes` INTEGER NOT NULL,
                                `trialCount` INTEGER NOT NULL,
                                `avgLatencyMs` REAL,
                                `avgThroughputKbps` REAL,
                                `successCount` INTEGER NOT NULL,
                                `failureCount` INTEGER NOT NULL,
                                `startedAtMs` INTEGER NOT NULL,
                                `completedAtMs` INTEGER,
                                PRIMARY KEY(`experimentId`)
                            )
                            """.trimIndent()
                        )
                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS `transmission_history` (
                                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                                `messageId` TEXT NOT NULL,
                                `transport` TEXT NOT NULL,
                                `messageSizeBytes` INTEGER NOT NULL,
                                `sendDurationMs` INTEGER,
                                `ackLatencyMs` INTEGER,
                                `throughputKbps` REAL,
                                `ackStatus` TEXT NOT NULL,
                                `deliveryOutcome` TEXT NOT NULL,
                                `retryCount` INTEGER NOT NULL,
                                `rssiDbm` INTEGER,
                                `timestampMs` INTEGER NOT NULL
                            )
                            """.trimIndent()
                        )
                        db.execSQL(
                            """
                            INSERT INTO messages VALUES (
                                'legacy-m1', 'A', 'B', 'Phone A', 'Legacy payload', 1000, 1,
                                'BLUETOOTH_CLASSIC', 'TEXT', 1, 'DELIVERED', 0, 42
                            )
                            """.trimIndent()
                        )
                        db.execSQL(
                            """
                            INSERT INTO experiments VALUES (
                                'EXP-LEGACY', 'BLUETOOTH_ONLY', 128, 5, 45.0, 22.5, 5, 0, 1000, 2000
                            )
                            """.trimIndent()
                        )
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build()
        )
        v1Helper.writableDatabase.close()
        v1Helper.close()

        val migratedDb = Room.databaseBuilder(
            context,
            VaaniLinkDatabase::class.java,
            dbFile.absolutePath
        )
            .addMigrations(
                VaaniLinkDatabase.MIGRATION_1_2,
                VaaniLinkDatabase.MIGRATION_2_3,
                VaaniLinkDatabase.MIGRATION_3_4,
                VaaniLinkDatabase.MIGRATION_4_5
            )
            .allowMainThreadQueries()
            .build()

        try {
            val messages = migratedDb.messageDao().observeAll().first()
            assertEquals(1, messages.size)
            assertEquals("legacy-m1", messages.first().messageId)
            assertNull(messages.first().recoveryNote)

            val experiments = migratedDb.experimentDao().observeAll().first()
            assertEquals(1, experiments.size)
            assertEquals("EXP-LEGACY", experiments.first().experimentId)
            assertEquals("COMPLETED", experiments.first().status)

            // Verify new tables from MIGRATION_1_2 and MIGRATION_2_3 accept inserts
            migratedDb.experimentTrialDao().insert(
                ExperimentTrialEntity(
                    trialId = "t-migrated-1",
                    experimentId = "EXP-LEGACY",
                    trialIndex = 1,
                    experimentMode = "BLUETOOTH_ONLY",
                    actualTransport = "BLUETOOTH_CLASSIC",
                    bluetoothAvailable = true,
                    wifiDirectAvailable = false,
                    bluetoothDiscoveryTimeMs = 1200L,
                    wifiDirectDiscoveryTimeMs = null,
                    bluetoothConnectionTimeMs = 850L,
                    wifiDirectConnectionTimeMs = null,
                    bluetoothLatencyMs = 40L,
                    wifiDirectLatencyMs = null,
                    bluetoothThroughputKbps = 25.0,
                    wifiDirectThroughputKbps = null,
                    bluetoothRssiDbm = -58,
                    wifiDirectRssiDbm = null,
                    messageSizeBytes = 128,
                    preferredLink = "BLUETOOTH_CLASSIC",
                    sendDurationMs = 10L,
                    ackLatencyMs = 40L,
                    achievedThroughputKbps = 102.4,
                    connectionOverheadMs = 850L,
                    retryCount = 0,
                    delivered = true,
                    timestampMs = 3000L
                )
            )
            migratedDb.mlPredictionDao().insert(
                MLPredictionEntity(
                    modelName = "Random Forest",
                    modelVersion = "v1",
                    selectedModel = "RANDOM_FOREST",
                    predictedTransport = "BLUETOOTH_CLASSIC",
                    confidencePercent = 91.2f,
                    decisionTreeOutput = "BLUETOOTH_CLASSIC",
                    randomForestOutput = "BLUETOOTH_CLASSIC",
                    inferenceTimeMs = 0.5f,
                    isFallback = false,
                    messageSizeBytes = 128,
                    bluetoothLatencyMs = 40L,
                    wifiDirectLatencyMs = null,
                    linkedMessageId = "legacy-m1",
                    actualTransport = null,
                    actualDelivered = null,
                    predictionMatchedActual = null,
                    timestampMs = 3001L
                )
            )

            assertEquals(1, migratedDb.experimentTrialDao().observeAllOrdered().first().size)
            assertEquals(1, migratedDb.mlPredictionDao().observeRecent().first().size)
        } finally {
            migratedDb.close()
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun framedStreamSessionTriggersDisconnectAndClosesHookCleanly() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val pipedIn = PipedInputStream(2048)
        val pipedOut = PipedOutputStream(pipedIn)
        val sink = ByteArrayOutputStream()
        val disconnectLatch = CountDownLatch(1)
        val closeHookCalled = AtomicBoolean(false)
        var disconnectReason: String? = null

        val session = FramedStreamSession(
            scope = scope,
            transport = TransportType.WIFI_DIRECT,
            onPacketReceived = {},
            onDisconnected = { reason ->
                disconnectReason = reason
                disconnectLatch.countDown()
            }
        )

        session.attach(pipedIn, sink) {
            closeHookCalled.set(true)
        }

        // Simulate abrupt peer stream closure (EOF)
        pipedOut.close()
        assertTrue(
            "Expected EOF disconnect callback within 2s",
            disconnectLatch.await(2, TimeUnit.SECONDS)
        )
        assertNotNull(disconnectReason)

        session.detach()
        assertTrue("Expected socket close hook to run on detach", closeHookCalled.get())

        // Idempotent second detach must not throw
        session.detach()
        delay(20)
        scope.cancel()
    }

    @Test
    fun transportManagersAndRepositoryReleaseCleanlyWithoutLeaks() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val btManager = BluetoothManager(context)
        val wifiManager = WifiDirectManager(context)
        val db = VaaniLinkDatabase.inMemory(context)
        val repo = TransportRepository(
            bluetoothManager = btManager,
            wifiDirectManager = wifiManager,
            database = db
        )

        // Repeated release calls must be safe (no receiver not registered crash)
        repo.release()
        btManager.release()
        wifiManager.release()
        db.close()
    }

    @Test
    fun screenRoutesContainNoNullEntriesWhenInitializedFromSplash() {
        val splashRoute = com.vaanilink.ai.ui.navigation.Screen.Splash.route
        assertEquals("splash", splashRoute)
        val primaryRoutes = com.vaanilink.ai.ui.navigation.Screen.primaryTabs.map { it.route }
        val allRoutes = com.vaanilink.ai.ui.navigation.Screen.allScreens.map { it.route }
        assertEquals(5, primaryRoutes.size)
        assertEquals(10, allRoutes.size)
        assertTrue(allRoutes.containsAll(primaryRoutes))
    }
}
