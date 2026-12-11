package com.example

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Medication
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.data.cloud.GoogleAuthHelper
import com.example.hardware.SmsAlertDispatcher
import com.example.ui.AppInitState
import com.example.ui.MainViewModel
import com.example.ui.components.ElderGuardLogoBadge
import com.example.ui.screens.ContactsScreen
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.EmergencyAlertScreen
import com.example.ui.screens.FamilyCaregiverScreen
import com.example.ui.screens.HistoryScreen
import com.example.ui.screens.MedicineReminderOverlayScreen
import com.example.ui.screens.MedicineScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.SplashLoadingScreen
import com.example.ui.theme.AppThemeMode
import com.example.ui.theme.ElderGuardTheme
import com.google.firebase.Firebase
import com.google.firebase.auth.auth

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        configureLockScreenEmergencyDisplay()

        setContent {
            ElderGuardRootApp()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
    }

    private fun configureLockScreenEmergencyDisplay() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
    }

    companion object {
        const val EXTRA_OPEN_EMERGENCY = "extra_open_emergency"
        const val EXTRA_OPEN_MEDICINE_REMINDER = "extra_open_medicine_reminder"
        const val ROUTE_FAMILY_CAREGIVER = "family"
        const val ROUTE_HISTORY = "history"
    }
}

private enum class ElderGuardTab(
    val route: String,
    val label: String,
    val icon: ImageVector
) {
    HOME("home", "Home", Icons.Filled.Home),
    MEDICINE("medicine", "Medicines", Icons.Filled.Medication),
    CONTACTS("contacts", "Contacts", Icons.Filled.People),
    SETTINGS("settings", "Settings", Icons.Filled.Settings)
}

private enum class RootSurfaceState {
    EMERGENCY,
    MEDICINE_ALARM,
    SPLASH_LOADING,
    DASHBOARD
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ElderGuardRootApp() {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val app = context.applicationContext as ElderGuardApp

    val mainViewModel: MainViewModel = viewModel(
        factory = viewModelFactory {
            initializer {
                val application = checkNotNull(this[APPLICATION_KEY]) as ElderGuardApp
                MainViewModel.fromContainer(application.container)
            }
        }
    )

    val settings by mainViewModel.settings.collectAsStateWithLifecycle()
    val contacts by mainViewModel.contacts.collectAsStateWithLifecycle()
    val incidents by mainViewModel.incidents.collectAsStateWithLifecycle()
    val recipientAcks by mainViewModel.recipientAcks.collectAsStateWithLifecycle()
    val medicines by mainViewModel.medicines.collectAsStateWithLifecycle()
    val doseLogs by mainViewModel.doseLogs.collectAsStateWithLifecycle()
    val battery by mainViewModel.battery.collectAsStateWithLifecycle()
    val monitoringStatus by mainViewModel.monitoringStatus.collectAsStateWithLifecycle()
    val countdownState by mainViewModel.countdownState.collectAsStateWithLifecycle()
    val sensorDiagnostics by mainViewModel.sensorDiagnostics.collectAsStateWithLifecycle()
    val activeMedicineReminder by mainViewModel.activeMedicineReminder.collectAsStateWithLifecycle()
    val permissions by mainViewModel.permissions.collectAsStateWithLifecycle()
    val locationBusy by mainViewModel.locationBusy.collectAsStateWithLifecycle()
    val locationStatusNote by mainViewModel.locationStatusNote.collectAsStateWithLifecycle()
    val userMessage by mainViewModel.userMessage.collectAsStateWithLifecycle()
    val initState by mainViewModel.initState.collectAsStateWithLifecycle()

    val currentUser by GoogleAuthHelper.authStateFlow(Firebase.auth)
        .collectAsStateWithLifecycle(initialValue = Firebase.auth.currentUser)

    val systemDark = isSystemInDarkTheme()
    val useDarkTheme = when (AppThemeMode.fromKey(settings.themeMode)) {
        AppThemeMode.LIGHT -> false
        AppThemeMode.DARK -> true
        AppThemeMode.SYSTEM -> systemDark
    }

    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(Unit) {
        mainViewModel.initializeApp(context)
    }

    // Refresh permission, GPS, SIM, exact-alarm, and battery readiness on resume
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                mainViewModel.refreshReadiness()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(userMessage) {
        val msg = userMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            mainViewModel.clearUserMessage()
        }
    }

