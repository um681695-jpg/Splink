package com.example.data.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale

object AdminAccess {
    const val ADMIN_EMAIL = "pm8549013@gmail.com"

    fun isAdminEmail(email: String?): Boolean {
        return email?.trim()?.equals(ADMIN_EMAIL, ignoreCase = true) == true
    }
}

enum class PayoutMethod(val label: String, val placeholder: String) {
    UPI("UPI ID", "name@okicici / 9876543210@ybl"),
    PAYTM("Paytm", "Paytm Wallet Number"),
    BKASH("bKash", "01XXXXXXXXX (Personal)"),
    NAGAD("Nagad", "01XXXXXXXXX (Personal)"),
    PAYPAL("PayPal", "your-email@example.com"),
    BANK("Bank / Other", "Account No + IFSC / Details");

    companion object {
        fun fromRaw(raw: String): PayoutMethod {
            return entries.firstOrNull { it.name.equals(raw.trim(), ignoreCase = true) } ?: UPI
        }
    }
}

enum class WithdrawalStatus(val label: String) {
    PENDING("Pending"),
    APPROVED("Approved"),
    PAID("Paid"),
    REJECTED("Rejected");

    companion object {
        fun fromRaw(raw: String): WithdrawalStatus {
            return entries.firstOrNull { it.name.equals(raw.trim(), ignoreCase = true) } ?: PENDING
        }
    }
}

@Keep
@IgnoreExtraProperties
data class UserWallet(
    @DocumentId val id: String = "",
    val userId: String = "",
    val email: String = "",
    val displayName: String = "",
    val balanceMicros: Long = 0L,
    val totalEarnedMicros: Long = 0L,
    val totalWithdrawnMicros: Long = 0L,
    val claimedPaidViews: Long = 0L,
    val totalClicksCached: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class WithdrawalRequest(
    @DocumentId val id: String = "",
    val userId: String = "",
    val userEmail: String = "",
    val userName: String = "",
    val amountMicros: Long = 0L,
    val amountDisplay: String = "",
    val payoutMethod: String = PayoutMethod.UPI.name,
    val payoutAccount: String = "",
    val status: String = WithdrawalStatus.PENDING.name,
    val adminNote: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class EarnConfig(
    // Stored in 1/100 of currency unit (e.g., 32000 = ₹320.00 CPM per 1,000 paid views)
    val cpmCents: Long = 32000L,
    // Stored in 1/100 of currency unit (e.g., 5000 = ₹50.00 minimum withdrawal)
    val minWithdrawCents: Long = 5000L,
    val currencySymbol: String = "₹",
    val earnEnabled: Boolean = true,
    val updatedBy: String = AdminAccess.ADMIN_EMAIL,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    /**
     * 1 currency unit = 100,000 micros (1 paisa/cent = 1,000 micros).
     * Because CPM is per 1,000 views: (cpmCents * 1,000 micros) / 1,000 views = cpmCents micros/view.
     */
    val perViewMicros: Long
        get() = cpmCents.coerceIn(100L, 500000L)

    val minWithdrawMicros: Long
        get() = minWithdrawCents.coerceIn(100L, 10000000L) * CENTS_TO_MICROS

    val cpmDisplay: String
        get() = formatCents(cpmCents)

    val perViewDisplay: String
        get() = formatMicrosPrecise(perViewMicros)

    val minWithdrawDisplay: String
        get() = formatCents(minWithdrawCents)

    fun formatMicros(micros: Long): String {
        val symbol = currencySymbol.ifBlank { "₹" }
        val value = micros.toDouble() / MICROS_PER_CURRENCY_UNIT.toDouble()
        return String.format(Locale.US, "%s%.2f", symbol, value)
    }

    fun formatMicrosPrecise(micros: Long): String {
        val symbol = currencySymbol.ifBlank { "₹" }
        val value = micros.toDouble() / MICROS_PER_CURRENCY_UNIT.toDouble()
        return if (micros in 1L..999L) {
            String.format(Locale.US, "%s%.4f", symbol, value)
        } else {
            String.format(Locale.US, "%s%.2f", symbol, value)
        }
    }

    fun formatCents(cents: Long): String {
        val symbol = currencySymbol.ifBlank { "₹" }
        val value = cents.toDouble() / 100.0
        return String.format(Locale.US, "%s%.2f", symbol, value)
    }

    companion object {
        const val CENTS_TO_MICROS = 1_000L
        const val MICROS_PER_CURRENCY_UNIT = 100_000L

        fun parseCurrencyInputToCents(raw: String): Long? {
            val cleaned = raw.trim().replace(",", "")
            if (cleaned.isEmpty()) return null
            return try {
                val bd = BigDecimal(cleaned)
                if (bd < BigDecimal.ZERO) return null
                bd.multiply(BigDecimal(100)).setScale(0, RoundingMode.DOWN).longValueExact()
            } catch (_: Exception) {
                null
            }
        }

        fun parseCurrencyInputToMicros(raw: String): Long? {
            val cents = parseCurrencyInputToCents(raw) ?: return null
            return cents * CENTS_TO_MICROS
        }

        fun formatInputAmount(micros: Long): String {
            val cents = (micros / CENTS_TO_MICROS).coerceAtLeast(0L)
            return String.format(Locale.US, "%.2f", cents / 100.0)
        }
    }
}
