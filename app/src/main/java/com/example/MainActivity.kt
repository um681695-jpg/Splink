package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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
import com.example.ads.AdMobManager
import com.example.auth.signOutUser
import com.example.data.local.PortalConfigStore
import com.example.data.model.AdminAccess
import com.example.data.model.ShortLink
import com.example.data.model.UiState
import com.example.data.repository.EarnRepository
import com.example.data.repository.SpLinkRepository
import com.example.links.DeferredLinkManager
import com.example.ui.screens.AdSettingsScreen
import com.example.ui.screens.AdminPanelScreen
import com.example.ui.screens.CreateEditLinkSheet
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.EarnScreen
import com.example.ui.screens.GuestHomeScreen
import com.example.ui.screens.HistoryScreen
import com.example.ui.screens.OpenLinkScreen
import com.example.ui.screens.PendingLinkDraft
import com.example.ui.screens.VerifyLinkScreen
import com.example.ui.screens.openExternalUrl
import com.example.ui.theme.SpLinkTheme
import com.example.ui.theme.StudioNavyHeader
import com.example.ui.theme.StudioRoyalBlue
import com.example.ui.viewmodel.EarnAndAdminViewModel
import com.example.ui.viewmodel.SpLinkViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.launch

object Routes {
    const val DASHBOARD = "dashboard"
    const val OPEN_LINK = "open_link"
    const val EARN = "earn"
    const val HISTORY = "history"
    const val SETTINGS = "settings"
    const val VERIFY = "verify"
    const val ADMIN = "admin"
}

private data class NavTab(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
)

private val MAIN_TABS = listOf(
    NavTab(Routes.DASHBOARD, R.string.nav_dashboard, Icons.Filled.Link, Icons.Outlined.Link),
    NavTab(Routes.OPEN_LINK, R.string.nav_open_link, Icons.Filled.LockOpen, Icons.Outlined.LockOpen),
    NavTab(Routes.EARN, R.string.nav_earn, Icons.Filled.AccountBalanceWallet, Icons.Outlined.AccountBalanceWallet),
    NavTab(Routes.HISTORY, R.string.nav_history, Icons.Filled.History, Icons.Outlined.History),
    NavTab(Routes.SETTINGS, R.string.nav_settings, Icons.Filled.Settings, Icons.Outlined.Settings)
)

class MainActivity : ComponentActivity() {
    private var pendingDeepLinkInput by mutableStateOf<String?>(null)
    private lateinit var adMobManager: AdMobManager
    private lateinit var portalConfigStore: PortalConfigStore
    private lateinit var deferredLinkManager: DeferredLinkManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        portalConfigStore = PortalConfigStore(this)
        deferredLinkManager = DeferredLinkManager(this, portalConfigStore)
        adMobManager = AdMobManager(this).also { it.initializeAndPreload(this) }
        pendingDeepLinkInput = extractDeepLinkInput(intent)

        if (pendingDeepLinkInput.isNullOrBlank()) {
            deferredLinkManager.checkPlayInstallReferrerOnce { token ->
                if (pendingDeepLinkInput.isNullOrBlank()) {
                    pendingDeepLinkInput = token
                }
            }
        }

