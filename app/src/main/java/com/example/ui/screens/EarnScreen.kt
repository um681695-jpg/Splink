package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ads.AdMobBannerBar
import com.example.ads.AdMobManager
import com.example.data.model.EarnConfig
import com.example.data.model.PayoutMethod
import com.example.data.model.ShortLink
import com.example.data.model.UiState
import com.example.data.model.UserWallet
import com.example.data.model.WithdrawalRequest
import com.example.data.model.WithdrawalStatus
import java.text.SimpleDateFormat
import java.util.Locale

@Composable
fun EarnScreen(
    walletState: UiState<UserWallet>,
    earnConfig: EarnConfig,
    myLinks: List<ShortLink>,
    withdrawalsState: UiState<List<WithdrawalRequest>>,
    isSubmittingWithdrawal: Boolean,
    onSubmitWithdrawal: (amountMicros: Long, method: PayoutMethod, account: String, onClear: () -> Unit) -> Unit,
    adMobManager: AdMobManager? = null,
    modifier: Modifier = Modifier
) {
    var selectedMethod by remember { mutableStateOf(PayoutMethod.UPI) }
    var payoutAccount by remember { mutableStateOf("") }
    var amountInput by remember { mutableStateOf("") }
    var formError by remember { mutableStateOf<String?>(null) }

    val dateFormatter = remember {
        SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault())
    }

    val totalClicks = remember(myLinks) {
        myLinks.sumOf { maxOf(it.clickCount, it.unlockCount) }
    }
    val totalPaidViews = remember(myLinks) {
        myLinks.sumOf { it.unlockCount }
    }
    val topLinks = remember(myLinks) {
        myLinks.sortedByDescending { it.unlockCount * 1000L + it.clickCount }
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        when (walletState) {
            is UiState.Loading -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                }
            }

            is UiState.Error -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = walletState.message,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyLarge
                    )
                }
            }

            is UiState.Success -> {
                val wallet = walletState.data
                val effectiveCpmCents = earnConfig.effectiveCpmCents(wallet)
                val effectivePerViewMicros = earnConfig.effectivePerViewMicros(wallet)
                val isCustomCpm = wallet.customCpmCents != null
                LazyColumn(
                    modifier = Modifier
                        .widthIn(max = 680.dp)
                        .fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    item(key = "publisher_hero") {
                        PublisherCpmHeroCard(
                            wallet = wallet,
                            earnConfig = earnConfig,
                            effectiveCpmCents = effectiveCpmCents,
                            effectivePerViewMicros = effectivePerViewMicros,
                            isCustomCpm = isCustomCpm,
                            totalClicks = maxOf(totalClicks, wallet.totalClicksCached),
                            totalPaidViews = maxOf(totalPaidViews, wallet.claimedPaidViews)
                        )
                    }

                    item(key = "cpm_rate_explainer") {
                        Card(
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(
                                    1.dp,
                                    MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f),
                                    RoundedCornerShape(18.dp)
                                )
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Surface(
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                    shape = CircleShape,
                                    modifier = Modifier.size(42.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Filled.TrendingUp,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.secondary
                                        )
                                    }
                                }
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = if (isCustomCpm) {
                                            "Your Custom CPM • ${earnConfig.formatCents(effectiveCpmCents)} (${earnConfig.formatApproxInrPer1kFromCents(effectiveCpmCents)})"
                                        } else {
                                            "Active CPM • ${earnConfig.formatCents(effectiveCpmCents)} (${earnConfig.formatApproxInrPer1kFromCents(effectiveCpmCents)})"
                                        },
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = "Share your SP Links anywhere. Every visitor who opens & completes verification counts as 1 Paid View (+${earnConfig.formatMicrosPrecise(effectivePerViewMicros)}).",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    item(key = "link_earnings_header") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Link Views & CPM Earnings",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            Text(
                                text = "${myLinks.size} links",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }
                    }

                    if (topLinks.isEmpty()) {
                        item(key = "no_links_earn") {
                            Surface(
                                color = MaterialTheme.colorScheme.surface,
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f), RoundedCornerShape(16.dp))
                            ) {
                                Text(
                                    text = "Create an SP Link and share it to start getting Views, Clicks, and CPM earnings.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(16.dp)
                                )
                            }
                        }
                    } else {
                        items(topLinks.take(8), key = { "earn_lnk_${it.shortCode}" }) { link ->
                            val linkClicks = maxOf(link.clickCount, link.unlockCount)
                            val linkPaid = link.unlockCount
                            val linkEarned = linkPaid * effectivePerViewMicros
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
                                    Row(
                                        modifier = Modifier.weight(1f),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Surface(
                                            color = MaterialTheme.colorScheme.primaryContainer,
                                            shape = CircleShape,
                                            modifier = Modifier.size(36.dp)
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Icon(
                                                    imageVector = Icons.Filled.Link,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(18.dp),
                                                    tint = MaterialTheme.colorScheme.primary
                                                )
                                            }
                                        }
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = link.title,
                                                style = MaterialTheme.typography.titleSmall,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Filled.Visibility,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(13.dp),
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                                Text(
                                                    text = "$linkClicks clicks • $linkPaid paid views",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                    }
                                    Surface(
                                        color = MaterialTheme.colorScheme.primaryContainer,
                                        shape = CircleShape
                                    ) {
                                        Text(
                                            text = earnConfig.formatMicros(linkEarned),
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    item(key = "withdraw_card") {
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
                            Column(
                                modifier = Modifier.padding(18.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Payments,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                    Column {
                                        Text(
                                            text = "Withdraw CPM Earnings",
                                            style = MaterialTheme.typography.titleMedium
                                        )
                                        Text(
                                            text = "Minimum ${earnConfig.minWithdrawDisplay} • Available ${earnConfig.formatMicros(wallet.balanceMicros)}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    PayoutMethod.entries.forEach { method ->
                                        FilterChip(
                                            selected = selectedMethod == method,
                                            onClick = {
                                                selectedMethod = method
                                                formError = null
                                            },
                                            label = { Text(method.label) },
                                            modifier = Modifier.height(48.dp)
                                        )
                                    }
                                }

                                OutlinedTextField(
                                    value = payoutAccount,
                                    onValueChange = {
                                        payoutAccount = it
                                        formError = null
                                    },
                                    label = { Text("${selectedMethod.label} Account / ID") },
                                    placeholder = { Text(selectedMethod.placeholder) },
                                    singleLine = true,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("withdraw_account_input")
                                )

                                OutlinedTextField(
                                    value = amountInput,
                                    onValueChange = { raw ->
                                        val filtered = raw.filter { it.isDigit() || it == '.' }
                                        if (filtered.count { it == '.' } <= 1) {
                                            amountInput = filtered
                                            formError = null
                                        }
                                    },
                                    label = { Text("Amount (${earnConfig.currencySymbol})") },
                                    placeholder = { Text("Min ${EarnConfig.formatInputAmount(earnConfig.minWithdrawMicros)}") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    singleLine = true,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("withdraw_amount_input")
                                )

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = {
                                            amountInput = EarnConfig.formatInputAmount(earnConfig.minWithdrawMicros)
                                            formError = null
                                        },
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                    ) {
                                        Text("Min")
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            val half = (wallet.balanceMicros / 2L).coerceAtLeast(earnConfig.minWithdrawMicros)
                                            val capped = half.coerceAtMost(maxOf(wallet.balanceMicros, earnConfig.minWithdrawMicros))
                                            amountInput = EarnConfig.formatInputAmount(capped)
                                            formError = null
                                        },
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                    ) {
                                        Text("50%")
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            amountInput = EarnConfig.formatInputAmount(wallet.balanceMicros)
                                            formError = null
                                        },
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                    ) {
                                        Text("Max")
                                    }
                                }

                                if (formError != null) {
                                    Text(
                                        text = formError!!,
                                        color = MaterialTheme.colorScheme.error,
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }

                                Button(
                                    onClick = {
                                        val amountMicros = EarnConfig.parseCurrencyInputToMicros(amountInput) ?: 0L
                                        when {
                                            wallet.blocked -> formError = "Your account is suspended by admin."
                                            !earnConfig.earnEnabled -> formError = "Withdrawals are temporarily paused by admin."
                                            payoutAccount.trim().length < 3 -> formError = "Enter a valid ${selectedMethod.label} ID."
                                            amountMicros < earnConfig.minWithdrawMicros ->
                                                formError = "Minimum withdrawal is ${earnConfig.minWithdrawDisplay}."
                                            amountMicros > wallet.balanceMicros ->
                                                formError = "Insufficient balance (${earnConfig.formatMicros(wallet.balanceMicros)} available)."
                                            else -> {
                                                formError = null
                                                onSubmitWithdrawal(amountMicros, selectedMethod, payoutAccount) {
                                                    amountInput = ""
                                                    payoutAccount = ""
                                                }
                                            }
                                        }
                                    },
                                    enabled = !isSubmittingWithdrawal && earnConfig.earnEnabled && !wallet.blocked,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(50.dp)
                                        .testTag("submit_withdraw_button")
                                ) {
                                    if (isSubmittingWithdrawal) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(18.dp),
                                            strokeWidth = 2.dp,
                                            color = MaterialTheme.colorScheme.onPrimary
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text("Submitting...")
                                    } else {
                                        Icon(Icons.Filled.Send, contentDescription = null)
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text("Request Withdrawal", fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }

                    item(key = "withdrawals_header") {
                        Text(
                            text = "Withdrawal History",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                    }

                    when (withdrawalsState) {
                        is UiState.Loading -> {
                            item(key = "wd_loading") {
                                CircularProgressIndicator(modifier = Modifier.padding(8.dp))
                            }
                        }
                        is UiState.Error -> {
                            item(key = "wd_error") {
                                Text(
                                    text = withdrawalsState.message,
                                    color = MaterialTheme.colorScheme.error,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                        is UiState.Success -> {
                            val list = withdrawalsState.data
                            if (list.isEmpty()) {
                                item(key = "wd_empty") {
                                    Surface(
                                        color = MaterialTheme.colorScheme.surface,
                                        shape = RoundedCornerShape(16.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .border(
                                                1.dp,
                                                MaterialTheme.colorScheme.outline.copy(alpha = 0.4f),
                                                RoundedCornerShape(16.dp)
                                            )
                                    ) {
                                        Text(
                                            text = "No withdrawal requests yet. Once your balance reaches ${earnConfig.minWithdrawDisplay}, submit a payout request above.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(16.dp)
                                        )
                                    }
                                }
                            } else {
                                items(list, key = { it.id.ifEmpty { "${it.amountMicros}_${it.createdAt?.seconds}" } }) { req ->
                                    WithdrawalItemCard(req = req, dateFormatter = dateFormatter)
                                }
                            }
                        }
                    }

                    item(key = "earn_banner_ad") {
                        AdMobBannerBar(
                            adMobManager = adMobManager,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PublisherCpmHeroCard(
    wallet: UserWallet,
    earnConfig: EarnConfig,
    effectiveCpmCents: Long,
    effectivePerViewMicros: Long,
    isCustomCpm: Boolean,
    totalClicks: Long,
    totalPaidViews: Long
) {
    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier
            .fillMaxWidth()
            .border(
                1.dp,
                MaterialTheme.colorScheme.outline,
                RoundedCornerShape(24.dp)
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f),
                            MaterialTheme.colorScheme.surface
                        )
                    )
                )
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.primary,
                        shape = CircleShape,
                        modifier = Modifier.size(44.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Filled.AccountBalanceWallet,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimary
                            )
                        }
                    }
                    Column {
                        Text(
                            text = "Creator Wallet",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = if (earnConfig.earnEnabled) {
                                val tag = if (isCustomCpm) "Custom CPM" else "Active CPM"
                                "$tag: ${earnConfig.formatCents(effectiveCpmCents)} (${earnConfig.formatApproxInrPer1kFromCents(effectiveCpmCents)})"
                            } else {
                                "CPM System Paused"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = CircleShape
                ) {
                    Text(
                        text = "${earnConfig.formatMicrosPrecise(effectivePerViewMicros)}/view",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }

            Column {
                Text(
                    text = "Available Balance",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = earnConfig.formatMicros(wallet.balanceMicros),
                    style = MaterialTheme.typography.displaySmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = earnConfig.formatApproxInrFromMicros(wallet.balanceMicros),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.secondary,
                    fontWeight = FontWeight.SemiBold
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                WalletMiniStat(
                    label = "Total Views",
                    value = "$totalClicks",
                    modifier = Modifier.weight(1f)
                )
                WalletMiniStat(
                    label = "Paid Views",
                    value = "$totalPaidViews",
                    modifier = Modifier.weight(1f)
                )
                WalletMiniStat(
                    label = "CPM Rate",
                    value = earnConfig.formatCents(effectiveCpmCents),
                    modifier = Modifier.weight(1f)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                WalletMiniStat(
                    label = "Total Earned",
                    value = earnConfig.formatMicros(wallet.totalEarnedMicros),
                    modifier = Modifier.weight(1f)
                )
                WalletMiniStat(
                    label = "Withdrawn",
                    value = earnConfig.formatMicros(wallet.totalWithdrawnMicros),
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun WalletMiniStat(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(12.dp),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(vertical = 10.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun WithdrawalItemCard(
    req: WithdrawalRequest,
    dateFormatter: SimpleDateFormat
) {
    val status = WithdrawalStatus.fromRaw(req.status)
    val badgeBg = when (status) {
        WithdrawalStatus.PAID -> MaterialTheme.colorScheme.primaryContainer
        WithdrawalStatus.APPROVED -> MaterialTheme.colorScheme.secondaryContainer
        WithdrawalStatus.REJECTED -> MaterialTheme.colorScheme.errorContainer
        WithdrawalStatus.PENDING -> MaterialTheme.colorScheme.surfaceVariant
    }
    val badgeFg = when (status) {
        WithdrawalStatus.PAID -> MaterialTheme.colorScheme.onPrimaryContainer
        WithdrawalStatus.APPROVED -> MaterialTheme.colorScheme.onSecondaryContainer
        WithdrawalStatus.REJECTED -> MaterialTheme.colorScheme.onErrorContainer
        WithdrawalStatus.PENDING -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier
            .fillMaxWidth()
            .border(
                1.dp,
                MaterialTheme.colorScheme.outline.copy(alpha = 0.4f),
                RoundedCornerShape(16.dp)
            )
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = req.amountDisplay,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Surface(color = badgeBg, shape = CircleShape) {
                    Text(
                        text = status.label.uppercase(),
                        style = MaterialTheme.typography.labelSmall,
                        color = badgeFg,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }
            Text(
                text = "${PayoutMethod.fromRaw(req.payoutMethod).label}: ${req.payoutAccount}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.secondary
            )
            val timeStr = req.createdAt?.toDate()?.let { dateFormatter.format(it) } ?: "Just now"
            Text(
                text = timeStr,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (req.adminNote.isNotBlank()) {
                Text(
                    text = "Admin note: ${req.adminNote}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
