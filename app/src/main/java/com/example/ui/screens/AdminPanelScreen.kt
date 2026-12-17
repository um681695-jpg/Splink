package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PauseCircle
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.TrendingUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.PortalConfig
import com.example.data.model.AdminAccess
import com.example.data.model.EarnConfig
import com.example.data.model.PayoutMethod
import com.example.data.model.ShortLink
import com.example.data.model.UiState
import com.example.data.model.UserWallet
import com.example.data.model.WithdrawalRequest
import com.example.data.model.WithdrawalStatus
import com.example.ui.theme.StudioNavyHeader
import java.text.SimpleDateFormat
import java.util.Locale

private enum class WithdrawalFilter(val label: String) {
    PENDING("Pending"),
    ALL("All"),
    PAID("Paid"),
    REJECTED("Rejected")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminPanelScreen(
    adminEmail: String?,
    withdrawalsState: UiState<List<WithdrawalRequest>>,
    usersState: UiState<List<UserWallet>>,
    linksState: UiState<List<ShortLink>>,
    earnConfig: EarnConfig,
    portalConfig: PortalConfig,
    isBusy: Boolean,
    onBack: () -> Unit,
    onProcessWithdrawal: (WithdrawalRequest, WithdrawalStatus, String) -> Unit,
    onSaveEarnConfig: (EarnConfig) -> Unit,
    onSetUserBlocked: (UserWallet, Boolean) -> Unit,
    onSetUserCustomCpm: (UserWallet, Long?) -> Unit,
    onSavePortalConfig: (String, String) -> Unit,
    onExportLandingHtml: () -> Unit,
    onToggleLink: (ShortLink) -> Unit,
    onDeleteLink: (String) -> Unit,
    onShowMessage: (String) -> Unit
) {
    BackHandler(onBack = onBack)

    // Strict defense-in-depth UI check
    if (!AdminAccess.isAdminEmail(adminEmail)) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Admin access restricted to ${AdminAccess.ADMIN_EMAIL}", color = MaterialTheme.colorScheme.error)
                Button(onClick = onBack, modifier = Modifier.height(48.dp)) {
                    Text("Back")
                }
            }
        }
        return
    }

    val context = LocalContext.current
    var selectedTab by remember { mutableIntStateOf(0) }
    var payoutFilter by remember { mutableStateOf(WithdrawalFilter.PENDING) }
    var userSearch by remember { mutableStateOf("") }
    var pendingActionDialog by remember { mutableStateOf<Pair<WithdrawalRequest, WithdrawalStatus>?>(null) }
    var adminNoteInput by remember { mutableStateOf("") }
    var userPendingBlockToggle by remember { mutableStateOf<UserWallet?>(null) }
    var userEditingCpm by remember { mutableStateOf<UserWallet?>(null) }
    var customCpmInput by remember { mutableStateOf("") }

    val dateFormatter = remember { SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault()) }

    val withdrawalsList = (withdrawalsState as? UiState.Success)?.data.orEmpty()
    val usersList = (usersState as? UiState.Success)?.data.orEmpty()
    val linksList = (linksState as? UiState.Success)?.data.orEmpty()

    val pendingCount = remember(withdrawalsList) {
        withdrawalsList.count {
            val st = WithdrawalStatus.fromRaw(it.status)
            st == WithdrawalStatus.PENDING || st == WithdrawalStatus.APPROVED
        }
    }
    val blockedUsersCount = remember(usersList) { usersList.count { it.blocked } }
    val filteredUsers = remember(usersList, userSearch) {
        val q = userSearch.trim().lowercase()
        if (q.isEmpty()) usersList
        else usersList.filter {
            it.email.lowercase().contains(q) || it.displayName.lowercase().contains(q)
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            tint = androidx.compose.ui.graphics.Color.White
                        )
                    }
                },
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(
                            imageVector = Icons.Filled.AdminPanelSettings,
                            contentDescription = null,
                            tint = androidx.compose.ui.graphics.Color(0xFF60A5FA)
                        )
                        Column {
                            Text(
                                "Admin Panel",
                                style = MaterialTheme.typography.titleMedium,
                                color = androidx.compose.ui.graphics.Color.White,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = AdminAccess.ADMIN_EMAIL,
                                style = MaterialTheme.typography.labelSmall,
                                color = androidx.compose.ui.graphics.Color(0xFF94A3B8)
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = StudioNavyHeader)
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            PrimaryTabRow(
                selectedTabIndex = selectedTab,
                containerColor = MaterialTheme.colorScheme.surface
            ) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    text = { Text("Users (${usersList.size})") }
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = { Text("CPM Rates") }
                )
                Tab(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    text = { Text("Payouts ($pendingCount)") }
                )
            }

            LazyColumn(
                modifier = Modifier
                    .widthIn(max = 720.dp)
                    .fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item(key = "admin_stats_row") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AdminStatBox("Users", "${usersList.size}", Modifier.weight(1f))
                        AdminStatBox("Blocked", "$blockedUsersCount", Modifier.weight(1f))
                        AdminStatBox("Pending", "$pendingCount", Modifier.weight(1f))
                        AdminStatBox("CPM", earnConfig.cpmDisplay, Modifier.weight(1f))
                    }
                }

                when (selectedTab) {
                    0 -> {
                        item(key = "user_search_bar") {
                            OutlinedTextField(
                                value = userSearch,
                                onValueChange = { userSearch = it },
                                placeholder = { Text("Search users by name or email...") },
                                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        if (filteredUsers.isEmpty()) {
                            item(key = "no_users") {
                                Text(
                                    text = if (usersList.isEmpty()) "No registered users yet." else "No matching users found.",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        } else {
                            items(filteredUsers, key = { "u_${it.userId}" }) { user ->
                                val effectiveCpm = earnConfig.effectiveCpmCents(user)
                                val hasCustomCpm = user.customCpmCents != null
                                val isSelfAdmin = AdminAccess.isAdminEmail(user.email)

                                Card(
                                    shape = RoundedCornerShape(18.dp),
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .border(
                                            1.dp,
                                            if (user.blocked) MaterialTheme.colorScheme.error.copy(alpha = 0.55f)
                                            else MaterialTheme.colorScheme.outline,
                                            RoundedCornerShape(18.dp)
                                        )
                                ) {
                                    Column(
                                        modifier = Modifier.padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = user.displayName.ifBlank { user.email },
                                                    style = MaterialTheme.typography.titleSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = user.email,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.primary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            Surface(
                                                color = if (user.blocked) MaterialTheme.colorScheme.errorContainer
                                                else MaterialTheme.colorScheme.secondaryContainer,
                                                shape = CircleShape
                                            ) {
                                                Text(
                                                    text = if (user.blocked) "BLOCKED" else "ACTIVE",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    color = if (user.blocked) MaterialTheme.colorScheme.onErrorContainer
                                                    else MaterialTheme.colorScheme.onSecondaryContainer,
                                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                                )
                                            }
                                        }

                                        Text(
                                            text = "Bal: ${earnConfig.formatMicros(user.balanceMicros)} (${earnConfig.formatApproxInrFromMicros(user.balanceMicros)}) • Views: ${user.totalClicksCached} (${user.claimedPaidViews} paid)",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )

                                        Surface(
                                            color = MaterialTheme.colorScheme.surfaceVariant,
                                            shape = RoundedCornerShape(10.dp),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text(
                                                text = "Active CPM: ${earnConfig.formatCents(effectiveCpm)} (${if (hasCustomCpm) "Custom Boost" else "Global Default"})",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                color = if (hasCustomCpm) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                            )
                                        }

                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            OutlinedButton(
                                                onClick = {
                                                    customCpmInput = String.format(Locale.US, "%.2f", effectiveCpm / 100.0)
                                                    userEditingCpm = user
                                                },
                                                enabled = !isBusy,
                                                shape = RoundedCornerShape(12.dp),
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .height(48.dp)
                                            ) {
                                                Icon(Icons.Filled.TrendingUp, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Text("Set CPM")
                                            }

                                            if (!isSelfAdmin) {
                                                Button(
                                                    onClick = { userPendingBlockToggle = user },
                                                    enabled = !isBusy,
                                                    colors = ButtonDefaults.buttonColors(
                                                        containerColor = if (user.blocked) MaterialTheme.colorScheme.secondary
                                                        else MaterialTheme.colorScheme.error,
                                                        contentColor = androidx.compose.ui.graphics.Color.White
                                                    ),
                                                    shape = RoundedCornerShape(12.dp),
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .height(48.dp)
                                                ) {
                                                    Icon(
                                                        imageVector = if (user.blocked) Icons.Filled.CheckCircle else Icons.Filled.Block,
                                                        contentDescription = null,
                                                        modifier = Modifier.size(16.dp)
                                                    )
                                                    Spacer(modifier = Modifier.width(4.dp))
                                                    Text(if (user.blocked) "Unblock" else "Block")
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        item(key = "links_section_title") {
                            Spacer(modifier = Modifier.height(6.dp))
                            Text("All Protected Links (${linksList.size})", style = MaterialTheme.typography.titleMedium)
                        }
                        items(linksList, key = { "lnk_${it.shortCode}" }) { link ->
                            val clicks = maxOf(link.clickCount, link.unlockCount)
                            Card(
                                shape = RoundedCornerShape(16.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(16.dp))
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(link.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(
                                            text = "${link.shortCode} • $clicks clicks • ${link.unlockCount} paid • ${if (link.active) "ACTIVE" else "PAUSED"}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                        Text(link.targetUrl, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    Row {
                                        IconButton(onClick = { onToggleLink(link) }) {
                                            Icon(
                                                imageVector = if (link.active) Icons.Filled.PauseCircle else Icons.Filled.PlayCircle,
                                                contentDescription = if (link.active) "Pause link" else "Activate link"
                                            )
                                        }
                                        IconButton(onClick = { onDeleteLink(link.shortCode) }) {
                                            Icon(
                                                imageVector = Icons.Filled.Delete,
                                                contentDescription = "Delete link",
                                                tint = MaterialTheme.colorScheme.error
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    1 -> {
                        item(key = "admin_rates_editor") {
                            AdminCpmRatesCard(
                                current = earnConfig,
                                isBusy = isBusy,
                                onSave = onSaveEarnConfig,
                                onError = onShowMessage
                            )
                        }
                        item(key = "admin_portal_setup") {
                            PortalConfigCard(
                                config = portalConfig,
                                onSave = onSavePortalConfig,
                                onExportLandingHtml = onExportLandingHtml
                            )
                        }
                    }

                    2 -> {
                        item(key = "payout_filters") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                WithdrawalFilter.entries.forEach { f ->
                                    FilterChip(
                                        selected = payoutFilter == f,
                                        onClick = { payoutFilter = f },
                                        label = { Text(f.label) },
                                        modifier = Modifier.height(48.dp)
                                    )
                                }
                            }
                        }

                        when (withdrawalsState) {
                            is UiState.Loading -> {
                                item(key = "adm_wd_loading") { CircularProgressIndicator() }
                            }
                            is UiState.Error -> {
                                item(key = "adm_wd_err") {
                                    Text(withdrawalsState.message, color = MaterialTheme.colorScheme.error)
                                }
                            }
                            is UiState.Success -> {
                                val filtered = withdrawalsList.filter { req ->
                                    val st = WithdrawalStatus.fromRaw(req.status)
                                    when (payoutFilter) {
                                        WithdrawalFilter.PENDING -> st == WithdrawalStatus.PENDING || st == WithdrawalStatus.APPROVED
                                        WithdrawalFilter.PAID -> st == WithdrawalStatus.PAID
                                        WithdrawalFilter.REJECTED -> st == WithdrawalStatus.REJECTED
                                        WithdrawalFilter.ALL -> true
                                    }
                                }
                                if (filtered.isEmpty()) {
                                    item(key = "adm_wd_empty") {
                                        Text(
                                            text = "No ${payoutFilter.label.lowercase()} withdrawal requests.",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                } else {
                                    items(filtered, key = { it.id }) { req ->
                                        AdminWithdrawalCard(
                                            req = req,
                                            isBusy = isBusy,
                                            dateFormatter = dateFormatter,
                                            onCopyAccount = {
                                                copyToClipboard(context, "Payout ID", req.payoutAccount)
                                                onShowMessage("Copied payout account")
                                            },
                                            onAction = { targetStatus ->
                                                adminNoteInput = when (targetStatus) {
                                                    WithdrawalStatus.PAID -> "Paid"
                                                    WithdrawalStatus.APPROVED -> "Approved"
                                                    WithdrawalStatus.REJECTED -> "Refunded to wallet"
                                                    else -> ""
                                                }
                                                pendingActionDialog = req to targetStatus
                                            }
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

    userPendingBlockToggle?.let { user ->
        val nextBlocked = !user.blocked
        AlertDialog(
            onDismissRequest = { userPendingBlockToggle = null },
            title = { Text(if (nextBlocked) "Block User?" else "Unblock User?") },
            text = {
                Text(
                    if (nextBlocked) "Block ${user.email}? They will not be able to create links, earn CPM, or submit withdrawals."
                    else "Restore access for ${user.email}?"
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        userPendingBlockToggle = null
                        onSetUserBlocked(user, nextBlocked)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (nextBlocked) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary
                    )
                ) {
                    Text(if (nextBlocked) "Block User" else "Unblock User")
                }
            },
            dismissButton = {
                TextButton(onClick = { userPendingBlockToggle = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    userEditingCpm?.let { user ->
        AlertDialog(
            onDismissRequest = { userEditingCpm = null },
            title = { Text("Set CPM for ${user.displayName.ifBlank { user.email }}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Boost or customize this user's CPM rate per 1,000 paid views (Global default: ${earnConfig.cpmDisplay}).",
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedTextField(
                        value = customCpmInput,
                        onValueChange = { raw ->
                            val filtered = raw.filter { it.isDigit() || it == '.' }
                            if (filtered.count { it == '.' } <= 1) customCpmInput = filtered
                        },
                        label = { Text("User CPM (${earnConfig.currencySymbol} / 1k views)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    TextButton(
                        onClick = {
                            userEditingCpm = null
                            onSetUserCustomCpm(user, null)
                        }
                    ) {
                        Text("Reset to Global CPM (${earnConfig.cpmDisplay})")
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val parsed = EarnConfig.parseCurrencyInputToCents(customCpmInput)
                        if (parsed == null || parsed !in 50L..500000L) {
                            onShowMessage("Enter a valid CPM between 0.50 and 5000.00")
                        } else {
                            userEditingCpm = null
                            onSetUserCustomCpm(user, parsed)
                        }
                    }
                ) {
                    Text("Apply CPM")
                }
            },
            dismissButton = {
                TextButton(onClick = { userEditingCpm = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    pendingActionDialog?.let { (req, targetStatus) ->
        AlertDialog(
            onDismissRequest = { pendingActionDialog = null },
            title = { Text("Mark as ${targetStatus.label}?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("${req.userEmail} • ${req.amountDisplay}")
                    Text("${PayoutMethod.fromRaw(req.payoutMethod).label}: ${req.payoutAccount}", style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(
                        value = adminNoteInput,
                        onValueChange = { if (it.length <= 200) adminNoteInput = it },
                        label = { Text("Admin Note (Optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingActionDialog = null
                        onProcessWithdrawal(req, targetStatus, adminNoteInput)
                    }
                ) {
                    Text("Confirm ${targetStatus.label}")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingActionDialog = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun AdminStatBox(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(14.dp),
        modifier = modifier.border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(14.dp))
    ) {
        Column(modifier = Modifier.padding(vertical = 10.dp, horizontal = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(value, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, maxLines = 1)
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
    }
}

@Composable
private fun AdminWithdrawalCard(
    req: WithdrawalRequest,
    isBusy: Boolean,
    dateFormatter: SimpleDateFormat,
    onCopyAccount: () -> Unit,
    onAction: (WithdrawalStatus) -> Unit
) {
    val st = WithdrawalStatus.fromRaw(req.status)
    val isPendingOrApproved = st == WithdrawalStatus.PENDING || st == WithdrawalStatus.APPROVED

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(18.dp))
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(req.userName.ifBlank { req.userEmail }, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text(req.userEmail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = CircleShape) {
                    Text(
                        text = req.amountDisplay,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    text = "${PayoutMethod.fromRaw(req.payoutMethod).label}: ${req.payoutAccount}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onCopyAccount) {
                    Icon(Icons.Filled.ContentCopy, contentDescription = "Copy payout account", modifier = Modifier.size(18.dp))
                }
            }

            val ts = req.createdAt?.toDate()?.let { dateFormatter.format(it) } ?: "Just now"
            Text("Status: ${st.label} • $ts", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

            if (isPendingOrApproved) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { onAction(WithdrawalStatus.REJECTED) },
                        enabled = !isBusy,
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f).height(48.dp)
                    ) {
                        Icon(Icons.Filled.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Reject")
                    }
                    Button(
                        onClick = { onAction(WithdrawalStatus.PAID) },
                        enabled = !isBusy,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f).height(48.dp)
                    ) {
                        Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Mark Paid")
                    }
                }
            }
        }
    }
}

@Composable
private fun AdminCpmRatesCard(
    current: EarnConfig,
    isBusy: Boolean,
    onSave: (EarnConfig) -> Unit,
    onError: (String) -> Unit
) {
    var cpmInput by remember(current.cpmCents) { mutableStateOf(String.format(Locale.US, "%.2f", current.cpmCents / 100.0)) }
    var minWithdrawInput by remember(current.minWithdrawCents) { mutableStateOf(String.format(Locale.US, "%.2f", current.minWithdrawCents / 100.0)) }
    var inrRateInput by remember(current.inrPerUsd) { mutableStateOf(current.inrPerUsd.toString()) }
    var symbol by remember(current.currencySymbol) { mutableStateOf(current.currencySymbol) }
    var enabled by remember(current.earnEnabled) { mutableStateOf(current.earnEnabled) }

    val previewCpmCents = EarnConfig.parseCurrencyInputToCents(cpmInput) ?: current.cpmCents
    val previewInr = (inrRateInput.toLongOrNull() ?: current.inrPerUsd).coerceIn(1L, 1000L)
    val previewConfig = current.copy(
        cpmCents = previewCpmCents.coerceIn(50L, 500000L),
        inrPerUsd = previewInr,
        currencySymbol = symbol.ifBlank { "$" }
    )

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(20.dp))
    ) {
        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Global CPM & Payout Settings", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("CPM Earnings & Withdrawals Enabled", style = MaterialTheme.typography.bodyMedium)
                Switch(checked = enabled, onCheckedChange = { enabled = it })
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = cpmInput,
                    onValueChange = { raw ->
                        val filtered = raw.filter { it.isDigit() || it == '.' }
                        if (filtered.count { it == '.' } <= 1) cpmInput = filtered
                    },
                    label = { Text("Global CPM (${symbol.ifBlank { "$" }} / 1k views)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    supportingText = {
                        Text("${previewConfig.formatApproxInrPer1kFromCents(previewConfig.cpmCents)} • ${previewConfig.perViewDisplay}/view")
                    },
                    modifier = Modifier.weight(1.6f)
                )
                OutlinedTextField(
                    value = symbol,
                    onValueChange = { if (it.length <= 5) symbol = it },
                    label = { Text("Symbol") },
                    singleLine = true,
                    modifier = Modifier.weight(0.7f)
                )
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = minWithdrawInput,
                    onValueChange = { raw ->
                        val filtered = raw.filter { it.isDigit() || it == '.' }
                        if (filtered.count { it == '.' } <= 1) minWithdrawInput = filtered
                    },
                    label = { Text("Min Payout (${symbol.ifBlank { "$" }})") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = inrRateInput,
                    onValueChange = { inrRateInput = it.filter { c -> c.isDigit() } },
                    label = { Text("₹ per $1") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.weight(0.8f)
                )
            }

            Button(
                onClick = {
                    val parsedCpm = EarnConfig.parseCurrencyInputToCents(cpmInput)
                    val parsedMin = EarnConfig.parseCurrencyInputToCents(minWithdrawInput)
                    val parsedInr = inrRateInput.toLongOrNull()
                    when {
                        parsedCpm == null || parsedCpm !in 50L..500000L ->
                            onError("Enter a valid CPM between 0.50 and 5000.00")
                        parsedMin == null || parsedMin !in 50L..10000000L ->
                            onError("Enter a valid minimum withdrawal >= 0.50")
                        parsedInr == null || parsedInr !in 1L..1000L ->
                            onError("Enter a valid INR rate (1 - 1000)")
                        else -> {
                            onSave(
                                EarnConfig(
                                    cpmCents = parsedCpm,
                                    minWithdrawCents = parsedMin,
                                    inrPerUsd = parsedInr,
                                    currencySymbol = symbol.trim().ifEmpty { "$" },
                                    earnEnabled = enabled,
                                    updatedBy = AdminAccess.ADMIN_EMAIL
                                )
                            )
                        }
                    }
                },
                enabled = !isBusy,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("admin_save_rates_button")
            ) {
                Icon(Icons.Filled.Save, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Save Live CPM Rates", fontWeight = FontWeight.Bold)
            }
        }
    }
}