    val corePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        mainViewModel.refreshReadiness()
    }

    val backgroundLocationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        mainViewModel.refreshReadiness()
    }

    val requestCorePermissions: () -> Unit = {
        val toRequest = mutableListOf(
            Manifest.permission.SEND_SMS,
            Manifest.permission.RECEIVE_SMS,
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            toRequest.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        corePermissionLauncher.launch(toRequest.toTypedArray())
    }

    val requestBackgroundLocation: () -> Unit = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            backgroundLocationLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        }
    }

    val openMapsUrl: (String) -> Unit = { url ->
        try {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            )
        } catch (_: Exception) {
        }
    }

    val openSmsFallback: (List<String>, String) -> Unit = { phones, body ->
        try {
            context.startActivity(SmsAlertDispatcher.buildSmsAppFallbackIntent(phones, body))
        } catch (_: Exception) {
        }
    }

    val openExactAlarmSettings: () -> Unit = {
        try {
            context.startActivity(app.container.readinessChecker.buildExactAlarmSettingsIntent())
        } catch (_: Exception) {
        }
    }

    ElderGuardTheme(darkTheme = useDarkTheme) {
        val rootSurfaceState = when {
            countdownState != null -> RootSurfaceState.EMERGENCY
            activeMedicineReminder != null -> RootSurfaceState.MEDICINE_ALARM
            initState !is AppInitState.Ready -> RootSurfaceState.SPLASH_LOADING
            else -> RootSurfaceState.DASHBOARD
        }

        AnimatedContent(
            targetState = rootSurfaceState,
            transitionSpec = {
                fadeIn(animationSpec = tween(280)) togetherWith fadeOut(animationSpec = tween(220))
            },
            label = "root_surface_transition"
        ) { targetSurface ->
            when (targetSurface) {
                RootSurfaceState.EMERGENCY -> {
                    val activeEmergency = countdownState
                    if (activeEmergency != null) {
                        Scaffold(
                            contentWindowInsets = WindowInsets.safeDrawing,
                            snackbarHost = { SnackbarHost(snackbarHostState) }
                        ) { innerPadding ->
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(innerPadding),
                                contentAlignment = Alignment.TopCenter
                            ) {
                                EmergencyAlertScreen(
                                    state = activeEmergency,
                                    onConfirmOk = { mainViewModel.confirmUserOk(context, activeEmergency.incidentId) },
                                    onSendSosNow = { mainViewModel.sendSosNow(context, activeEmergency.incidentId) },
                                    onOpenSmsFallback = openSmsFallback,
                                    onMarkRecipientAcked = { incidentId, contactId ->
                                        mainViewModel.markRecipientAcknowledgedManually(context, incidentId, contactId)
                                    },
                                    onStopReminders = { incidentId ->
                                        mainViewModel.stopEmergencyReminders(context, incidentId)
                                    },
                                    onDismissCompleted = { mainViewModel.dismissCompletedEmergencyOverlay(context) },
                                    onRetryFailedSms = { incidentId ->
                                        mainViewModel.retryFailedEmergencySms(context, incidentId)
                                    },
                                    modifier = Modifier.widthIn(max = 640.dp)
                                )
                            }
                        }
                    }
                }

                RootSurfaceState.MEDICINE_ALARM -> {
                    val activeMedicineGroup = activeMedicineReminder
                    if (activeMedicineGroup != null) {
                        Scaffold(
                            contentWindowInsets = WindowInsets.safeDrawing,
                            snackbarHost = { SnackbarHost(snackbarHostState) }
                        ) { innerPadding ->
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(innerPadding),
                                contentAlignment = Alignment.TopCenter
                            ) {
                                MedicineReminderOverlayScreen(
                                    group = activeMedicineGroup,
                                    onAcknowledgeSingle = { doseLogId ->
                                        mainViewModel.acknowledgeSingleDose(context, doseLogId)
                                    },
                                    onAcknowledgeAllInGroup = {
                                        mainViewModel.acknowledgeMedicineSlotGroup(
                                            context = context,
                                            dateKey = activeMedicineGroup.scheduledDateKey,
                                            timeHHmm = activeMedicineGroup.scheduledTimeHHmm
                                        )
                                    },
                                    onDismissUnacknowledged = {
                                        mainViewModel.dismissMedicineReminderUnacknowledged(
                                            context = context,
                                            dateKey = activeMedicineGroup.scheduledDateKey,
                                            timeHHmm = activeMedicineGroup.scheduledTimeHHmm
                                        )
                                    },
                                    onRemindMeAgain = {
                                        mainViewModel.snoozeMedicineReminder(
                                            context = context,
                                            dateKey = activeMedicineGroup.scheduledDateKey,
                                            timeHHmm = activeMedicineGroup.scheduledTimeHHmm
                                        )
                                    },
                                    modifier = Modifier.widthIn(max = 640.dp)
                                )
                            }
                        }
                    }
                }

                RootSurfaceState.SPLASH_LOADING -> {
                    SplashLoadingScreen(
                        initState = initState,
                        onRetry = { mainViewModel.initializeApp(context, forceRetry = true) },
                        onContinueAnyway = { mainViewModel.continuePastInitError() }
                    )
                }

                RootSurfaceState.DASHBOARD -> {
                    val navController = rememberNavController()
                    val backStackEntry by navController.currentBackStackEntryAsState()
                    val currentRoute = backStackEntry?.destination?.route ?: ElderGuardTab.HOME.route

                    val navigateToTab: (ElderGuardTab) -> Unit = { tab ->
                        navController.navigate(tab.route) {
                            popUpTo(navController.graph.findStartDestination().id) {
                                saveState = true
                            }
                            launchSingleTop = true
                            restoreState = true
                        }
                    }

                    val openFamilyCaregiverScreen: () -> Unit = {
                        navController.navigate(MainActivity.ROUTE_FAMILY_CAREGIVER) {
                            launchSingleTop = true
                        }
                    }

                    val openHistoryScreen: () -> Unit = {
                        navController.navigate(MainActivity.ROUTE_HISTORY) {
                            launchSingleTop = true
                        }
                    }

                    val isSubScreen = currentRoute == MainActivity.ROUTE_FAMILY_CAREGIVER ||
                        currentRoute == MainActivity.ROUTE_HISTORY

                    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                        val useNavRail = maxWidth >= 700.dp

                        Scaffold(
                            contentWindowInsets = WindowInsets.safeDrawing,
                            containerColor = MaterialTheme.colorScheme.background,
                            snackbarHost = { SnackbarHost(snackbarHostState) },
                            topBar = {
                                CenterAlignedTopAppBar(
                                    title = {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.Center
                                        ) {
                                            ElderGuardLogoBadge(size = 32.dp, showGoldRing = true)
                                            Spacer(modifier = Modifier.width(10.dp))
                                            Text(
                                                text = when (currentRoute) {
                                                    MainActivity.ROUTE_FAMILY_CAREGIVER -> "Family App"
                                                    MainActivity.ROUTE_HISTORY -> "Alert History"
                                                    else -> "ElderGuard"
                                                },
                                                style = MaterialTheme.typography.headlineSmall,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    },
                                    navigationIcon = {
                                        if (isSubScreen) {
                                            IconButton(
                                                onClick = { navController.popBackStack() },
                                                modifier = Modifier.testTag("subscreen_back_button")
                                            ) {
                                                Icon(
                                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                                    contentDescription = "Back"
                                                )
                                            }
                                        }
                                    },
                                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                                        containerColor = MaterialTheme.colorScheme.surface,
                                        titleContentColor = MaterialTheme.colorScheme.onSurface
                                    )
                                )
                            },
                            bottomBar = {
                                if (!useNavRail) {
                                    NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                                        ElderGuardTab.entries.forEach { tab ->
                                            NavigationBarItem(
                                                selected = currentRoute == tab.route,
                                                onClick = { navigateToTab(tab) },
                                                icon = { Icon(tab.icon, contentDescription = tab.label) },
                                                label = { Text(tab.label, maxLines = 1) },
                                                modifier = Modifier.testTag("nav_${tab.route}")
                                            )
                                        }
                                    }
                                }
                            }
                        ) { innerPadding ->
                            Row(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(innerPadding)
                            ) {
                                if (useNavRail) {
                                    NavigationRail(
                                        modifier = Modifier.fillMaxHeight(),
                                        containerColor = MaterialTheme.colorScheme.surface
                                    ) {
                                        ElderGuardTab.entries.forEach { tab ->
                                            NavigationRailItem(
                                                selected = currentRoute == tab.route,
                                                onClick = { navigateToTab(tab) },
                                                icon = { Icon(tab.icon, contentDescription = tab.label) },
                                                label = { Text(tab.label) },
                                                modifier = Modifier.testTag("nav_${tab.route}")
                                            )
                                        }
                                    }
                                }

                                Box(
                                    modifier = Modifier.fillMaxSize(),
                                    contentAlignment = Alignment.TopCenter
                                ) {
                                    NavHost(
                                        navController = navController,
                                        startDestination = ElderGuardTab.HOME.route,
                                        enterTransition = { fadeIn(animationSpec = tween(220)) },
                                        exitTransition = { fadeOut(animationSpec = tween(180)) },
                                        modifier = Modifier.widthIn(max = 680.dp)
                                    ) {
                                        composable(ElderGuardTab.HOME.route) {
                                            DashboardScreen(
                                                settings = settings,
                                                monitoringStatus = monitoringStatus,
                                                contacts = contacts,
                                                medicines = medicines,
                                                doseLogs = doseLogs,
                                                incidents = incidents,
                                                recipientAcks = recipientAcks,
                                                battery = battery,
                                                permissions = permissions,
                                                locationBusy = locationBusy,
                                                locationStatusNote = locationStatusNote,
                                                onToggleMonitoring = { enable ->
                                                    if (enable && !permissions.notificationsGranted &&
                                                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                                                    ) {
                                                        requestCorePermissions()
                                                    }
                                                    mainViewModel.setMonitoringEnabled(context, enable)
                                                },
                                                onConfirmManualSos = { mainViewModel.triggerManualSos(context) },
                                                onSendLiveLocationSms = { mainViewModel.sendLiveLocationSmsNow(context) },
                                                onRefreshGps = { mainViewModel.refreshRealGpsNow() },
                                                onOpenMedicine = { navigateToTab(ElderGuardTab.MEDICINE) },
                                                onOpenContacts = { navigateToTab(ElderGuardTab.CONTACTS) },
                                                onOpenHistory = openHistoryScreen,
                                                onOpenFamily = openFamilyCaregiverScreen,
                                                onOpenSettings = { navigateToTab(ElderGuardTab.SETTINGS) },
                                                onRequestCorePermissions = requestCorePermissions,
                                                onOpenBatterySettings = {
                                                    context.startActivity(
                                                        app.container.readinessChecker.buildBatteryOptimizationSettingsIntent()
                                                    )
                                                }
                                            )
                                        }

                                        composable(ElderGuardTab.MEDICINE.route) {
                                            MedicineScreen(
                                                medicines = medicines,
                                                doseLogs = doseLogs,
                                                remindersEnabled = settings.medicineRemindersEnabled,
                                                exactAlarmGranted = permissions.exactAlarmGranted,
                                                onEnsureTodayLogs = { mainViewModel.ensureTodayDoseLogs() },
                                                onSaveMedicine = { id, name, times, startDate, endDate, notes ->
                                                    mainViewModel.saveMedicine(id, name, times, startDate, endDate, notes)
                                                },
                                                onTogglePaused = { mainViewModel.toggleMedicinePaused(it) },
                                                onDeleteMedicine = { mainViewModel.deleteMedicine(it) },
                                                onAcknowledgeSingleDose = { doseLogId ->
                                                    mainViewModel.acknowledgeSingleDose(context, doseLogId)
                                                },
                                                onAcknowledgeSlotGroup = { dateKey, timeHHmm ->
                                                    mainViewModel.acknowledgeMedicineSlotGroup(context, dateKey, timeHHmm)
                                                },
                                                onTestVoice = { medName ->
                                                    mainViewModel.testMedicineVoice(context, medName)
                                                },
                                                onOpenExactAlarmSettings = openExactAlarmSettings
                                            )
                                        }

                                        composable(ElderGuardTab.CONTACTS.route) {
                                            ContactsScreen(
                                                contacts = contacts,
                                                onSaveContact = { id, name, phone, rel, primary, selected ->
                                                    mainViewModel.saveContact(id, name, phone, rel, primary, selected)
                                                },
                                                onToggleSelected = { mainViewModel.toggleContactSelected(it) },
                                                onSetPrimary = { mainViewModel.setPrimaryContact(it) },
                                                onDeleteContact = { mainViewModel.deleteContact(it) }
                                            )
                                        }

                                        composable(MainActivity.ROUTE_HISTORY) {
                                            HistoryScreen(
                                                incidents = incidents,
                                                recipientAcks = recipientAcks,
                                                onOpenMapsUrl = openMapsUrl,
                                                onMarkRecipientAcked = { incidentId, contactId ->
                                                    mainViewModel.markRecipientAcknowledgedManually(context, incidentId, contactId)
                                                },
                                                onStopReminders = { incidentId ->
                                                    mainViewModel.stopEmergencyReminders(context, incidentId)
                                                }
                                            )
                                        }

                                        composable(MainActivity.ROUTE_FAMILY_CAREGIVER) {
                                            FamilyCaregiverScreen(
                                                currentUser = currentUser,
                                                onSignedIn = { mainViewModel.syncAllToCloudAfterSignIn() },
                                                onSignedOut = { },
                                                onOpenMapsUrl = openMapsUrl
                                            )
                                        }

                                        composable(ElderGuardTab.SETTINGS.route) {
                                            SettingsScreen(
                                                settings = settings,
                                                permissions = permissions,
                                                sensorDiagnostics = sensorDiagnostics,
                                                currentUser = currentUser,
                                                onUpdateUserName = { mainViewModel.updateUserName(it) },
                                                onToggleMonitoring = { mainViewModel.setMonitoringEnabled(context, it) },
                                                onToggleFallDetection = { mainViewModel.setFallDetectionEnabled(it) },
                                                onSelectSensitivity = { mainViewModel.setSensitivityPreset(it) },
                                                onSelectCountdownSec = { mainViewModel.setCountdownDurationSec(it) },
                                                onToggleLocationSharing = { mainViewModel.setLocationSharingEnabled(it) },
                                                onToggleAlarmSound = { mainViewModel.setAlarmSoundEnabled(it) },
                                                onToggleVoicePrompt = { mainViewModel.setVoicePromptEnabled(it) },
                                                onToggleVibration = { mainViewModel.setVibrationEnabled(it) },
                                                onToggleMedicineReminders = { mainViewModel.setMedicineRemindersEnabled(it) },
                                                onSelectSmsReminderInterval = { mainViewModel.setSmsReminderIntervalMin(it) },
                                                onSelectSmsMaxReminders = { mainViewModel.setSmsMaxRemindersPerRecipient(it) },
                                                onToggleAllowFamilyMedicine = { mainViewModel.setAllowFamilyMedicineManagement(it) },
                                                onSelectThemeMode = { mainViewModel.setThemeMode(it) },
                                                onRequestCorePermissions = requestCorePermissions,
                                                onRequestBackgroundLocation = requestBackgroundLocation,
                                                onOpenBatterySettings = {
                                                    context.startActivity(
                                                        app.container.readinessChecker.buildBatteryOptimizationSettingsIntent()
                                                    )
                                                },
                                                onOpenExactAlarmSettings = openExactAlarmSettings,
                                                onOpenAppSettings = {
                                                    context.startActivity(
                                                        app.container.readinessChecker.buildAppSettingsIntent()
                                                    )
                                                },
                                                onOpenLocationSettings = {
                                                    context.startActivity(
                                                        app.container.readinessChecker.buildLocationSettingsIntent()
                                                    )
                                                },
                                                onOpenFamilyViewer = openFamilyCaregiverScreen,
                                                onTriggerSafeTest = { dir, dryRun, sec ->
                                                    mainViewModel.triggerSafeTestCountdown(context, dir, dryRun, sec)
                                                },
                                                onAddCaregiverEmail = { mainViewModel.addCaregiverEmail(it) },
                                                onRemoveCaregiverEmail = { mainViewModel.removeCaregiverEmail(it) },
                                                onSignedIn = { mainViewModel.syncAllToCloudAfterSignIn() },
                                                onSignedOut = { }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