        setContent {
            SpLinkTheme {
                AppRoot(
                    adMobManager = adMobManager,
                    portalConfigStore = portalConfigStore,
                    pendingInput = pendingDeepLinkInput,
                    onConsumePendingInput = { pendingDeepLinkInput = null }
                )
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && pendingDeepLinkInput.isNullOrBlank()) {
            deferredLinkManager.checkClipboardForPendingLink { token ->
                if (pendingDeepLinkInput.isNullOrBlank()) {
                    pendingDeepLinkInput = token
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val extracted = extractDeepLinkInput(intent)
        if (!extracted.isNullOrBlank()) {
            pendingDeepLinkInput = extracted
        }
    }

    private fun extractDeepLinkInput(intent: Intent?): String? {
        val data = intent?.data ?: return null
        if (data.scheme.equals("splink", ignoreCase = true) &&
            data.host.equals("verify", ignoreCase = true)
        ) {
            val code = data.pathSegments?.firstOrNull()?.trim()
            if (!code.isNullOrBlank()) {
                return data.toString()
            }
        }
        return com.example.data.model.SpLinkCodec.extractEmbeddedLinkToken(data.toString())
    }
}

@Composable
private fun AppRoot(
    adMobManager: AdMobManager,
    portalConfigStore: PortalConfigStore,
    pendingInput: String?,
    onConsumePendingInput: () -> Unit
) {
    var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }
    var pendingLinkDraft by remember { mutableStateOf<PendingLinkDraft?>(null) }

    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose { Firebase.auth.removeAuthStateListener(listener) }
    }

    val user = currentUser
    if (user == null) {
        GuestHomeScreen(
            adMobManager = adMobManager,
            portalConfigStore = portalConfigStore,
            pendingInput = pendingInput,
            onConsumePendingInput = onConsumePendingInput,
            onAuthSuccess = { draft ->
                pendingLinkDraft = draft
                currentUser = Firebase.auth.currentUser
            }
        )
    } else {
        val uid = user.uid
        key(uid) {
            MainSpLinkApp(
                adMobManager = adMobManager,
                portalConfigStore = portalConfigStore,
                currentUser = user,
                pendingInput = pendingInput,
                onConsumePendingInput = onConsumePendingInput,
                pendingLinkDraft = pendingLinkDraft,
                onConsumePendingDraft = { pendingLinkDraft = null }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MainSpLinkApp(
    adMobManager: AdMobManager,
    portalConfigStore: PortalConfigStore,
    currentUser: FirebaseUser,
    pendingInput: String?,
    onConsumePendingInput: () -> Unit,
    pendingLinkDraft: PendingLinkDraft?,
    onConsumePendingDraft: () -> Unit
) {
    val uid = currentUser.uid
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val viewModel: SpLinkViewModel = viewModel(
        key = uid,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val databaseId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                SpLinkViewModel(
                    repository = SpLinkRepository(db),
                    adMobManager = adMobManager,
                    currentUserId = uid
                )
            }
        }
    )

    val earnViewModel: EarnAndAdminViewModel = viewModel(
        key = "earn_$uid",
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val databaseId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                EarnAndAdminViewModel(
                    repository = EarnRepository(db),
                    currentUserId = uid,
                    currentUserEmail = currentUser.email.orEmpty(),
                    currentUserName = currentUser.displayName.orEmpty()
                )
            }
        }
    )

    val isAdmin = AdminAccess.isAdminEmail(currentUser.email)

    val linksState by viewModel.myLinksState.collectAsStateWithLifecycle()
    val historyState by viewModel.historyState.collectAsStateWithLifecycle()
    val verifyState by viewModel.verifyState.collectAsStateWithLifecycle()
    val isMutatingLink by viewModel.isMutatingLink.collectAsStateWithLifecycle()
    val mutationError by viewModel.mutationError.collectAsStateWithLifecycle()
    val rewardedStatus by viewModel.rewardedAdStatus.collectAsStateWithLifecycle()
    val interstitialStatus by viewModel.interstitialAdStatus.collectAsStateWithLifecycle()
    val portalConfig by portalConfigStore.config.collectAsStateWithLifecycle()

    val walletState by earnViewModel.walletState.collectAsStateWithLifecycle()
    val earnConfig by earnViewModel.earnConfigState.collectAsStateWithLifecycle()
    val myWithdrawalsState by earnViewModel.myWithdrawalsState.collectAsStateWithLifecycle()
    val isEarnBusy by earnViewModel.isBusy.collectAsStateWithLifecycle()

    val adminWithdrawalsState by earnViewModel.adminWithdrawalsState.collectAsStateWithLifecycle()
    val adminUsersState by earnViewModel.adminUsersState.collectAsStateWithLifecycle()
    val adminLinksState by earnViewModel.adminLinksState.collectAsStateWithLifecycle()

    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: Routes.DASHBOARD

    val snackbarHostState = remember { SnackbarHostState() }
    var showCreateEditSheet by remember { mutableStateOf(false) }
    var editingLink by remember { mutableStateOf<ShortLink?>(null) }
    var prefillDraft by remember { mutableStateOf<PendingLinkDraft?>(null) }

    fun showMessage(msg: String) {
        scope.launch {
            snackbarHostState.showSnackbar(msg)
        }
    }

    LaunchedEffect(linksState, walletState, earnConfig) {
        val links = (linksState as? UiState.Success)?.data ?: return@LaunchedEffect
        val totalPaidViews = links.sumOf { it.unlockCount }
        val totalClicks = links.sumOf { maxOf(it.clickCount, it.unlockCount) }
        earnViewModel.syncCpmEarnings(totalPaidViews, totalClicks)
    }

    fun navigateToVerify(codeOrUri: String) {
        viewModel.loadAndStartVerification(codeOrUri)
        if (currentRoute != Routes.VERIFY) {
            navController.navigate(Routes.VERIFY)
        }
    }

    fun navigateToVerify(link: ShortLink) {
        viewModel.startVerificationByLink(link)
        if (currentRoute != Routes.VERIFY) {
            navController.navigate(Routes.VERIFY)
        }
    }

    LaunchedEffect(pendingInput) {
        if (!pendingInput.isNullOrBlank()) {
            val raw = pendingInput
            onConsumePendingInput()
            navigateToVerify(raw)
        }
    }

    LaunchedEffect(pendingLinkDraft) {
        val draft = pendingLinkDraft ?: return@LaunchedEffect
        onConsumePendingDraft()
        val normalizedUrl = SpLinkRepository.normalizeUrl(draft.targetUrl)
        if (SpLinkRepository.isValidHttpUrl(normalizedUrl)) {
            viewModel.createShortLink(
                title = draft.title,
                targetUrl = normalizedUrl,
                customCode = draft.customCode.ifBlank { null }
            ) { created ->
                prefillDraft = null
                showCreateEditSheet = false
                showMessage("Created cloud SP Link: ${created.shortCode}")
            }
        } else {
            prefillDraft = draft
            editingLink = null
            viewModel.clearMutationError()
            showCreateEditSheet = true
        }
    }

    val isUserBlocked = (walletState as? UiState.Success)?.data?.blocked == true && !isAdmin
    val isVerifyScreen = currentRoute == Routes.VERIFY
    val isAdminScreen = currentRoute == Routes.ADMIN && isAdmin

    if (isUserBlocked) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets.safeDrawing
        ) { pad ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(pad)
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Card(
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = CircleShape,
                            modifier = Modifier.size(58.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Filled.Block,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(30.dp)
                                )
                            }
                        }
                        Text(
                            text = "Account Suspended",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "This account (${currentUser.email.orEmpty()}) has been suspended by the administrator. Link creation and payouts are disabled.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                        Button(
                            onClick = {
                                signOutUser(
                                    credentialManager = credentialManager,
                                    scope = scope
                                )
                            },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                        ) {
                            Text("Sign Out", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    } else if (isVerifyScreen) {
        VerifyLinkScreen(
            state = verifyState,
            rewardedAdStatus = rewardedStatus,
            interstitialAdStatus = interstitialStatus,
            onBack = {
                viewModel.resetVerifySession()
                navController.popBackStack()
            },
            onVerifyStepClick = {
                viewModel.onVerifyCurrentStepClicked(context)
            },
            onGetLinkClick = {
                viewModel.recordGetLinkUnlock { destinationUrl ->
                    openExternalUrl(context, destinationUrl, ::showMessage)
                }
            },
            onShowMessage = ::showMessage,
            adMobManager = adMobManager
        )
    } else if (isAdminScreen) {
        AdminPanelScreen(
            adminEmail = currentUser.email,
            withdrawalsState = adminWithdrawalsState,
            usersState = adminUsersState,
            linksState = adminLinksState,
            earnConfig = earnConfig,
            portalConfig = portalConfig,
            isBusy = isEarnBusy,
            onBack = { navController.popBackStack() },
            onProcessWithdrawal = { req, status, note ->
                earnViewModel.adminProcessWithdrawal(req, status, note, ::showMessage)
            },
            onSaveEarnConfig = { updatedCfg ->
                earnViewModel.saveAdminEarnConfig(updatedCfg, ::showMessage)
            },
            onSetUserBlocked = { wallet, blocked ->
                earnViewModel.adminSetUserBlocked(wallet.userId.ifBlank { wallet.id }, blocked, ::showMessage)
            },
            onSetUserCustomCpm = { wallet, customCpmCents ->
                earnViewModel.adminSetUserCustomCpm(wallet.userId.ifBlank { wallet.id }, customCpmCents, ::showMessage)
            },
            onSavePortalConfig = { webUrl, apkUrl ->
                portalConfigStore.saveConfig(webUrl, apkUrl)
                showMessage("Web Gate & APK download settings saved")
            },
            onExportLandingHtml = {
                portalConfigStore.shareLandingHtmlPage(context, ::showMessage)
            },
            onToggleLink = { link ->
                earnViewModel.adminToggleLink(link, ::showMessage)
            },
            onDeleteLink = { code ->
                earnViewModel.adminDeleteLink(code, ::showMessage)
            },
            onShowMessage = ::showMessage
        )
    } else {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useNavRail = maxWidth >= 700.dp

            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                contentWindowInsets = WindowInsets.safeDrawing,
                snackbarHost = { SnackbarHost(snackbarHostState) },
                topBar = {
                    TopAppBar(
                        title = {
                            Row(
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Surface(
                                    color = StudioRoyalBlue,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Box(
                                            modifier = Modifier
                                                .size(12.dp)
                                                .rotate(45f)
                                        ) {
                                            Surface(
                                                color = Color.White,
                                                shape = RoundedCornerShape(2.dp),
                                                modifier = Modifier.fillMaxSize()
                                            ) {}
                                        }
                                    }
                                }
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = stringResource(R.string.app_name),
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = Color.White
                                )
                            }
                        },
                        actions = {
                            if (isAdmin) {
                                OutlinedButton(
                                    onClick = { navController.navigate(Routes.ADMIN) },
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        contentColor = Color.White
                                    ),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                    modifier = Modifier
                                        .padding(end = 6.dp)
                                        .height(48.dp)
                                        .testTag("top_admin_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.AdminPanelSettings,
                                        contentDescription = "Admin Panel",
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = "Admin",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                            Button(
                                onClick = {
                                    editingLink = null
                                    viewModel.clearMutationError()
                                    showCreateEditSheet = true
                                },
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = StudioRoyalBlue,
                                    contentColor = Color.White
                                ),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                modifier = Modifier
                                    .padding(end = 10.dp)
                                    .height(48.dp)
                                    .testTag("top_create_link_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Add,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Create Link",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = StudioNavyHeader,
                            titleContentColor = Color.White
                        )
                    )
                },
                floatingActionButton = {
                    if (currentRoute == Routes.DASHBOARD) {
                        FloatingActionButton(
                            onClick = {
                                editingLink = null
                                viewModel.clearMutationError()
                                showCreateEditSheet = true
                            },
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.testTag("fab_create_link")
                        ) {
                            Icon(Icons.Filled.Add, contentDescription = "Create SP Link")
                        }
                    }
                },
                bottomBar = {
                    if (!useNavRail) {
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surface
                        ) {
                            MAIN_TABS.forEach { tab ->
                                val selected = currentRoute == tab.route
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = {
                                        navController.navigate(tab.route) {
                                            popUpTo(navController.graph.findStartDestination().id) {
                                                saveState = true
                                            }
                                            launchSingleTop = true
                                            restoreState = true
                                        }
                                    },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                            contentDescription = stringResource(tab.labelRes)
                                        )
                                    },
                                    label = { Text(stringResource(tab.labelRes)) }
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
                            containerColor = MaterialTheme.colorScheme.surface,
                            modifier = Modifier.fillMaxHeight()
                        ) {
                            MAIN_TABS.forEach { tab ->
                                val selected = currentRoute == tab.route
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = {
                                        navController.navigate(tab.route) {
                                            popUpTo(navController.graph.findStartDestination().id) {
                                                saveState = true
                                            }
                                            launchSingleTop = true
                                            restoreState = true
                                        }
                                    },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                            contentDescription = stringResource(tab.labelRes)
                                        )
                                    },
                                    label = { Text(stringResource(tab.labelRes)) }
                                )
                            }
                        }
                    }

                    NavHost(
                        navController = navController,
                        startDestination = Routes.DASHBOARD,
                        modifier = Modifier.weight(1f)
                    ) {
                        composable(Routes.DASHBOARD) {
                            DashboardScreen(
                                linksState = linksState,
                                walletState = walletState,
                                portalConfig = portalConfig,
                                earnConfig = earnConfig,
                                userDisplayName = currentUser.displayName ?: currentUser.email,
                                isAdmin = isAdmin,
                                isMutatingLink = isMutatingLink,
                                mutationError = mutationError,
                                onOpenAdminPanel = {
                                    if (isAdmin) {
                                        navController.navigate(Routes.ADMIN)
                                    }
                                },
                                onCreateInlineLink = { title, url, customCode, onClear ->
                                    viewModel.createShortLink(title, url, customCode) { created ->
                                        onClear()
                                        showMessage("Created SafeLink: ${created.shortCode}")
                                    }
                                },
                                onClearMutationError = { viewModel.clearMutationError() },
                                onMarkLocallyCopied = { portalConfigStore.markLocallyCopiedOrShared(it) },
                                onCreateClick = {
                                    editingLink = null
                                    viewModel.clearMutationError()
                                    showCreateEditSheet = true
                                },
                                onEditClick = { link ->
                                    editingLink = link
                                    viewModel.clearMutationError()
                                    showCreateEditSheet = true
                                },
                                onToggleActive = { link ->
                                    viewModel.toggleLinkActive(link, ::showMessage)
                                },
                                onDeleteLink = { link ->
                                    viewModel.deleteShortLink(link.shortCode, ::showMessage)
                                },
                                onVerifyAndOpen = { link ->
                                    navigateToVerify(link)
                                },
                                onShowMessage = ::showMessage
                            )
                        }

                        composable(Routes.OPEN_LINK) {
                            OpenLinkScreen(
                                linksState = linksState,
                                onOpenCode = { code -> navigateToVerify(code) },
                                onOpenLink = { link -> navigateToVerify(link) },
                                adMobManager = adMobManager
                            )
                        }

                        composable(Routes.EARN) {
                            val myLinks = (linksState as? UiState.Success)?.data.orEmpty()
                            EarnScreen(
                                walletState = walletState,
                                earnConfig = earnConfig,
                                myLinks = myLinks,
                                withdrawalsState = myWithdrawalsState,
                                isSubmittingWithdrawal = isEarnBusy,
                                onSubmitWithdrawal = { amountMicros, method, account, onClear ->
                                    earnViewModel.submitWithdrawal(
                                        amountMicros = amountMicros,
                                        method = method,
                                        payoutAccount = account,
                                        onSuccess = {
                                            onClear()
                                            showMessage("Withdrawal request submitted!")
                                        },
                                        onError = ::showMessage
                                    )
                                },
                                adMobManager = adMobManager
                            )
                        }

                        composable(Routes.HISTORY) {
                            HistoryScreen(
                                historyState = historyState,
                                onShowMessage = ::showMessage
                            )
                        }

                        composable(Routes.SETTINGS) {
                            AdSettingsScreen(
                                userEmail = currentUser.email,
                                userDisplayName = currentUser.displayName,
                                onSignOut = {
                                    signOutUser(
                                        credentialManager = credentialManager,
                                        scope = scope
                                    )
                                },
                                isAdmin = isAdmin,
                                onOpenAdminPanel = {
                                    if (isAdmin) {
                                        navController.navigate(Routes.ADMIN)
                                    }
                                }
                            )
                        }

                        composable(Routes.VERIFY) {}
                        composable(Routes.ADMIN) {}
                    }
                }
            }
        }
    }

    if (showCreateEditSheet) {
        CreateEditLinkSheet(
            editingLink = editingLink,
            isSaving = isMutatingLink,
            errorMessage = mutationError,
            onDismiss = {
                showCreateEditSheet = false
                editingLink = null
                prefillDraft = null
                viewModel.clearMutationError()
            },
            onCreate = { title, url, customCode ->
                viewModel.createShortLink(title, url, customCode) { created ->
                    showCreateEditSheet = false
                    editingLink = null
                    prefillDraft = null
                    showMessage("Created SP Link: ${created.shortCode}")
                }
            },
            onUpdate = { linkId, title, url, active ->
                viewModel.updateShortLink(linkId, title, url, active) {
                    showCreateEditSheet = false
                    editingLink = null
                    prefillDraft = null
                    showMessage("SP Link updated")
                }
            },
            initialTitle = prefillDraft?.title ?: "",
            initialTargetUrl = prefillDraft?.targetUrl ?: "",
            initialCustomCode = prefillDraft?.customCode ?: ""
        )
    }
}
