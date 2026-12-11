package com.example

import android.app.Activity
import android.content.Context
import android.telephony.SmsManager
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.ElderGuardDatabase
import com.example.data.local.EmergencyContactEntity
import com.example.data.local.EmergencyIncidentEntity
import com.example.domain.FallDirection
import com.example.domain.IncidentStatus
import com.example.domain.MonitoringHealthState
import com.example.domain.MonitoringStatusSnapshot
import com.example.domain.SmsDeliveryState
import com.example.domain.TriggerSource
import com.example.hardware.SmsAlertDispatcher
import com.example.receiver.SmsStatusReceiver
import com.example.service.NotificationHelper
import com.example.service.ServiceStateHolder
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ElderGuardRobolectricTest {

    private lateinit var context: Context
    private lateinit var db: ElderGuardDatabase

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, ElderGuardDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
        ServiceStateHolder.updateCountdownState(null)
        ServiceStateHolder.updateMonitoringStatus(MonitoringStatusSnapshot())
    }

    @Test
    fun `app name resource is ElderGuard and notification channels are created`() {
        assertEquals("ElderGuard", context.getString(R.string.app_name))
        val helper = NotificationHelper(context)
        helper.ensureChannels()
        val notif = helper.buildMonitoringNotification(fallDetectionEnabled = true)
        assertNotNull(notif)
    }

    @Test
    fun `atomic Room lock prevents duplicate SMS alerts for same incident`() = runTest {
        val dao = db.elderGuardDao()
        val incident = EmergencyIncidentEntity(
            id = "inc_dedup_1",
            triggerSource = TriggerSource.AUTO_FALL.name,
            fallDirection = FallDirection.BACKWARD.name,
            status = IncidentStatus.COUNTDOWN_ACTIVE.name,
            countdownDurationSec = 120,
            countdownStartEpochMs = 1_700_000_000_000L,
            countdownStartElapsedMs = 50_000L
        )
        dao.upsertIncident(incident)

        // First claim (e.g., SEND SOS NOW or countdown expiry) wins the atomic lock
        val firstClaim = dao.tryClaimSmsDispatchLock("inc_dedup_1", 1_700_000_120_000L)
        assertEquals(1, firstClaim)

        // Second claim (e.g., recovery alarm or retry) MUST receive 0 -> zero duplicate SMS
        val secondClaim = dao.tryClaimSmsDispatchLock("inc_dedup_1", 1_700_000_121_000L)
        assertEquals(0, secondClaim)

        val persisted = dao.getIncidentById("inc_dedup_1")
        assertNotNull(persisted)
        assertTrue(persisted!!.smsDispatched)
        assertTrue(persisted.sosActivated)
    }

    @Test
    fun `cancelling countdown via I AM OK records response and blocks later SMS dispatch`() = runTest {
        val dao = db.elderGuardDao()
        val incident = EmergencyIncidentEntity(
            id = "inc_cancel_1",
            triggerSource = TriggerSource.AUTO_FALL.name,
            fallDirection = FallDirection.FORWARD.name,
            status = IncidentStatus.COUNTDOWN_ACTIVE.name
        )
        dao.upsertIncident(incident)

        val cancelled = dao.cancelCountdownIncident("inc_cancel_1", 1_700_000_015_000L)
        assertEquals(1, cancelled)

        // Attempting to dispatch SMS after cancellation must be rejected
        val dispatchAttempt = dao.tryClaimSmsDispatchLock("inc_cancel_1", 1_700_000_120_000L)
        assertEquals(0, dispatchAttempt)

        val persisted = dao.getIncidentById("inc_cancel_1")
        assertEquals(IncidentStatus.CANCELLED_BY_USER.name, persisted?.status)
        assertTrue(persisted?.userResponded == true)
        assertNull(dao.getActiveCountdownIncident())
    }

    @Test
    fun `persisted active incident survives restart query and primary contact rule stays exclusive`() = runTest {
        val dao = db.elderGuardDao()
        val c1 = EmergencyContactEntity(id = "c1", name = "Ananya", phoneNumber = "+919876543210", relationship = "Daughter", primaryContact = true)
        val c2 = EmergencyContactEntity(id = "c2", name = "Vikram", phoneNumber = "+919876543211", relationship = "Son", primaryContact = true)
        dao.saveContactWithPrimaryRule(c1)
        dao.saveContactWithPrimaryRule(c2)

        val all = dao.getAllContacts()
        assertEquals(1, all.count { it.primaryContact })
        assertEquals("c2", all.first { it.primaryContact }.id)

        val active = EmergencyIncidentEntity(
            id = "inc_recover_1",
            status = IncidentStatus.COUNTDOWN_ACTIVE.name,
            countdownStartEpochMs = 1_700_000_000_000L,
            countdownStartElapsedMs = 10_000L
        )
        dao.upsertIncident(active)
        val recovered = dao.getActiveCountdownIncident()
        assertEquals("inc_recover_1", recovered?.id)
    }

    @Test
    fun `SMS status receiver strictly distinguishes carrier acceptance from confirmed delivery`() {
        val (sentState, _) = SmsStatusReceiver.mapSentResultCode(Activity.RESULT_OK)
        assertEquals(SmsDeliveryState.SENT_ACCEPTED, sentState)

        val (noServiceState, _) = SmsStatusReceiver.mapSentResultCode(SmsManager.RESULT_ERROR_NO_SERVICE)
        assertEquals(SmsDeliveryState.NO_SIM_OR_SERVICE, noServiceState)

        val (deliveredState, _) = SmsStatusReceiver.mapDeliveredResultCode(Activity.RESULT_OK)
        assertEquals(SmsDeliveryState.DELIVERED_CONFIRMED, deliveredState)

        val fallbackIntent = SmsAlertDispatcher.buildSmsAppFallbackIntent(
            listOf("+91 98765 43210", "9876543211", "+1 555 999 0000"),
            "ELDERGUARD EMERGENCY ALERT!"
        )
        assertEquals("smsto:+919876543210;+919876543211", fallbackIntent.dataString)
    }

    @Test
    fun `background service state holder reflects active vs disabled monitoring accurately`() {
        ServiceStateHolder.updateMonitoringStatus(
            MonitoringStatusSnapshot(
                healthState = MonitoringHealthState.ACTIVE_MONITORING,
                serviceRunning = true,
                sensorActive = true,
                sensorName = "Test Accelerometer"
            )
        )
        assertEquals(
            MonitoringHealthState.ACTIVE_MONITORING,
            ServiceStateHolder.monitoringStatus.value.healthState
        )
        assertTrue(ServiceStateHolder.monitoringStatus.value.serviceRunning)
    }

    @Test
    fun `per-recipient OK acknowledgement stops ONLY Contact 1 while Contacts 2 and 3 remain pending`() = runTest {
        val dao = db.elderGuardDao()
        val incId = "inc_multi_ack_1"
        val acks = listOf(
            com.example.data.local.EmergencyRecipientAckEntity(
                incidentId = incId,
                contactId = "c1",
                contactName = "Priya",
                phoneNumber = "+919876543210",
                maxReminders = 3
            ),
            com.example.data.local.EmergencyRecipientAckEntity(
                incidentId = incId,
                contactId = "c2",
                contactName = "Rohan",
                phoneNumber = "+919876543211",
                maxReminders = 3
            ),
            com.example.data.local.EmergencyRecipientAckEntity(
                incidentId = incId,
                contactId = "c3",
                contactName = "Meera",
                phoneNumber = "+919876543212",
                maxReminders = 3
            )
        )
        dao.upsertRecipientAcks(acks)

        // Contact 1 replies "OK"
        val firstAckRows = dao.markRecipientAcknowledged(incId, "c1", 1_700_000_500_000L, "SMS_OK")
        assertEquals(1, firstAckRows)

        // Duplicate "OK" from Contact 1 must be safely ignored (0 rows updated)
        val duplicateAckRows = dao.markRecipientAcknowledged(incId, "c1", 1_700_000_510_000L, "SMS_OK")
        assertEquals(0, duplicateAckRows)

        // Contacts 2 & 3 MUST remain unacknowledged so their reminders continue independently
        val remainingUnacked = dao.getUnacknowledgedActiveRecipients().filter { it.incidentId == incId }
        assertEquals(2, remainingUnacked.size)
        assertEquals(setOf("c2", "c3"), remainingUnacked.map { it.contactId }.toSet())

        // Increment reminder count for Contact 2 only
        dao.incrementRecipientReminderCount(incId, "c2", 1_700_000_600_000L)
        val allAfter = dao.getRecipientAcksForIncident(incId).associateBy { it.contactId }
        assertTrue(allAfter["c1"]!!.acknowledged)
        assertEquals(0, allAfter["c1"]!!.reminderCountSent)
        assertEquals(1, allAfter["c2"]!!.reminderCountSent)
        assertEquals(0, allAfter["c3"]!!.reminderCountSent)

        // Stop remaining reminders manually
        dao.stopAllRemindersForIncident(incId, 1_700_000_700_000L)
        assertEquals(0, dao.getUnacknowledgedActiveRecipients().count { it.incidentId == incId })
    }

    @Test
    fun `multiple medicines at same time support individual OK without acknowledging sibling and separate ALL button`() = runTest {
        val dao = db.elderGuardDao()
        val today = "2026-11-27"
        val medA = com.example.data.local.MedicineEntity(
            id = "med_a",
            name = "Morning Tablet A",
            timesPerDay = 2,
            scheduledTimesCsv = "08:00,20:00",
            startDateKey = today
        )
        val medB = com.example.data.local.MedicineEntity(
            id = "med_b",
            name = "Morning Tablet B",
            timesPerDay = 1,
            scheduledTimesCsv = "08:00",
            startDateKey = today
        )
        dao.upsertMedicine(medA)
        dao.upsertMedicine(medB)

        val logA08 = com.example.data.local.MedicineDoseLogEntity(
            id = "med_a_${today}_0800",
            medicineId = medA.id,
            medicineName = medA.name,
            scheduledDateKey = today,
            scheduledTimeHHmm = "08:00",
            scheduledEpochMs = 1_700_000_000_000L,
            status = com.example.domain.MedicineDoseStatus.REMINDER_ACTIVE.name
        )
        val logB08 = com.example.data.local.MedicineDoseLogEntity(
            id = "med_b_${today}_0800",
            medicineId = medB.id,
            medicineName = medB.name,
            scheduledDateKey = today,
            scheduledTimeHHmm = "08:00",
            scheduledEpochMs = 1_700_000_000_000L,
            status = com.example.domain.MedicineDoseStatus.REMINDER_ACTIVE.name
        )
        val logA20 = com.example.data.local.MedicineDoseLogEntity(
            id = "med_a_${today}_2000",
            medicineId = medA.id,
            medicineName = medA.name,
            scheduledDateKey = today,
            scheduledTimeHHmm = "20:00",
            scheduledEpochMs = 1_700_043_200_000L,
            status = com.example.domain.MedicineDoseStatus.UPCOMING.name
        )
        dao.upsertDoseLog(logA08)
        dao.upsertDoseLog(logB08)
        dao.upsertDoseLog(logA20)

        // Acknowledge ONLY Medicine A individually -> Medicine B MUST remain REMINDER_ACTIVE!
        dao.acknowledgeDose(logA08.id, 1_700_000_060_000L)
        val slotLogsAfterSingle = dao.getDoseLogsBySlot(today, "08:00").associateBy { it.id }
        assertEquals(com.example.domain.MedicineDoseStatus.ACKNOWLEDGED.name, slotLogsAfterSingle[logA08.id]!!.status)
        assertEquals(com.example.domain.MedicineDoseStatus.REMINDER_ACTIVE.name, slotLogsAfterSingle[logB08.id]!!.status)

        // Acknowledge ALL in 08:00 group -> marks Medicine B ACKNOWLEDGED, leaves 20:00 dose UPCOMING
        dao.acknowledgeSlotGroup(today, "08:00", 1_700_000_090_000L)
        val slot08AfterAll = dao.getDoseLogsBySlot(today, "08:00")
        assertTrue(slot08AfterAll.all { it.status == com.example.domain.MedicineDoseStatus.ACKNOWLEDGED.name })
        val slot20AfterAll = dao.getDoseLogsBySlot(today, "20:00")
        assertEquals(com.example.domain.MedicineDoseStatus.UPCOMING.name, slot20AfterAll.first().status)

        // Unacknowledged dismissal marks remaining doses NOT_ACKNOWLEDGED (never auto-taken!)
        dao.updateDoseStatus(logA20.id, com.example.domain.MedicineDoseStatus.REMINDER_ACTIVE.name, 1_700_043_200_000L)
        dao.markSlotRemainingNotAcknowledged(today, "20:00", 1_700_044_000_000L)
        val slot20Final = dao.getDoseLogsBySlot(today, "20:00").first()
        assertEquals(com.example.domain.MedicineDoseStatus.NOT_ACKNOWLEDGED.name, slot20Final.status)
    }

    @Test
    fun `medicine alarm scheduler and medicine reminder notification channel work offline`() {
        val scheduler = com.example.service.MedicineAlarmScheduler(context)
        val med = com.example.data.local.MedicineEntity(
            id = "med_sched_1",
            name = "Prescribed Evening Dose",
            timesPerDay = 1,
            scheduledTimesCsv = "21:30",
            startDateKey = "2020-01-01"
        )
        val summary = scheduler.rescheduleAllActiveMedicines(listOf(med), remindersEnabled = true)
        assertEquals(1, summary.scheduledCount)

        val disabledSummary = scheduler.rescheduleAllActiveMedicines(listOf(med), remindersEnabled = false)
        assertEquals(0, disabledSummary.scheduledCount)

        val helper = NotificationHelper(context)
        helper.ensureChannels()
        val group = com.example.domain.ActiveMedicineReminderGroup(
            slotKey = "2026-11-27|21:30",
            scheduledDateKey = "2026-11-27",
            scheduledTimeHHmm = "21:30",
            doses = listOf(
                com.example.domain.ActiveMedicineDoseUi(
                    doseLogId = "d1",
                    medicineId = med.id,
                    medicineName = med.name,
                    scheduledTimeHHmm = "21:30",
                    instructions = "After dinner",
                    status = com.example.domain.MedicineDoseStatus.REMINDER_ACTIVE
                )
            )
        )
        val notif = helper.buildMedicineReminderNotification(group)
        assertNotNull(notif)
        // Notification must display 12-hour AM/PM time (9:30 PM), NOT raw 21:30, and include Remind Me Again action
        val title = notif.extras.getString(android.app.Notification.EXTRA_TITLE).orEmpty()
        assertTrue("Expected 12-hour AM/PM time in notification title, got: $title", title.contains("9:30 PM"))
        assertEquals(2, notif.actions?.size ?: 0)
        assertEquals("Medicine Taken", notif.actions[0].title.toString())
        assertEquals("Remind Me Again", notif.actions[1].title.toString())
    }

    @Test
    fun `adding editing deleting multiple medicines and scheduling independent AM PM alarms plus snooze`() = runTest {
        val dao = db.elderGuardDao()
        val scheduler = com.example.service.MedicineAlarmScheduler(context)
        val today = "2026-11-27"

        // 1. Add 3 independent medicines with different AM/PM reminder times & notes
        val med1 = com.example.data.local.MedicineEntity(
            id = "med_1",
            name = "Amlodipine",
            timesPerDay = 1,
            scheduledTimesCsv = com.example.domain.MedicineScheduleHelper.to24HourHHmm(7, 0, isPm = false),
            startDateKey = today,
            instructions = "Before breakfast"
        )
        val med2 = com.example.data.local.MedicineEntity(
            id = "med_2",
            name = "Metformin",
            timesPerDay = 1,
            scheduledTimesCsv = com.example.domain.MedicineScheduleHelper.to24HourHHmm(1, 30, isPm = true),
            startDateKey = today,
            instructions = "After lunch"
        )
        val med3 = com.example.data.local.MedicineEntity(
            id = "med_3",
            name = "Atorvastatin",
            timesPerDay = 1,
            scheduledTimesCsv = com.example.domain.MedicineScheduleHelper.to24HourHHmm(8, 45, isPm = true),
            startDateKey = today,
            instructions = "Before sleep"
        )
        dao.upsertMedicine(med1)
        dao.upsertMedicine(med2)
        dao.upsertMedicine(med3)

        val allAdded = dao.getAllMedicines()
        assertEquals(3, allAdded.size)
        val sched3 = scheduler.rescheduleAllActiveMedicines(allAdded, remindersEnabled = true)
        assertEquals(3, sched3.scheduledCount)

        // 2. Edit medicine 2 time & notes (1:30 PM -> 12:00 PM)
        val editedMed2 = med2.copy(
            scheduledTimesCsv = com.example.domain.MedicineScheduleHelper.to24HourHHmm(12, 0, isPm = true),
            instructions = "With lunch"
        )
        dao.upsertMedicine(editedMed2)
        val reloadedMed2 = dao.getMedicineById("med_2")
        assertEquals("12:00", reloadedMed2?.scheduledTimesCsv)
        assertEquals("With lunch", reloadedMed2?.instructions)

        // 3. Schedule a real 5-minute snooze ("Remind Me Again") without overwriting daily schedule
        val nowMs = 1_700_000_000_000L
        val snoozeAtMs = scheduler.scheduleSnoozeAlarm(today, "07:00", snoozeMinutes = 5, nowMs = nowMs)
        assertEquals(nowMs + 5 * 60_000L, snoozeAtMs)
        scheduler.cancelSnoozeAlarm("07:00")

        // 4. Delete medicine 3 -> remaining 2 stay intact and rescheduled
        dao.deleteMedicineById("med_3")
        val remaining = dao.getAllMedicines()
        assertEquals(2, remaining.size)
        val sched2 = scheduler.rescheduleAllActiveMedicines(remaining, remindersEnabled = true)
        assertEquals(2, sched2.scheduledCount)
    }

    @Test
    fun `emergency buttons show I M FINE and EMERGENCY and 2-minute countdown expiry dispatches without self-cancelling`() = runTest {
        // Verify exact requested button strings
        assertEquals("I'M FINE", context.getString(R.string.emergency_button_ok))
        assertEquals("EMERGENCY", context.getString(R.string.emergency_button_sos_now))

        // Verify live-location SMS incident uses userResponded=false so atomic dispatch lock succeeds
        val dao = db.elderGuardDao()
        val liveLocIncident = EmergencyIncidentEntity(
            id = "loc_test_1",
            triggerSource = TriggerSource.LIVE_LOCATION_SHARE.name,
            fallDirection = FallDirection.UNKNOWN.name,
            status = IncidentStatus.COUNTDOWN_ACTIVE.name,
            countdownDurationSec = 120,
            userResponded = false,
            sosActivated = true,
            smsDispatched = false
        )
        dao.upsertIncident(liveLocIncident)
        assertEquals(1, dao.tryClaimSmsDispatchLock("loc_test_1", 1_700_000_005_000L))

        // Verify 2-minute (120s) countdown expiry via FallMonitoringService recovers and dispatches SMS (never self-cancels!)
        val app = ApplicationProvider.getApplicationContext<ElderGuardApp>()
        val realDao = app.container.dao
        val contact = EmergencyContactEntity(
            id = "c_auto_1",
            name = "Asha",
            phoneNumber = "+919876543210",
            relationship = "Daughter",
            primaryContact = true,
            selectedForAlerts = true
        )
        realDao.saveContactWithPrimaryRule(contact)

        val nowWall = System.currentTimeMillis()
        val nowElapsed = android.os.SystemClock.elapsedRealtime()
        val expiredIncidentId = "inc_auto_2min_test"
        val expiredIncident = EmergencyIncidentEntity(
            id = expiredIncidentId,
            triggerSource = TriggerSource.AUTO_FALL.name,
            fallDirection = FallDirection.FORWARD.name,
            status = IncidentStatus.COUNTDOWN_ACTIVE.name,
            countdownDurationSec = 120,
            countdownStartEpochMs = nowWall - 125_000L,
            countdownStartElapsedMs = (nowElapsed - 125_000L).coerceAtLeast(0L),
            userResponded = false,
            sosActivated = false,
            smsDispatched = false,
            isTestDryRun = false
        )
        realDao.upsertIncident(expiredIncident)

        val serviceController = org.robolectric.Robolectric.buildService(
            com.example.service.FallMonitoringService::class.java,
            android.content.Intent(context, com.example.service.FallMonitoringService::class.java).apply {
                action = com.example.service.FallMonitoringService.ACTION_RECOVER_STATE
            }
        ).create().startCommand(0, 1)

        // Wait briefly for coroutine dispatch to claim lock & process expired 2-minute countdown
        var updated: EmergencyIncidentEntity? = null
        val deadline = System.currentTimeMillis() + 5_000L
        while (System.currentTimeMillis() < deadline) {
            updated = realDao.getIncidentById(expiredIncidentId)
            if (updated != null && updated.smsDispatched && updated.status != IncidentStatus.COUNTDOWN_ACTIVE.name) {
                break
            }
            Thread.sleep(50L)
        }

        assertNotNull(updated)
        assertTrue("2-minute countdown expiry must activate SOS", updated!!.sosActivated)
        assertTrue("2-minute countdown expiry must claim SMS dispatch lock", updated.smsDispatched)
        assertTrue(
            "Expired incident must leave COUNTDOWN_ACTIVE state, was ${updated.status}",
            updated.status != IncidentStatus.COUNTDOWN_ACTIVE.name
        )

        // Cleanup real container DB rows & service
        serviceController.destroy()
        realDao.deleteContactById(contact.id)
    }

    @Test
    fun `live countdown loop hitting zero triggers SMS dispatch instead of cancelling itself`() = runTest {
        val app = ApplicationProvider.getApplicationContext<ElderGuardApp>()
        val realDao = app.container.dao
        // Clear any leftover active countdown incident from previous tests
        realDao.getActiveCountdownIncident()?.let {
            realDao.cancelCountdownIncident(it.id, System.currentTimeMillis())
        }
        val contact = EmergencyContactEntity(
            id = "c_live_zero_1",
            name = "Kiran",
            phoneNumber = "+919876543211",
            relationship = "Son",
            primaryContact = true,
            selectedForAlerts = true
        )
        realDao.saveContactWithPrimaryRule(contact)

        val beforeIds = realDao.observeIncidents().first().map { it.id }.toSet()

        val serviceController = org.robolectric.Robolectric.buildService(
            com.example.service.FallMonitoringService::class.java,
            android.content.Intent(context, com.example.service.FallMonitoringService::class.java).apply {
                action = com.example.service.FallMonitoringService.ACTION_SIMULATE_FALL
                putExtra(com.example.service.FallMonitoringService.EXTRA_FALL_DIRECTION, FallDirection.BACKWARD.name)
                putExtra(com.example.service.FallMonitoringService.EXTRA_TEST_DRY_RUN, false)
                putExtra(com.example.service.FallMonitoringService.EXTRA_COUNTDOWN_SECONDS, 120)
            }
        ).create().startCommand(0, 1)

        // Wait until live 2-minute countdown incident is created and countdownJob is actively ticking
        var createdId: String? = null
        val startDeadline = System.currentTimeMillis() + 5_000L
        while (System.currentTimeMillis() < startDeadline) {
            val created = realDao.observeIncidents().first().firstOrNull { it.id !in beforeIds }
            if (created != null && created.status == IncidentStatus.COUNTDOWN_ACTIVE.name) {
                createdId = created.id
                break
            }
            Thread.sleep(50L)
        }
        assertNotNull("Live 2-minute countdown incident should be created", createdId)

        // Advance Robolectric monotonic clock past the 2-minute (120s) deadline while countdownJob is ticking
        org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofSeconds(121))

        // Wait for countdownJob to detect remaining <= 0 and dispatch WITHOUT cancelling itself
        var dispatchedIncident: EmergencyIncidentEntity? = null
        val dispatchDeadline = System.currentTimeMillis() + 6_000L
        while (System.currentTimeMillis() < dispatchDeadline) {
            val latest = realDao.getIncidentById(createdId!!)
            if (latest != null && latest.smsDispatched && latest.status != IncidentStatus.COUNTDOWN_ACTIVE.name) {
                dispatchedIncident = latest
                break
            }
            Thread.sleep(100L)
        }

        assertNotNull(
            "Live 2-minute countdown hitting zero MUST dispatch emergency incident instead of self-cancelling",
            dispatchedIncident
        )
        assertTrue(dispatchedIncident!!.sosActivated)
        assertTrue(dispatchedIncident.smsDispatched)

        serviceController.destroy()
        realDao.deleteContactById(contact.id)
    }
}

