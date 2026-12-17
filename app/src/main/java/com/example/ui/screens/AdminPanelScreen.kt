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
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PauseCircle
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Save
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
import com.example.data.model.AdminAccess
import com.example.data.model.EarnConfig
import com.example.data.model.PayoutMethod
import com.example.data.model.ShortLink
import com.example.data.model.UiState
import com.example.data.model.UserWallet
import com.example.data.model.WithdrawalRequest
import com.example.data.model.WithdrawalStatus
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
    isBusy: Boolean,
    onBack: () -> Unit,
    onProcessWithdrawal: (WithdrawalRequest, WithdrawalStatus, String) -> Unit,
    onSaveEarnConfig: (EarnConfig) -> Unit,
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
    var pendingActionDialog by remember { mutableStateOf<Pair<WithdrawalRequest, WithdrawalStatus>?>(null) }
    var adminNoteInput by remember { mutableStateOf("") }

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
    val totalPaidMicros = remember(withdrawalsList) {
        withdrawalsList.filter { WithdrawalStatus.fromRaw(it.status) == WithdrawalStatus.PAID }
            .sumOf { it.amountMicros }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(
                            imageVector = Icons.Filled.AdminPanelSettings,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Column {
                            Text("Admin Panel", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = AdminAccess.ADMIN_EMAIL,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            PrimaryTabRow(selectedTabIndex = selectedTab) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    text = { Text("Payouts ($pendingCount)") }
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = { Text("CPM Rates") }
                )
                Tab(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    text = { Text("Users (${usersList.size})") }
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
                        AdminStatBox("Pending", "$pendingCount", Modifier.weight(1f))
                        AdminStatBox("Paid", earnConfig.formatMicros(totalPaidMicros), Modifier.weight(1f))
                        AdminStatBox("CPM", earnConfig.cpmDisplay, Modifier.weight(1f))
                    }
                }

                when (selectedTab) {
                    0 -> {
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

                    1 -> {
                        item(key = "admin_rates_editor") {
                            AdminCpmRatesCard(
                                current = earnConfig,
                                isBusy = isBusy,
                                onSave = onSaveEarnConfig,
                                onError = onShowMessage
                            )
                        }
                    }

                    2 -> {
                        item(key = "users_section_title") {
                            Text("Registered Publishers (${usersList.size})", style = MaterialTheme.typography.titleMedium)
                        }
                        if (usersList.isEmpty()) {
                            item(key = "no_users") {
                                Text("No users recorded yet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        } else {
                            items(usersList, key = { "u_${it.userId}" }) { user ->
                                Card(
                                    shape = RoundedCornerShape(16.dp),
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f), RoundedCornerShape(16.dp))
                                ) {
                                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(
                                            text = user.displayName.ifBlank { user.email },
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            text = user.email,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.secondary
                                        )
                                        Text(
                                            text = "Bal: ${earnConfig.formatMicros(user.balanceMicros)} • Earned: ${earnConfig.formatMicros(user.totalEarnedMicros)} • Views: ${user.totalClicksCached} (${user.claimedPaidViews} paid)",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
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
                                    .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f), RoundedCornerShape(16.dp))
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
                                            color = MaterialTheme.colorScheme.secondary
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
                }
            }
        }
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
        modifier = modifier.border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f), RoundedCornerShape(14.dp))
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
            .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f), RoundedCornerShape(18.dp))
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
                    color = MaterialTheme.colorScheme.secondary,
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
    var symbol by remember(current.currencySymbol) { mutableStateOf(current.currencySymbol) }
    var enabled by remember(current.earnEnabled) { mutableStateOf(current.earnEnabled) }

    val previewCpmCents = EarnConfig.parseCurrencyInputToCents(cpmInput) ?: current.cpmCents
    val previewConfig = current.copy(cpmCents = previewCpmCents.coerceIn(100L, 500000L), currencySymbol = symbol.ifBlank { "₹" })

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f), RoundedCornerShape(20.dp))
    ) {
        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("GP Link CPM Configuration", style = MaterialTheme.typography.titleMedium)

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
                    label = { Text("CPM per 1,000 Views (${symbol.ifBlank { "₹" }})") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    supportingText = {
                        Text("1 Paid View = ${previewConfig.perViewDisplay}")
                    },
                    modifier = Modifier.weight(1.6f)
                )
                OutlinedTextField(
                    value = symbol,
                    onValueChange = { if (it.length <= 5) symbol = it },
                    label = { Text("Currency") },
                    singleLine = true,
                    modifier = Modifier.weight(0.7f)
                )
            }

            OutlinedTextField(
                value = minWithdrawInput,
                onValueChange = { raw ->
                    val filtered = raw.filter { it.isDigit() || it == '.' }
                    if (filtered.count { it == '.' } <= 1) minWithdrawInput = filtered
                },
                label = { Text("Minimum Withdrawal (${symbol.ifBlank { "₹" }})") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Button(
                onClick = {
                    val parsedCpm = EarnConfig.parseCurrencyInputToCents(cpmInput)
                    val parsedMin = EarnConfig.parseCurrencyInputToCents(minWithdrawInput)
                    when {
                        parsedCpm == null || parsedCpm !in 100L..500000L ->
                            onError("Enter a valid CPM between 1.00 and 5000.00")
                        parsedMin == null || parsedMin !in 100L..10000000L ->
                            onError("Enter a valid minimum withdrawal >= 1.00")
                        else -> {
                            onSave(
                                EarnConfig(
                                    cpmCents = parsedCpm,
                                    minWithdrawCents = parsedMin,
                                    currencySymbol = symbol.trim().ifEmpty { "₹" },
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
