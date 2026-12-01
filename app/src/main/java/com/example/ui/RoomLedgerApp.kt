package com.example.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.EventRepeat
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.TableChart
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.EventRepeat
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.BuildConfig
import com.example.R
import com.example.core.AppThemeMode
import com.example.core.RoommateSessionStore
import com.example.core.WebAppLinkStore
import com.example.core.authStateFlow
import com.example.core.sendPasswordReset
import com.example.core.signOutSafely
import com.example.data.model.ExpenseCategory
import com.example.data.model.RecurringBill
import com.example.data.repository.HouseholdRepository
import com.example.service.BillReminderWorker
import com.example.service.ExpenseSyncWorker
import com.example.service.NotificationHelper
import com.example.ui.components.AppUpdateDialog
import com.example.ui.screens.AddExpenseSheetContent
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.BillsScreen
import com.example.ui.screens.EmailAuthScreen
import com.example.ui.screens.HistoryScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.HouseholdOnboardingScreen
import com.example.ui.screens.LastMonthBalancesDialog
import com.example.ui.screens.RecurringBillEditorSheet
import com.example.ui.screens.RoomScreen
import com.example.ui.screens.SettingsSheetContent
import com.example.viewmodel.ActiveSession
import com.example.viewmodel.AddExpenseViewModel
import com.example.viewmodel.HouseholdUiState
import com.example.viewmodel.HouseholdViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.launch

private enum class TopDestination(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    HOME("home", "Sheet", Icons.Rounded.TableChart, Icons.Outlined.TableChart),
    HISTORY("history", "History", Icons.Rounded.ReceiptLong, Icons.Outlined.ReceiptLong),
    BILLS("bills", "Bills", Icons.Rounded.EventRepeat, Icons.Outlined.EventRepeat),
    ROOM("room", "Room", Icons.Rounded.Group, Icons.Outlined.Group)
}

