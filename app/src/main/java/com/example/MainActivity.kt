package com.example

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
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
import com.example.admin.AdminPanelScreen
import com.example.admin.AdminRepository
import com.example.admin.AdminViewModel
import com.example.authentication.AuthScreen
import com.example.authentication.authStateFlow
import com.example.authentication.signOutUser
import com.example.authorization.UserRole
import com.example.database.LocalAppPrefs
import com.example.firebase.configureAppCheck
import com.example.ui.screens.AboutScreen
import com.example.ui.screens.AutoScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.PersonalitySettingsScreen
import com.example.ui.screens.ReplyHistoryScreen
import com.example.ui.screens.SplashScreen
import com.example.ui.screens.WhatsAppSelectionScreen
import com.example.ui.theme.AssistAutoTheme
import com.example.ui.viewmodel.DashboardStreamState
import com.example.ui.viewmodel.MainViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.auth

object AppRoutes {
    const val HOME = "home"
    const val AUTO = "auto"
    const val ABOUT = "about"
    const val WHATSAPP_SELECTION = "whatsapp_selection"
    const val PERSONALITY_SETTINGS = "personality_settings"
    const val REPLY_HISTORY = "reply_history"
    const val ADMIN_PANEL = "admin_panel"
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // STEP 1: Configure Firebase App Check with launch intent before any UI or ViewModels
        configureAppCheck(this, intent)

        enableEdgeToEdge()
        setContent {
            val app = application as AssistAutoApplication
            val localPrefs by app.container.prefsStore.prefsFlow.collectAsStateWithLifecycle(
                initialValue = LocalAppPrefs()
            )
            AssistAutoTheme(darkTheme = localPrefs.darkThemeEnabled) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    AssistAutoRoot(darkThemeEnabled = localPrefs.darkThemeEnabled)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        configureAppCheck(this, intent)
    }
}

@Composable
fun AssistAutoRoot(darkThemeEnabled: Boolean) {
    var showSplash by remember { mutableStateOf(true) }
    val currentUser by Firebase.auth.authStateFlow()
        .collectAsStateWithLifecycle(initialValue = Firebase.auth.currentUser)

    if (showSplash) {
        SplashScreen(onSplashFinished = { showSplash = false })
        return
    }

    val user = currentUser
    if (user == null) {
        AuthScreen(onAuthSuccess = { /* AuthStateFlow transitions automatically */ })
    } else {
        key(user.uid) {
            AuthenticatedAppShell(
                currentUserId = user.uid,
                darkThemeEnabled = darkThemeEnabled
            )
        }
    }
}

