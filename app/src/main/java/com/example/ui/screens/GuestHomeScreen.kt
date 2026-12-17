package com.example.ui.screens

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.ads.AdMobBannerBar
import com.example.ads.AdMobManager
import com.example.auth.onGoogleSignInClicked
import com.example.data.local.GuestLinkStore
import com.example.data.local.PortalConfigStore
import com.example.data.model.ShortLink
import com.example.data.model.SpLinkCodec
import com.example.data.repository.SpLinkRepository
import com.example.ui.viewmodel.VerifySessionState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private class GuestVerifyController(
    private val adMobManager: AdMobManager,
    private val guestLinkStore: GuestLinkStore,
    private val scope: CoroutineScope
) {
    private val _state = MutableStateFlow(VerifySessionState())
    val state: StateFlow<VerifySessionState> = _state.asStateFlow()

    private var countdownJob: Job? = null
    private var fallbackJob: Job? = null

    fun start(link: ShortLink) {
        countdownJob?.cancel()
        fallbackJob?.cancel()
        adMobManager.initializeAndPreload()
        _state.value = VerifySessionState(
            isLoadingLink = false,
            link = link,
            totalSteps = link.verifySteps.toInt().coerceIn(1, 10),
            completedSteps = 0,
            stepCountdownSeconds = STEP_SECONDS
        )
        startStepCountdown()
    }

    private fun startStepCountdown() {
        countdownJob?.cancel()
        countdownJob = scope.launch {
            var remaining = STEP_SECONDS
            while (remaining > 0) {
                _state.update { it.copy(stepCountdownSeconds = remaining) }
                delay(1000L)
                remaining--
            }
            _state.update { it.copy(stepCountdownSeconds = 0) }
        }
    }

    fun onVerifyStepClicked(context: Context) {
        val current = _state.value
        if (!current.canTapVerifyNow) return

        _state.update {
            it.copy(
                isShowingAd = true,
                adNotice = "Loading AdMob video ad for Step ${current.currentStepNumber}/${current.totalSteps}..."
            )
        }

        adMobManager.showVerificationVideoAd(
            context = context,
            onStepVerifiedByAd = { advanceStep(watchedRealAd = true) },
            onAdDismissedBeforeReward = {
                _state.update {
                    it.copy(
                        isShowingAd = false,
                        adNotice = "Please watch the full video ad to complete Step ${it.currentStepNumber}/${it.totalSteps}."
                    )
                }
            },
            onAdUnavailable = { reason ->
                startFallbackTimer(reason)
            }
        )
    }

    private fun startFallbackTimer(reason: String) {
        fallbackJob?.cancel()
        fallbackJob = scope.launch {
            _state.update {
                it.copy(
                    isShowingAd = false,
                    adNotice = "AdMob video ad unavailable ($reason). Completing in-app safety timer..."
                )
            }
            for (sec in FALLBACK_SECONDS downTo 1) {
                _state.update { it.copy(fallbackTimerSeconds = sec) }
                delay(1000L)
            }
            _state.update { it.copy(fallbackTimerSeconds = 0) }
            advanceStep(watchedRealAd = false)
        }
    }

    private fun advanceStep(watchedRealAd: Boolean) {
        val prev = _state.value
        val nextCompleted = (prev.completedSteps + 1).coerceAtMost(prev.totalSteps)
        val nextAds = prev.adsWatchedCount + if (watchedRealAd) 1 else 0
        val allDone = nextCompleted >= prev.totalSteps

        _state.update {
            it.copy(
                completedSteps = nextCompleted,
                adsWatchedCount = nextAds,
                isShowingAd = false,
                adNotice = if (allDone) {
                    "All ${prev.totalSteps} verification steps completed! Tap Get Link below."
                } else {
                    "Step $nextCompleted/${prev.totalSteps} verified! Preparing next check..."
                }
            )
        }

        if (!allDone) {
            adMobManager.preloadRewardedVideo()
            adMobManager.preloadInterstitialVideo()
            startStepCountdown()
        }
    }

    fun unlockDestination(onReady: (String) -> Unit) {
        val current = _state.value
        val link = current.link ?: return
        if (!current.isAllVerified) return
        if (!current.unlockRecorded) {
            guestLinkStore.incrementUnlockCount(link.shortCode)
            _state.update { it.copy(unlockRecorded = true) }
        }
        onReady(link.targetUrl)
    }

    fun reset() {
        countdownJob?.cancel()
        fallbackJob?.cancel()
        _state.value = VerifySessionState()
    }

    companion object {
        private const val STEP_SECONDS = 3
        private const val FALLBACK_SECONDS = 5
    }
}

