package com.example.hardware

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorManager
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import com.example.domain.PermissionStatusSnapshot

class DeviceReadinessChecker(private val context: Context) {

    private val appContext = context.applicationContext

    fun checkStatus(): PermissionStatusSnapshot {
        val notificationsGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                appContext, Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

        val fineLocation = ContextCompat.checkSelfPermission(
            appContext, Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        val coarseLocation = ContextCompat.checkSelfPermission(
            appContext, Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        val backgroundLocation = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ContextCompat.checkSelfPermission(
                appContext, Manifest.permission.ACCESS_BACKGROUND_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            fineLocation || coarseLocation
        }

        val sendSms = ContextCompat.checkSelfPermission(
            appContext, Manifest.permission.SEND_SMS
        ) == PackageManager.PERMISSION_GRANTED

        val receiveSms = ContextCompat.checkSelfPermission(
            appContext, Manifest.permission.RECEIVE_SMS
        ) == PackageManager.PERMISSION_GRANTED

        val exactAlarmGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val am = appContext.getSystemService(Context.ALARM_SERVICE) as? android.app.AlarmManager
            try {
                am?.canScheduleExactAlarms() == true
            } catch (_: Exception) {
                false
            }
        } else {
            true
        }

        val lm = appContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        val gpsEnabled = try {
            lm?.isProviderEnabled(LocationManager.GPS_PROVIDER) == true ||
                lm?.isProviderEnabled(LocationManager.NETWORK_PROVIDER) == true
        } catch (_: Exception) {
            false
        }

        val simReady = AndroidSmsGateway.isAnySimReady(appContext)

        val sm = appContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val hasAccel = sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) != null
        val hasGyro = sm?.getDefaultSensor(Sensor.TYPE_GYROSCOPE) != null
        val hasGravity = sm?.getDefaultSensor(Sensor.TYPE_GRAVITY) != null
        val hasLinearAccel = sm?.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION) != null

        val pm = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val ignoringBattery = try {
            pm?.isIgnoringBatteryOptimizations(appContext.packageName) == true
        } catch (_: Exception) {
            false
        }

        return PermissionStatusSnapshot(
            notificationsGranted = notificationsGranted,
            fineLocationGranted = fineLocation,
            coarseLocationGranted = coarseLocation,
            backgroundLocationGranted = backgroundLocation,
            sendSmsGranted = sendSms,
            receiveSmsGranted = receiveSms,
            exactAlarmGranted = exactAlarmGranted,
            gpsEnabled = gpsEnabled,
            simReady = simReady,
            hasAccelerometer = hasAccel,
            hasGyroscope = hasGyro,
            hasGravitySensor = hasGravity,
            hasLinearAccelerationSensor = hasLinearAccel,
            ignoringBatteryOptimizations = ignoringBattery
        )
    }

    fun buildBatteryOptimizationSettingsIntent(): Intent {
        val batteryIntent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return if (batteryIntent.resolveActivity(appContext.packageManager) != null) {
            batteryIntent
        } else {
            buildAppSettingsIntent()
        }
    }

    fun buildExactAlarmSettingsIntent(): Intent {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                data = Uri.fromParts("package", appContext.packageName, null)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (intent.resolveActivity(appContext.packageManager) != null) {
                return intent
            }
        }
        return buildAppSettingsIntent()
    }

    fun buildAppSettingsIntent(): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", appContext.packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    fun buildLocationSettingsIntent(): Intent =
        Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
}