@Composable
fun AuthenticatedAppShell(
    currentUserId: String,
    darkThemeEnabled: Boolean
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }

    val mainViewModel: MainViewModel = viewModel(
        key = currentUserId,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) as AssistAutoApplication
                val c = app.container
                MainViewModel(
                    currentUserId = currentUserId,
                    appRepo = c.whatsAppAppRepository,
                    contactRepo = c.contactAutomationRepository,
                    roleRepo = c.roleRepository,
                    coordinator = c.automationCoordinator,
                    packageManager = c.packageManager,
                    prefsStore = c.prefsStore,
                    personalGeminiStore = c.personalGeminiStore,
                    networkMonitor = c.networkMonitor
                )
            }
        }
    )

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, currentUserId) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                mainViewModel.refreshDeviceStatus(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        mainViewModel.refreshDeviceStatus(context)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val localPrefs by mainViewModel.localPrefs.collectAsStateWithLifecycle()
    val profileState by mainViewModel.userProfileState.collectAsStateWithLifecycle()
    val appConfigsState by mainViewModel.appConfigsState.collectAsStateWithLifecycle()
    val replyHistory by mainViewModel.replyHistory.collectAsStateWithLifecycle()
    val historyLoading by mainViewModel.historyLoading.collectAsStateWithLifecycle()
    val globalConfig by mainViewModel.globalConfig.collectAsStateWithLifecycle()
    val personalGeminiStatus by mainViewModel.personalGeminiStatus.collectAsStateWithLifecycle()
    val personalTestLoading by mainViewModel.personalTestLoading.collectAsStateWithLifecycle()
    val installedApps by mainViewModel.installedApps.collectAsStateWithLifecycle()
    val isOnline by mainViewModel.isOnline.collectAsStateWithLifecycle()
    val notificationAccessGranted by mainViewModel.notificationAccessGranted.collectAsStateWithLifecycle()
    val listenerConnected by mainViewModel.listenerConnected.collectAsStateWithLifecycle()
    val liveProcessing by mainViewModel.liveProcessing.collectAsStateWithLifecycle()
    val verifiedRole by mainViewModel.verifiedRole.collectAsStateWithLifecycle()
    val simulationLoading by mainViewModel.simulationLoading.collectAsStateWithLifecycle()
    val simulationResult by mainViewModel.simulationResult.collectAsStateWithLifecycle()
    val smartConditionDraft by mainViewModel.smartConditionDraft.collectAsStateWithLifecycle()
    val isSmartConditionEditorOpen by mainViewModel.isSmartConditionEditorOpen.collectAsStateWithLifecycle()
    val smartConditionSaving by mainViewModel.smartConditionSaving.collectAsStateWithLifecycle()
    val smartConditionError by mainViewModel.smartConditionError.collectAsStateWithLifecycle()
    val uiMessage by mainViewModel.uiMessage.collectAsStateWithLifecycle()

    val profile = (profileState as? DashboardStreamState.Success)?.data
    val appConfigs = (appConfigsState as? DashboardStreamState.Success)?.data.orEmpty()

    val openNotificationSettings: () -> Unit = {
        runCatching {
            context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
    }

    val openAppInfoSettings: () -> Unit = {
        runCatching {
            val appIntent = Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", context.packageName, null)
            )
            context.startActivity(appIntent)
        }
    }

    val openBatterySettings: () -> Unit = {
        runCatching {
            context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }.onFailure {
            openAppInfoSettings()
        }
    }

    LaunchedEffect(uiMessage) {
        val msg = uiMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            mainViewModel.clearUiMessage()
        }
    }

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route ?: AppRoutes.HOME
    val topLevelRoutes = setOf(AppRoutes.HOME, AppRoutes.AUTO, AppRoutes.ABOUT)
    val showTopLevelNav = currentRoute in topLevelRoutes

    val navItems = listOf(
        Triple(AppRoutes.HOME, "HOME", Icons.Rounded.Home),
        Triple(AppRoutes.AUTO, "AUTO", Icons.Rounded.AutoAwesome),
        Triple(AppRoutes.ABOUT, "ABOUT", Icons.Rounded.Info)
    )

    val navigateToTopLevel: (String) -> Unit = { route ->
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavigationRail = maxWidth >= 600.dp && showTopLevelNav

        // Zero out outer Scaffold top insets so child screens/TopAppBars never double-consume status bar height
        Scaffold(
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            bottomBar = {
                if (showTopLevelNav && !useNavigationRail) {
                    NavigationBar {
                        navItems.forEach { (route, label, icon) ->
                            NavigationBarItem(
                                selected = currentRoute == route,
                                onClick = { navigateToTopLevel(route) },
                                icon = { Icon(icon, contentDescription = label) },
                                label = { Text(label) },
                                modifier = Modifier.testTag("bottom_nav_${route}")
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
                if (useNavigationRail) {
                    NavigationRail {
                        navItems.forEach { (route, label, icon) ->
                            NavigationRailItem(
                                selected = currentRoute == route,
                                onClick = { navigateToTopLevel(route) },
                                icon = { Icon(icon, contentDescription = label) },
                                label = { Text(label) },
                                modifier = Modifier.testTag("rail_nav_${route}")
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f)) {
                    NavHost(
                        navController = navController,
                        startDestination = AppRoutes.HOME
                    ) {
                        composable(AppRoutes.HOME) {
                            HomeScreen(
                                profile = profile,
                                appConfigs = appConfigs,
                                installedApps = installedApps,
                                history = replyHistory,
                                globalConfig = globalConfig,
                                personalGeminiStatus = personalGeminiStatus,
                                localPrefs = localPrefs,
                                isOnline = isOnline,
                                notificationAccessGranted = notificationAccessGranted,
                                listenerConnected = listenerConnected,
                                liveProcessing = liveProcessing,
                                darkThemeEnabled = darkThemeEnabled,
                                onToggleTheme = mainViewModel::toggleTheme,
                                onToggleMasterAutoReply = mainViewModel::toggleMasterAutoReply,
                                onAcceptAiConsent = { mainViewModel.acceptAiConsent(true) },
                                onOpenNotificationSettings = openNotificationSettings,
                                onOpenBatterySettings = openBatterySettings,
                                onNavigateToAuto = { navigateToTopLevel(AppRoutes.AUTO) },
                                onNavigateToApps = { navController.navigate(AppRoutes.WHATSAPP_SELECTION) },
                                onNavigateToPersonality = { navController.navigate(AppRoutes.PERSONALITY_SETTINGS) },
                                onNavigateToHistory = { navController.navigate(AppRoutes.REPLY_HISTORY) }
                            )
                        }

                        composable(AppRoutes.AUTO) {
                            AutoScreen(
                                profile = profile,
                                appConfigs = appConfigs,
                                installedApps = installedApps,
                                globalConfig = globalConfig,
                                personalGeminiStatus = personalGeminiStatus,
                                localPrefs = localPrefs,
                                notificationAccessGranted = notificationAccessGranted,
                                listenerConnected = listenerConnected,
                                liveProcessing = liveProcessing,
                                historyCount = replyHistory.size,
                                smartConditionDraft = smartConditionDraft,
                                isConditionEditorOpen = isSmartConditionEditorOpen,
                                smartConditionSaving = smartConditionSaving,
                                smartConditionError = smartConditionError,
                                onToggleMasterAutoReply = mainViewModel::toggleMasterAutoReply,
                                onToggleAiConsent = mainViewModel::acceptAiConsent,
                                onUpdateSmartConditionDraft = mainViewModel::updateSmartConditionDraft,
                                onOpenSmartConditionEditor = mainViewModel::openSmartConditionEditor,
                                onCloseSmartConditionEditor = mainViewModel::closeSmartConditionEditor,
                                onClearSmartConditionDraft = mainViewModel::clearSmartConditionDraft,
                                onSaveSmartCondition = { mainViewModel.saveSmartCondition() },
                                onDeleteSavedSmartCondition = mainViewModel::deleteSavedSmartCondition,
                                onSaveAppSettings = { appType, enabled, message, useAi, groupReply, smartCondition ->
                                    mainViewModel.updateAppConfig(
                                        appType = appType,
                                        autoReplyEnabled = enabled,
                                        autoReplyMessage = message,
                                        useGeminiAi = useAi,
                                        groupReplyEnabled = groupReply,
                                        smartCondition = smartCondition,
                                        showSaveConfirmation = true
                                    )
                                },
                                onOpenNotificationSettings = openNotificationSettings,
                                onRebindListener = { mainViewModel.rebindListenerService(context) },
                                onOpenBatterySettings = openBatterySettings,
                                onOpenAppInfoSettings = openAppInfoSettings,
                                onNavigateToApps = { navController.navigate(AppRoutes.WHATSAPP_SELECTION) },
                                onNavigateToPersonality = { navController.navigate(AppRoutes.PERSONALITY_SETTINGS) },
                                onNavigateToHistory = { navController.navigate(AppRoutes.REPLY_HISTORY) }
                            )
                        }

                        composable(AppRoutes.ABOUT) {
                            AboutScreen(
                                verifiedRole = verifiedRole,
                                globalConfig = globalConfig,
                                personalGeminiStatus = personalGeminiStatus,
                                personalTestLoading = personalTestLoading,
                                onSavePersonalGemini = mainViewModel::savePersonalGemini,
                                onTestPersonalGemini = mainViewModel::testPersonalGeminiConnection,
                                onDeletePersonalGemini = mainViewModel::deletePersonalGemini,
                                onOpenAdminPanel = {
                                    if (verifiedRole == UserRole.ADMIN) {
                                        navController.navigate(AppRoutes.ADMIN_PANEL)
                                    }
                                },
                                onDeleteAccountAndData = {
                                    mainViewModel.deleteAccountAndData {
                                        signOutUser(credentialManager, scope)
                                    }
                                },
                                onSignOut = {
                                    mainViewModel.prepareForSignOut()
                                    signOutUser(credentialManager, scope)
                                }
                            )
                        }

                        composable(AppRoutes.WHATSAPP_SELECTION) {
                            WhatsAppSelectionScreen(
                                installedApps = installedApps,
                                appConfigs = appConfigs,
                                localPrefs = localPrefs,
                                liveProcessing = liveProcessing,
                                onBack = { navController.popBackStack() },
                                onSaveAppSettings = { appType, enabled, message, useAi, groupReply, smartCondition ->
                                    mainViewModel.updateAppConfig(
                                        appType = appType,
                                        autoReplyEnabled = enabled,
                                        autoReplyMessage = message,
                                        useGeminiAi = useAi,
                                        groupReplyEnabled = groupReply,
                                        smartCondition = smartCondition,
                                        showSaveConfirmation = true
                                    )
                                }
                            )
                        }

                        composable(AppRoutes.PERSONALITY_SETTINGS) {
                            PersonalitySettingsScreen(
                                appConfigs = appConfigs,
                                savedSmartCondition = profile?.smartCondition?.takeIf { it.isNotBlank() }
                                    ?: localPrefs.smartCondition,
                                simulationLoading = simulationLoading,
                                simulationResult = simulationResult,
                                onBack = { navController.popBackStack() },
                                onSavePersonality = { appType, p, lang, len, inst ->
                                    mainViewModel.updateAppConfig(
                                        appType = appType,
                                        defaultPersonality = p,
                                        defaultLanguage = lang,
                                        defaultReplyLength = len,
                                        customInstructions = inst,
                                        showSaveConfirmation = true
                                    )
                                },
                                onRunSimulation = mainViewModel::runAiSimulation
                            )
                        }

                        composable(AppRoutes.REPLY_HISTORY) {
                            ReplyHistoryScreen(
                                history = replyHistory,
                                isLoading = historyLoading,
                                isOnline = isOnline,
                                onBack = { navController.popBackStack() },
                                onLoadMore = mainViewModel::loadMoreHistory,
                                onDeleteRecord = mainViewModel::deleteHistoryRecord,
                                onClearHistory = mainViewModel::clearHistory
                            )
                        }

                        composable(AppRoutes.ADMIN_PANEL) {
                            val adminViewModel: AdminViewModel = viewModel(
                                key = "admin_$currentUserId",
                                factory = viewModelFactory {
                                    initializer {
                                        val app = checkNotNull(this[APPLICATION_KEY]) as AssistAutoApplication
                                        val c = app.container
                                        AdminViewModel(
                                            currentUserId = currentUserId,
                                            databaseId = c.databaseId,
                                            adminRepo = AdminRepository(c.firestore, c.adminAccessGuard),
                                            appRepo = c.whatsAppAppRepository,
                                            contactRepo = c.contactAutomationRepository,
                                            geminiEngine = c.geminiReplyEngine,
                                            packageManager = c.packageManager,
                                            networkMonitor = c.networkMonitor,
                                            listenerConnected = c.automationCoordinator.listenerConnected
                                        )
                                    }
                                }
                            )
                            AdminPanelScreen(
                                verifiedRole = verifiedRole,
                                adminViewModel = adminViewModel,
                                onBack = { navController.popBackStack() }
                            )
                        }
                    }
                }
            }
        }
    }
}