@Composable
fun RoomLedgerApp(
    themeMode: AppThemeMode = AppThemeMode.LIGHT,
    onChangeThemeMode: (AppThemeMode) -> Unit = {}
) {
    val context = LocalContext.current
    val auth = Firebase.auth
    val currentUser by auth.authStateFlow().collectAsStateWithLifecycle(initialValue = auth.currentUser)
    val roommateSessionStore = remember(context) { RoommateSessionStore(context) }

    val user = currentUser

    LaunchedEffect(Unit) {
        // Clear any legacy unauthenticated roommate session so every user signs in securely
        roommateSessionStore.clear()
    }

    if (user != null) {
        val resolvedName = user.displayName
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.take(80)
            ?: user.email
                ?.substringBefore("@")
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?.take(80)
            ?: "Member"
        val providerIds = user.providerData.mapNotNull { it.providerId }
        val hasGoogle = "google.com" in providerIds
        val hasPassword = "password" in providerIds
        val providerLabel = when {
            hasGoogle && hasPassword -> "Google (Gmail) & Email"
            hasGoogle -> "Google (Gmail)"
            hasPassword -> "Email & Password"
            else -> "Verified Account"
        }
        val activeSession = ActiveSession.Homeowner(
            uid = user.uid,
            displayName = resolvedName,
            email = user.email.orEmpty().take(160),
            photoUrl = user.photoUrl?.toString(),
            authProviderLabel = providerLabel,
            isEmailPasswordAccount = hasPassword
        )
        key("auth_${user.uid}") {
            ActiveHouseholdHost(
                session = activeSession,
                roommateSessionStore = roommateSessionStore,
                themeMode = themeMode,
                onChangeThemeMode = onChangeThemeMode
            )
        }
    } else {
        var showEmailAuthPage by remember { mutableStateOf(false) }
        AnimatedContent(
            targetState = showEmailAuthPage,
            transitionSpec = {
                fadeIn(animationSpec = tween(200)).togetherWith(fadeOut(animationSpec = tween(160)))
            },
            label = "auth_page_transition"
        ) { onEmailPage ->
            if (onEmailPage) {
                EmailAuthScreen(
                    onBack = { showEmailAuthPage = false },
                    onAuthSuccess = { showEmailAuthPage = false }
                )
            } else {
                AuthScreen(
                    onOpenEmailSignIn = { showEmailAuthPage = true },
                    onAuthSuccess = { /* AuthStateListener automatically transitions */ }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ActiveHouseholdHost(
    session: ActiveSession,
    roommateSessionStore: RoommateSessionStore,
    themeMode: AppThemeMode,
    onChangeThemeMode: (AppThemeMode) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    val snackbarHostState = remember { SnackbarHostState() }
    val sessionKey = if (session.isHomeowner) "owner_${session.actorId}" else "rm_${session.actorId}"

    val householdViewModel: HouseholdViewModel = viewModel(
        key = "hh_$sessionKey",
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY])
                val dbId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(dbId)
                HouseholdViewModel(
                    repository = HouseholdRepository(db),
                    activeSession = session,
                    roommateSessionStore = roommateSessionStore,
                    onPostNotification = { id, title, body, isReminder ->
                        NotificationHelper.showPaymentNotification(app, id, title, body, isReminder)
                    },
                    onSyncEndOfMonthReminder = { hhName, pendingSummary, enabled ->
                        BillReminderWorker.syncEndOfMonthSchedule(app, hhName, pendingSummary, enabled)
                    },
                    onSyncExpenseWorker = { hhId, currencySym, actorId, enabled ->
                        ExpenseSyncWorker.syncSchedule(app, hhId, currencySym, actorId, enabled)
                    },
                    hasSeededExpenseBaseline = { hhId ->
                        NotificationHelper.hasSeededExpenseBaseline(app, hhId)
                    },
                    seedExpenseBaseline = { hhId, ids ->
                        NotificationHelper.seedExpenseBaseline(app, hhId, ids)
                    },
                    markExpenseSeen = { hhId, expId ->
                        NotificationHelper.markExpenseSeen(app, hhId, expId)
                    },
                    isLocallyCreatedExpense = { expId ->
                        NotificationHelper.isLocallyCreatedExpense(expId)
                    }
                )
            }
        }
    )

    val addExpenseViewModel: AddExpenseViewModel = viewModel(
        key = "add_exp_$sessionKey",
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY])
                val dbId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(dbId)
                AddExpenseViewModel(
                    repository = HouseholdRepository(db),
                    actorId = session.actorId
                )
            }
        }
    )

    val uiState by householdViewModel.uiState.collectAsStateWithLifecycle()
    val isBusy by householdViewModel.isActionBusy.collectAsStateWithLifecycle()
    val receiptViewerState by householdViewModel.receiptViewerState.collectAsStateWithLifecycle()
    var showAddExpenseSheet by remember { mutableStateOf(false) }
    var showSettingsSheet by remember { mutableStateOf(false) }
    var showAddFixedBillFromSettings by remember { mutableStateOf(false) }
    var editingBillFromSettings by remember { mutableStateOf<RecurringBill?>(null) }
    var showLastMonthBalancesDialog by remember { mutableStateOf(false) }
    var dismissedUpdateVersionCode by remember(sessionKey) { mutableStateOf<Int?>(null) }
    var forceShowUpdateDialog by remember { mutableStateOf(false) }

    val openWebAppUrl: (String) -> Unit = { rawUrl ->
        val safeUrl = WebAppLinkStore.sanitizeHttpsUrl(rawUrl)
        if (safeUrl != null) {
            try {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(safeUrl)))
            } catch (_: ActivityNotFoundException) {
                scope.launch { snackbarHostState.showSnackbar("No web browser found on this device.") }
            }
        }
    }

    val openUpdateUrl: (String) -> Unit = { rawUrl ->
        val safeUrl = WebAppLinkStore.sanitizeExternalHttpsUrl(rawUrl)
        if (safeUrl != null) {
            try {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(safeUrl)))
            } catch (_: ActivityNotFoundException) {
                scope.launch { snackbarHostState.showSnackbar("No web browser found on this device.") }
            }
        } else {
            scope.launch { snackbarHostState.showSnackbar("Invalid update link configured.") }
        }
    }

    val startupNotifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            NotificationHelper.ensureChannels(context)
        }
    }
    var promptedNotifPermission by remember(sessionKey) { mutableStateOf(false) }

    LaunchedEffect(uiState) {
        val ready = uiState as? HouseholdUiState.Ready ?: return@LaunchedEffect
        if (
            !promptedNotifPermission &&
            ready.userProfile.notificationsEnabled &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !NotificationHelper.hasRuntimeNotificationPermission(context)
        ) {
            promptedNotifPermission = true
            startupNotifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    LaunchedEffect(Unit) {
        householdViewModel.snackbarEvents.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    val performExitSession = {
        if (session.isHomeowner) {
            signOutSafely(credentialManager = credentialManager, scope = scope)
        } else {
            roommateSessionStore.clear()
        }
    }

    when (val current = uiState) {
        HouseholdUiState.Loading -> {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    CircularProgressIndicator()
                    Text("Syncing household ledger...", style = MaterialTheme.typography.bodyMedium)
                }
            }
        }

        is HouseholdUiState.Error -> {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Text(
                        text = "Unable to sync ledger",
                        style = MaterialTheme.typography.titleLarge
                    )
                    Text(
                        text = current.message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(onClick = performExitSession) {
                        Text(if (session.isHomeowner) "Sign Out & Retry" else "Leave Room & Retry")
                    }
                }
            }
        }

        is HouseholdUiState.NeedsOnboarding -> {
            val emailLabel = (session as? ActiveSession.Homeowner)?.email.orEmpty()
                .ifBlank { current.userProfile?.email.orEmpty() }
            Scaffold(
                snackbarHost = { SnackbarHost(snackbarHostState) },
                contentWindowInsets = WindowInsets.safeDrawing
            ) { innerPadding ->
                Box(modifier = Modifier.padding(innerPadding)) {
                    HouseholdOnboardingScreen(
                        userName = current.userProfile?.displayName ?: session.displayName,
                        userEmail = emailLabel,
                        isBusy = isBusy,
                        onCreateHousehold = householdViewModel::createHousehold,
                        onJoinHousehold = householdViewModel::joinHousehold,
                        onSignOut = performExitSession
                    )
                }
            }
        }

        is HouseholdUiState.Ready -> {
            val navController = rememberNavController()
            val backStackEntry by navController.currentBackStackEntryAsState()
            val currentRoute = backStackEntry?.destination?.route ?: TopDestination.HOME.route

            val openAddExpenseWithCategory: (ExpenseCategory) -> Unit = { initialCategory ->
                addExpenseViewModel.resetForHousehold(
                    household = current.household,
                    currentMemberId = current.currentMemberId,
                    monthKey = current.selectedMonthKey,
                    isHomeowner = current.isHomeowner,
                    recurringBills = current.recurringBills,
                    existingExpenses = current.allExpenses,
                    initialCategory = initialCategory
                )
                showAddExpenseSheet = true
            }
            val openAddExpense = { openAddExpenseWithCategory(ExpenseCategory.FOOD_GROCERIES) }
            val openCombinedRentElectricity = { openAddExpenseWithCategory(ExpenseCategory.HOUSE_RENT) }

            val navigateTab: (TopDestination) -> Unit = { dest ->
                navController.navigate(dest.route) {
                    popUpTo(navController.graph.findStartDestination().id) {
                        saveState = true
                    }
                    launchSingleTop = true
                    restoreState = true
                }
            }

            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val useNavRail = maxWidth >= 600.dp

                Row(modifier = Modifier.fillMaxSize()) {
                    if (useNavRail) {
                        NavigationRail(
                            modifier = Modifier.fillMaxHeight(),
                            containerColor = MaterialTheme.colorScheme.surface
                        ) {
                            TopDestination.entries.forEach { dest ->
                                val selected = currentRoute == dest.route
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = { navigateTab(dest) },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                            contentDescription = dest.label
                                        )
                                    },
                                    label = { Text(dest.label) },
                                    colors = NavigationRailItemDefaults.colors(
                                        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                        selectedIconColor = MaterialTheme.colorScheme.primary,
                                        selectedTextColor = MaterialTheme.colorScheme.primary,
                                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                )
                            }
                        }
                    }

                    Scaffold(
                        modifier = Modifier.weight(1f),
                        containerColor = MaterialTheme.colorScheme.background,
                        snackbarHost = { SnackbarHost(snackbarHostState) },
                        contentWindowInsets = WindowInsets.safeDrawing,
                        bottomBar = {
                            if (!useNavRail) {
                                Column {
                                    HorizontalDivider(
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                                    )
                                    NavigationBar(
                                        containerColor = MaterialTheme.colorScheme.surface,
                                        tonalElevation = 0.dp,
                                        windowInsets = WindowInsets.navigationBars
                                    ) {
                                        TopDestination.entries.forEach { dest ->
                                            val selected = currentRoute == dest.route
                                            NavigationBarItem(
                                                selected = selected,
                                                onClick = { navigateTab(dest) },
                                                icon = {
                                                    Icon(
                                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                                        contentDescription = dest.label
                                                    )
                                                },
                                                label = { Text(dest.label) },
                                                colors = NavigationBarItemDefaults.colors(
                                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                                    selectedIconColor = MaterialTheme.colorScheme.primary,
                                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                                ),
                                                modifier = Modifier.testTag("nav_${dest.route}")
                                            )
                                        }
                                    }
                                }
                            }
                        },
                        floatingActionButton = {
                            if (currentRoute == TopDestination.HOME.route || currentRoute == TopDestination.HISTORY.route) {
                                ExtendedFloatingActionButton(
                                    onClick = openAddExpense,
                                    shape = RoundedCornerShape(999.dp),
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary,
                                    elevation = FloatingActionButtonDefaults.elevation(
                                        defaultElevation = 6.dp,
                                        pressedElevation = 10.dp
                                    ),
                                    icon = { Icon(Icons.Rounded.Add, contentDescription = null) },
                                    text = { Text("Add Expense") },
                                    modifier = Modifier.testTag("fab_add_expense")
                                )
                            }
                        }
                    ) { innerPadding ->
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(innerPadding),
                            contentAlignment = Alignment.TopCenter
                        ) {
                            NavHost(
                                navController = navController,
                                startDestination = TopDestination.HOME.route,
                                enterTransition = { fadeIn(animationSpec = tween(220)) },
                                exitTransition = { fadeOut(animationSpec = tween(180)) },
                                popEnterTransition = { fadeIn(animationSpec = tween(220)) },
                                popExitTransition = { fadeOut(animationSpec = tween(180)) },
                                modifier = Modifier
                                    .widthIn(max = 840.dp)
                                    .fillMaxWidth()
                            ) {
                                composable(TopDestination.HOME.route) {
                                    HomeScreen(
                                        state = current,
                                        receiptViewerState = receiptViewerState,
                                        onPreviousMonth = householdViewModel::selectPreviousMonth,
                                        onNextMonth = householdViewModel::selectNextMonth,
                                        onSelectMonth = householdViewModel::selectMonth,
                                        onShareMonthlySheet = {
                                            val text = householdViewModel.buildShareSheetText()
                                            if (!text.isNullOrBlank()) {
                                                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                                    type = "text/plain"
                                                    putExtra(Intent.EXTRA_TEXT, text)
                                                }
                                                context.startActivity(Intent.createChooser(sendIntent, "Share Monthly Sheet"))
                                            }
                                        },
                                        onOpenSettings = { showSettingsSheet = true },
                                        onEditLastMonthBalances = { showLastMonthBalancesDialog = true },
                                        onInspectExpense = householdViewModel::loadReceiptForExpense,
                                        onDismissExpenseDetail = householdViewModel::clearReceiptViewer,
                                        onDeleteExpense = householdViewModel::deleteExpense,
                                        onRecordSettlement = householdViewModel::recordSettlement,
                                        onSendNudge = householdViewModel::sendPaymentNudge,
                                        onAcknowledgeNudge = householdViewModel::acknowledgeNudge,
                                        onOpenAddExpense = openAddExpense
                                    )
                                }
                                composable(TopDestination.HISTORY.route) {
                                    HistoryScreen(
                                        state = current,
                                        receiptViewerState = receiptViewerState,
                                        onInspectExpense = householdViewModel::loadReceiptForExpense,
                                        onDismissExpenseDetail = householdViewModel::clearReceiptViewer,
                                        onDeleteExpense = householdViewModel::deleteExpense,
                                        onDeleteSettlement = householdViewModel::deleteSettlement
                                    )
                                }
                                composable(TopDestination.BILLS.route) {
                                    BillsScreen(
                                        state = current,
                                        onSaveRecurringBill = householdViewModel::saveRecurringBill,
                                        onUpdateRecurringBill = householdViewModel::updateRecurringBill,
                                        onRestoreDefaultBills = householdViewModel::restoreDefaultFixedBills,
                                        onToggleBill = householdViewModel::toggleRecurringBill,
                                        onDeleteBill = householdViewModel::deleteRecurringBill,
                                        onPostBillNow = householdViewModel::postRecurringBillNow,
                                        onLogCombinedRentElectricity = openCombinedRentElectricity
                                    )
                                }
                                composable(TopDestination.ROOM.route) {
                                    val webInviteUrl = WebAppLinkStore.buildInviteUrl(current.household.inviteCode)
                                    RoomScreen(
                                        state = current,
                                        webInviteUrl = webInviteUrl,
                                        onUpdateHouseholdSettings = householdViewModel::updateHouseholdSettings,
                                        onAddRoommate = householdViewModel::addRoommate,
                                        onUpdateRoommate = householdViewModel::updateRoommate,
                                        onKickRoommate = householdViewModel::kickRoommate,
                                        onToggleNotifications = householdViewModel::setNotificationsEnabled,
                                        onShareInviteCode = { code ->
                                            val directLink = WebAppLinkStore.buildInviteUrl(code)
                                            val shareText = "Join our ${current.household.name} expense ledger on RoomLedger! Sign in with Google (Gmail) or Email and enter Homeowner Code: $code.\n\nOn iPhone or Desktop? Open the Web App directly:\n$directLink"
                                            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                                type = "text/plain"
                                                putExtra(Intent.EXTRA_TEXT, shareText)
                                            }
                                            context.startActivity(Intent.createChooser(sendIntent, "Share Homeowner Code & Web Link"))
                                        },
                                        onCopiedCode = {
                                            scope.launch {
                                                snackbarHostState.showSnackbar("Homeowner code copied!")
                                            }
                                        },
                                        onCopiedWebLink = {
                                            scope.launch {
                                                snackbarHostState.showSnackbar("Web App invite link copied!")
                                            }
                                        },
                                        onOpenWebApp = openWebAppUrl,
                                        onSendPasswordReset = {
                                            val email = current.userProfile.email
                                            sendPasswordReset(
                                                email = email,
                                                onSent = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } },
                                                onError = { err -> scope.launch { snackbarHostState.showSnackbar(err) } },
                                                scope = scope
                                            )
                                        },
                                        onExitSession = performExitSession,
                                        onLeaveHousePermanently = householdViewModel::leaveOrDeleteHouseholdPermanently,
                                        onShowMessage = { msg ->
                                            scope.launch { snackbarHostState.showSnackbar(msg) }
                                        },
                                        onCheckForUpdates = {
                                            val cfg = current.appUpdateConfig
                                            if (cfg != null && cfg.latestVersionCode > BuildConfig.VERSION_CODE) {
                                                dismissedUpdateVersionCode = null
                                                forceShowUpdateDialog = true
                                            } else {
                                                scope.launch {
                                                    snackbarHostState.showSnackbar(
                                                        "You're on the latest version (v${BuildConfig.VERSION_NAME})."
                                                    )
                                                }
                                            }
                                        },
                                        onPublishAppUpdate = { code, name, minCode, notes, url ->
                                            householdViewModel.publishAppUpdate(
                                                latestVersionCode = code,
                                                latestVersionName = name,
                                                minRequiredVersionCode = minCode,
                                                releaseNotes = notes,
                                                updateUrl = url
                                            )
                                        },
                                        onClearAppUpdate = householdViewModel::clearAppUpdate
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (showAddExpenseSheet) {
                val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
                ModalBottomSheet(
                    onDismissRequest = { showAddExpenseSheet = false },
                    sheetState = sheetState,
                    shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                    containerColor = MaterialTheme.colorScheme.surface
                ) {
                    AddExpenseSheetContent(
                        household = current.household,
                        viewModel = addExpenseViewModel,
                        onSaved = { message ->
                            showAddExpenseSheet = false
                            scope.launch {
                                snackbarHostState.showSnackbar(message)
                            }
                        },
                        onCancel = { showAddExpenseSheet = false }
                    )
                }
            }

            if (showSettingsSheet) {
                val settingsSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
                ModalBottomSheet(
                    onDismissRequest = { showSettingsSheet = false },
                    sheetState = settingsSheetState,
                    shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                    containerColor = MaterialTheme.colorScheme.surface
                ) {
                    SettingsSheetContent(
                        state = current,
                        themeMode = themeMode,
                        onChangeThemeMode = onChangeThemeMode,
                        webInviteUrl = WebAppLinkStore.buildInviteUrl(current.household.inviteCode),
                        onCopyWebLink = {
                            scope.launch { snackbarHostState.showSnackbar("Web App invite link copied!") }
                        },
                        onOpenWebApp = openWebAppUrl,
                        onUpdateHouseholdSettings = householdViewModel::updateHouseholdSettings,
                        onUpdateRentElectricityRule = householdViewModel::updateRentElectricityRule,
                        onLogCombinedRentElectricity = {
                            showSettingsSheet = false
                            openCombinedRentElectricity()
                        },
                        onAddFixedBill = {
                            showSettingsSheet = false
                            showAddFixedBillFromSettings = true
                        },
                        onEditBill = { bill ->
                            showSettingsSheet = false
                            editingBillFromSettings = bill
                        },
                        onUpdateFixedBillsAutoPostDay = householdViewModel::updateFixedBillsAutoPostDay,
                        onRestoreDefaultBills = householdViewModel::restoreDefaultFixedBills,
                        onEditLastMonthBalances = {
                            showSettingsSheet = false
                            showLastMonthBalancesDialog = true
                        },
                        onOpenBillsTab = {
                            showSettingsSheet = false
                            navigateTab(TopDestination.BILLS)
                        },
                        onOpenRoomTab = {
                            showSettingsSheet = false
                            navigateTab(TopDestination.ROOM)
                        },
                        onToggleNotifications = householdViewModel::setNotificationsEnabled,
                        onSendPasswordReset = {
                            val email = current.userProfile.email
                            sendPasswordReset(
                                email = email,
                                onSent = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } },
                                onError = { err -> scope.launch { snackbarHostState.showSnackbar(err) } },
                                scope = scope
                            )
                        },
                        onExitSession = {
                            showSettingsSheet = false
                            performExitSession()
                        },
                        onLeaveHousePermanently = {
                            showSettingsSheet = false
                            householdViewModel.leaveOrDeleteHouseholdPermanently()
                        }
                    )
                }
            }

            if (showAddFixedBillFromSettings) {
                val addBillSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
                ModalBottomSheet(
                    onDismissRequest = { showAddFixedBillFromSettings = false },
                    sheetState = addBillSheetState,
                    shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                    containerColor = MaterialTheme.colorScheme.surface
                ) {
                    RecurringBillEditorSheet(
                        household = current.household,
                        defaultPayerId = current.currentMemberId,
                        existingBill = null,
                        onSave = { title, cat, cents, freq, day, payer, splitType, splits, autoPost ->
                            householdViewModel.saveRecurringBill(
                                title = title,
                                category = cat,
                                amountCents = cents,
                                frequency = freq,
                                dueDayOfMonth = day,
                                paidByMemberId = payer,
                                splitType = splitType,
                                splits = splits,
                                autoPost = autoPost
                            )
                            showAddFixedBillFromSettings = false
                        }
                    )
                }
            }

            editingBillFromSettings?.let { bill ->
                val billSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
                ModalBottomSheet(
                    onDismissRequest = { editingBillFromSettings = null },
                    sheetState = billSheetState,
                    shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                    containerColor = MaterialTheme.colorScheme.surface
                ) {
                    RecurringBillEditorSheet(
                        household = current.household,
                        defaultPayerId = bill.paidByMemberId,
                        existingBill = bill,
                        onSave = { title, cat, cents, freq, day, payer, splitType, splits, autoPost ->
                            householdViewModel.updateRecurringBill(
                                billId = bill.id,
                                title = title,
                                category = cat,
                                amountCents = cents,
                                frequency = freq,
                                dueDayOfMonth = day,
                                paidByMemberId = payer,
                                splitType = splitType,
                                splits = splits,
                                autoPost = autoPost
                            )
                            editingBillFromSettings = null
                        }
                    )
                }
            }

            if (showLastMonthBalancesDialog) {
                LastMonthBalancesDialog(
                    household = current.household,
                    onDismiss = { showLastMonthBalancesDialog = false },
                    onSave = { updatedMap ->
                        householdViewModel.updateAllOpeningBalances(updatedMap)
                        showLastMonthBalancesDialog = false
                    }
                )
            }

            val updateConfig = current.appUpdateConfig
            val hasNewerUpdate = updateConfig != null && updateConfig.latestVersionCode > BuildConfig.VERSION_CODE
            val isMandatoryUpdate = updateConfig != null && BuildConfig.VERSION_CODE < updateConfig.minRequiredVersionCode
            val shouldShowUpdatePopup = updateConfig != null && (
                forceShowUpdateDialog ||
                    (hasNewerUpdate && (isMandatoryUpdate || dismissedUpdateVersionCode != updateConfig.latestVersionCode))
                )
            if (shouldShowUpdatePopup && updateConfig != null) {
                AppUpdateDialog(
                    config = updateConfig,
                    currentVersionCode = BuildConfig.VERSION_CODE,
                    currentVersionName = BuildConfig.VERSION_NAME,
                    onUpdateNow = { url ->
                        forceShowUpdateDialog = false
                        openUpdateUrl(url)
                    },
                    onDismissLater = {
                        forceShowUpdateDialog = false
                        dismissedUpdateVersionCode = updateConfig.latestVersionCode
                    }
                )
            }
        }
    }
}