data class PendingLinkDraft(
    val title: String = "",
    val targetUrl: String = "",
    val customCode: String = ""
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GuestHomeScreen(
    adMobManager: AdMobManager,
    portalConfigStore: PortalConfigStore,
    pendingInput: String?,
    onConsumePendingInput: () -> Unit,
    onAuthSuccess: (PendingLinkDraft?) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    val guestStore = remember(context) { GuestLinkStore(context) }
    val portalConfig by portalConfigStore.config.collectAsStateWithLifecycle()
    LaunchedEffect(adMobManager) { adMobManager.initializeAndPreload(context) }
    val verifyController = remember(adMobManager, guestStore, scope) {
        GuestVerifyController(adMobManager, guestStore, scope)
    }

    DisposableEffect(verifyController) {
        onDispose { verifyController.reset() }
    }

    val guestLinks by guestStore.links.collectAsStateWithLifecycle()
    val verifyState by verifyController.state.collectAsStateWithLifecycle()
    val rewardedStatus by adMobManager.rewardedStatus.collectAsStateWithLifecycle()
    val interstitialStatus by adMobManager.interstitialStatus.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    var pasteInput by remember { mutableStateOf("") }
    var pasteError by remember { mutableStateOf<String?>(null) }
    var showCreateSheet by remember { mutableStateOf(false) }
    var showPortalSetupSheet by remember { mutableStateOf(false) }
    var createOpenSheetForSignIn by remember { mutableStateOf(false) }
    var isSigningIn by remember { mutableStateOf(false) }
    var authError by remember { mutableStateOf<String?>(null) }

    fun showMessage(msg: String) {
        scope.launch { snackbarHostState.showSnackbar(msg) }
    }

    fun tryOpenPastedLink(raw: String) {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) {
            pasteError = "Paste an SP Link or short code first."
            return
        }
        val decoded = SpLinkCodec.decodeShareableUri(trimmed)
        if (decoded != null) {
            pasteError = null
            verifyController.start(decoded)
            return
        }
        val code = SpLinkRepository.extractShortCode(trimmed)
        val localMatch = guestStore.findByCode(code)
        if (localMatch != null) {
            pasteError = null
            verifyController.start(localMatch)
            return
        }
        pasteError = if (SpLinkRepository.isValidShortCode(code)) {
            "Code '$code' wasn't found locally. Paste the full SP Link (splink://verify/...) or Sign in with Google to resolve cloud codes."
        } else {
            "Enter a valid SP Link (splink://verify/...) or 4-24 character code."
        }
    }

    LaunchedEffect(pendingInput) {
        if (!pendingInput.isNullOrBlank()) {
            val raw = pendingInput
            onConsumePendingInput()
            pasteInput = raw
            tryOpenPastedLink(raw)
        }
    }

    if (verifyState.link != null) {
        VerifyLinkScreen(
            state = verifyState,
            rewardedAdStatus = rewardedStatus,
            interstitialAdStatus = interstitialStatus,
            onBack = { verifyController.reset() },
            onVerifyStepClick = { verifyController.onVerifyStepClicked(context) },
            onGetLinkClick = {
                verifyController.unlockDestination { url ->
                    openExternalUrl(context, url, ::showMessage)
                }
            },
            onShowMessage = ::showMessage,
            adMobManager = adMobManager
        )
        return
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Filled.Shield,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .padding(end = 8.dp)
                                .size(22.dp)
                        )
                        Text(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.titleLarge
                        )
                    }
                },
                actions = {
                    FilledTonalButton(
                        onClick = {
                            authError = null
                            showCreateSheet = true
                        },
                        shape = RoundedCornerShape(12.dp),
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
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        },
        bottomBar = {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
            ) {
                AdMobBannerBar(
                    adMobManager = adMobManager,
                    modifier = Modifier.padding(vertical = 4.dp)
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
            LazyColumn(
                modifier = Modifier
                    .widthIn(max = 680.dp)
                    .fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                item(key = "guest_hero") {
                    Card(
                        shape = RoundedCornerShape(22.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(
                                1.dp,
                                MaterialTheme.colorScheme.outline.copy(alpha = 0.55f),
                                RoundedCornerShape(22.dp)
                            )
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(144.dp)
                        ) {
                            Image(
                                painter = painterResource(id = R.drawable.img_splink_hero_1797502486590),
                                contentDescription = "SP Link vault banner",
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(
                                        Brush.horizontalGradient(
                                            colors = listOf(
                                                MaterialTheme.colorScheme.background.copy(alpha = 0.95f),
                                                MaterialTheme.colorScheme.background.copy(alpha = 0.6f),
                                                Color.Transparent
                                            )
                                        )
                                    )
                            )
                            Column(
                                modifier = Modifier
                                    .align(Alignment.CenterStart)
                                    .padding(18.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Surface(
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    shape = CircleShape
                                ) {
                                    Text(
                                        text = "OPEN ACCESS • NO LOGIN REQUIRED",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                    )
                                }
                                Text(
                                    text = "Paste & Verify SP Link",
                                    style = MaterialTheme.typography.headlineSmall,
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                                Text(
                                    text = "Verify 4 in-app AdMob video steps and tap Get Link — or tap Create Link above.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.fillMaxWidth(0.82f)
                                )
                            }
                        }
                    }
                }

                item(key = "paste_verify_card") {
                    Card(
                        shape = RoundedCornerShape(22.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(
                                1.dp,
                                MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f),
                                RoundedCornerShape(22.dp)
                            )
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Surface(
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                    shape = CircleShape,
                                    modifier = Modifier.size(38.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Filled.LockOpen,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.secondary
                                        )
                                    }
                                }
                                Column {
                                    Text(
                                        text = "Paste Link to Verify",
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                    Text(
                                        text = "Paste any previously created SP Link or code",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }

                            OutlinedTextField(
                                value = pasteInput,
                                onValueChange = {
                                    pasteInput = it
                                    pasteError = null
                                },
                                label = { Text("Paste SP Link or Code") },
                                placeholder = { Text("splink://verify/sp7x9k2a?d=...") },
                                leadingIcon = { Icon(Icons.Filled.QrCode2, contentDescription = null) },
                                trailingIcon = {
                                    IconButton(
                                        onClick = {
                                            val clip = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                            val text = clip.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()
                                            if (!text.isNullOrBlank()) {
                                                pasteInput = text.trim()
                                                pasteError = null
                                            } else {
                                                showMessage("Clipboard is empty")
                                            }
                                        }
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.ContentPaste,
                                            contentDescription = "Paste from clipboard"
                                        )
                                    }
                                },
                                singleLine = true,
                                isError = pasteError != null,
                                supportingText = pasteError?.let { msg -> { Text(msg) } },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("guest_paste_link_input")
                            )

                            Button(
                                onClick = { tryOpenPastedLink(pasteInput) },
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(52.dp)
                                    .testTag("guest_verify_button")
                            ) {
                                Icon(Icons.Filled.Shield, contentDescription = null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Start 4-Step Verification",
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }

                if (guestLinks.isNotEmpty()) {
                    item(key = "guest_links_header") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Created on This Device (Guest)",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer,
                                shape = CircleShape
                            ) {
                                Text(
                                    text = "${guestLinks.size} links",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }

                    items(guestLinks, key = { "guest_${it.shortCode}" }) { link ->
                        GuestLinkCard(
                            link = link,
                            onVerify = { verifyController.start(link) },
                            onCopy = {
                                val shareUrl = SpLinkCodec.buildShareUrl(
                                    link = link,
                                    webPortalUrl = portalConfig.webPortalUrl,
                                    appDownloadUrl = portalConfig.appDownloadUrl
                                )
                                portalConfigStore.markLocallyCopiedOrShared(shareUrl)
                                copyToClipboard(context, "SP Link", shareUrl)
                                showMessage(
                                    if (portalConfig.hasWebPortal) "Copied Web Gate SP Link"
                                    else "Copied SP Link"
                                )
                            },
                            onShare = {
                                val shareText = SpLinkCodec.buildShareMessage(
                                    link = link,
                                    webPortalUrl = portalConfig.webPortalUrl,
                                    appDownloadUrl = portalConfig.appDownloadUrl
                                )
                                portalConfigStore.markLocallyCopiedOrShared(shareText)
                                val intent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_SUBJECT, "SP Link: ${link.title}")
                                    putExtra(Intent.EXTRA_TEXT, shareText)
                                }
                                context.startActivity(Intent.createChooser(intent, "Share SP Link"))
                            },
                            onDelete = {
                                guestStore.deleteGuestLink(link.shortCode)
                                showMessage("Removed local link")
                            }
                        )
                    }
                }

                item(key = "guest_portal_setup") {
                    Card(
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(
                                1.dp,
                                MaterialTheme.colorScheme.secondary.copy(alpha = 0.4f),
                                RoundedCornerShape(20.dp)
                            )
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = "Non-App Users? Download Gate",
                                    style = MaterialTheme.typography.titleSmall
                                )
                                Text(
                                    text = if (portalConfig.hasWebPortal) {
                                        "Web Gate active: links open a Download App page for users without SP Link."
                                    } else {
                                        "Set APK Download & Web Gate URL so recipients without the app can download & auto-verify."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            FilledTonalButton(
                                onClick = { showPortalSetupSheet = true },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("guest_portal_setup_button")
                            ) {
                                Text(if (portalConfig.hasWebPortal) "Edit Gate" else "Setup")
                            }
                        }
                    }
                }

                item(key = "cloud_signin_card") {
                    Card(
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(
                                1.dp,
                                MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
                                RoundedCornerShape(20.dp)
                            )
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.CloudDone,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Column {
                                    Text(
                                        text = "Optional: Sign in with Google",
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                    Text(
                                        text = "Sync created links across devices, track unlock stats, and view verification history.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }

                            if (authError != null) {
                                Text(
                                    text = authError!!,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }

                            OutlinedButton(
                                onClick = {
                                    authError = null
                                    isSigningIn = true
                                    onGoogleSignInClicked(
                                        context = context,
                                        credentialManager = credentialManager,
                                        onAuthSuccess = {
                                            isSigningIn = false
                                            onAuthSuccess(null)
                                        },
                                        onAuthError = { msg ->
                                            isSigningIn = false
                                            authError = msg
                                        },
                                        scope = scope,
                                        onAuthCancelled = { isSigningIn = false }
                                    )
                                },
                                enabled = !isSigningIn,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("guest_google_sign_in_button")
                            ) {
                                if (isSigningIn) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Signing in...")
                                } else {
                                    Text(
                                        text = stringResource(R.string.sign_in_google),
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreateSheet) {
        GuestCreateLinkSheet(
            isSigningIn = isSigningIn && createOpenSheetForSignIn,
            authError = if (createOpenSheetForSignIn) authError else null,
            onDismiss = {
                showCreateSheet = false
                createOpenSheetForSignIn = false
            },
            onCreateGuestLink = { title, url, customCode ->
                val result = guestStore.createGuestLink(title, url, customCode)
                result.fold(
                    onSuccess = { created ->
                        showCreateSheet = false
                        val shareUrl = SpLinkCodec.buildShareUrl(
                            link = created,
                            webPortalUrl = portalConfig.webPortalUrl,
                            appDownloadUrl = portalConfig.appDownloadUrl
                        )
                        pasteInput = created.shareableUri
                        portalConfigStore.markLocallyCopiedOrShared(shareUrl)
                        copyToClipboard(context, "SP Link", shareUrl)
                        showMessage("Created & copied SP Link (${created.shortCode})")
                    },
                    onFailure = { err ->
                        showMessage(err.message ?: "Could not create link")
                    }
                )
                result
            },
            onSignInAndCreateInCloud = { draft ->
                authError = null
                createOpenSheetForSignIn = true
                isSigningIn = true
                onGoogleSignInClicked(
                    context = context,
                    credentialManager = credentialManager,
                    onAuthSuccess = {
                        isSigningIn = false
                        createOpenSheetForSignIn = false
                        showCreateSheet = false
                        onAuthSuccess(draft)
                    },
                    onAuthError = { msg ->
                        isSigningIn = false
                        authError = msg
                    },
                    scope = scope,
                    onAuthCancelled = {
                        isSigningIn = false
                        createOpenSheetForSignIn = false
                    }
                )
            }
        )
    }

    if (showPortalSetupSheet) {
        PortalSetupBottomSheet(
            config = portalConfig,
            onDismiss = { showPortalSetupSheet = false },
            onSave = { webUrl, apkUrl ->
                portalConfigStore.saveConfig(webUrl, apkUrl)
                showMessage("Portal & APK download links saved")
            },
            onExportLandingHtml = {
                portalConfigStore.shareLandingHtmlPage(context, ::showMessage)
            }
        )
    }
}

@Composable
private fun GuestLinkCard(
    link: ShortLink,
    onVerify: () -> Unit,
    onCopy: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier
            .fillMaxWidth()
            .border(
                1.dp,
                MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
                RoundedCornerShape(18.dp)
            )
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Link,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = link.title,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = link.inAppUri,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.secondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                IconButton(onClick = onDelete) {
                    Icon(
                        imageVector = Icons.Filled.Delete,
                        contentDescription = "Delete link",
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilledTonalButton(
                    onClick = onCopy,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                ) {
                    Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Copy")
                }
                OutlinedButton(
                    onClick = onShare,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                ) {
                    Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Share")
                }
                Button(
                    onClick = onVerify,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1.2f)
                        .height(48.dp)
                ) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Verify", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GuestCreateLinkSheet(
    isSigningIn: Boolean,
    authError: String?,
    onDismiss: () -> Unit,
    onCreateGuestLink: (title: String, url: String, customCode: String?) -> Result<ShortLink>,
    onSignInAndCreateInCloud: (PendingLinkDraft) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var title by remember { mutableStateOf("") }
    var targetUrl by remember { mutableStateOf("") }
    var customCode by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Shield,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = "Create SP Link",
                    style = MaterialTheme.typography.headlineSmall
                )
            }

            Text(
                text = "Create directly without logging in, or sign in with Google to sync your links to the cloud.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            OutlinedTextField(
                value = title,
                onValueChange = {
                    if (it.length <= 80) title = it
                    errorMsg = null
                },
                label = { Text("Link Title (Optional)") },
                placeholder = { Text("e.g. My Resource File") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("guest_create_title_input")
            )

            OutlinedTextField(
                value = targetUrl,
                onValueChange = {
                    targetUrl = it
                    errorMsg = null
                },
                label = { Text("Real Destination URL") },
                placeholder = { Text("https://example.com/file") },
                leadingIcon = { Icon(Icons.Filled.Link, contentDescription = null) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("guest_create_url_input")
            )

            OutlinedTextField(
                value = customCode,
                onValueChange = {
                    if (it.length <= 24) customCode = it
                    errorMsg = null
                },
                label = { Text("Custom Short Code (Optional)") },
                placeholder = { Text("Leave blank for random code") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            val shownError = errorMsg ?: authError
            if (shownError != null) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = shownError,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            Button(
                onClick = {
                    val res = onCreateGuestLink(title, targetUrl, customCode.ifBlank { null })
                    if (res.isFailure) {
                        errorMsg = res.exceptionOrNull()?.message ?: "Invalid input"
                    }
                },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("guest_create_submit_button")
            ) {
                Icon(Icons.Filled.CheckCircle, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Create Link (Without Login)", fontWeight = FontWeight.Bold)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                HorizontalDivider(modifier = Modifier.weight(1f))
                Text(
                    text = "OR",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                HorizontalDivider(modifier = Modifier.weight(1f))
            }

            OutlinedButton(
                onClick = {
                    onSignInAndCreateInCloud(
                        PendingLinkDraft(
                            title = title.trim(),
                            targetUrl = targetUrl.trim(),
                            customCode = customCode.trim()
                        )
                    )
                },
                enabled = !isSigningIn,
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = MaterialTheme.colorScheme.secondary
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("guest_create_signin_button")
            ) {
                if (isSigningIn) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Signing in...")
                } else {
                    Icon(Icons.Filled.CloudDone, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Sign in with Google & Create in Cloud", fontWeight = FontWeight.SemiBold)
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
        }
    }
}
