package com.example

import android.app.Application
import com.example.data.cloud.CloudSyncRepository
import com.example.data.local.ElderGuardDao
import com.example.data.local.ElderGuardDatabase
import com.example.data.local.SettingsDataStore
import com.example.hardware.AndroidSmsGateway
import com.example.hardware.BatteryMonitor
import com.example.hardware.DeviceReadinessChecker
import com.example.hardware.EmergencyAlarmController
import com.example.hardware.LocationTracker
import com.example.hardware.SmsAlertDispatcher
import com.example.service.MedicineAlarmScheduler
import com.example.service.NotificationHelper

class ElderGuardApp : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.notificationHelper.ensureChannels()
    }

    class AppContainer(app: Application) {
        val database: ElderGuardDatabase = ElderGuardDatabase.getInstance(app)
        val dao: ElderGuardDao = database.elderGuardDao()
        val settingsDataStore: SettingsDataStore = SettingsDataStore(app)
        val batteryMonitor: BatteryMonitor = BatteryMonitor(app)
        val locationTracker: LocationTracker = LocationTracker(app)
        val smsGateway: AndroidSmsGateway = AndroidSmsGateway(app)
        val smsAlertDispatcher: SmsAlertDispatcher = SmsAlertDispatcher(smsGateway)
        val alarmController: EmergencyAlarmController = EmergencyAlarmController(app)
        val readinessChecker: DeviceReadinessChecker = DeviceReadinessChecker(app)
        val notificationHelper: NotificationHelper = NotificationHelper(app)
        val medicineAlarmScheduler: MedicineAlarmScheduler = MedicineAlarmScheduler(app)
        val cloudSyncRepository: CloudSyncRepository by lazy {
            CloudSyncRepository(app)
        }
    }
}
