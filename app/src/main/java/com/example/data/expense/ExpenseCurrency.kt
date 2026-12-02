package com.example.data.expense

import java.math.BigDecimal
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Currency
import java.util.Locale

data class SupportedExpenseCurrency(
    val code: String,
    val symbol: String,
    val displayName: String,
    val minorDigits: Int,
    val usesTrailingSpace: Boolean = false
) {
    val labelWithSymbol: String
        get() = if (symbol == code) "$code — $displayName" else "$symbol $code — $displayName"
}

data class MonthlyCurrencyTotal(
    val currencyCode: String,
    val minorDigits: Int,
    val totalMinorUnits: Long,
    val outingCount: Int
) {
    val formattedTotal: String
        get() = ExpenseMoneyFormatter.formatMinorUnits(
            minorUnits = totalMinorUnits,
            currencyCode = currencyCode,
            minorDigits = minorDigits
        )
}

object ExpenseCurrencyCatalog {
    const val DEFAULT_CODE = "INR"

    val supportedCurrencies: List<SupportedExpenseCurrency> = listOf(
        SupportedExpenseCurrency(
            code = "INR",
            symbol = "₹",
            displayName = "Indian Rupee",
            minorDigits = 2
        ),
        SupportedExpenseCurrency(
            code = "USD",
            symbol = "$",
            displayName = "US Dollar",
            minorDigits = 2
        ),
        SupportedExpenseCurrency(
            code = "EUR",
            symbol = "€",
            displayName = "Euro",
            minorDigits = 2
        ),
        SupportedExpenseCurrency(
            code = "GBP",
            symbol = "£",
            displayName = "British Pound",
            minorDigits = 2
        ),
        SupportedExpenseCurrency(
            code = "JPY",
            symbol = "¥",
            displayName = "Japanese Yen",
            minorDigits = 0
        ),
        SupportedExpenseCurrency(
            code = "KRW",
            symbol = "₩",
            displayName = "South Korean Won",
            minorDigits = 0
        ),
        SupportedExpenseCurrency(
            code = "AED",
            symbol = "AED",
            displayName = "UAE Dirham",
            minorDigits = 2,
            usesTrailingSpace = true
        ),
        SupportedExpenseCurrency(
            code = "AUD",
            symbol = "A$",
            displayName = "Australian Dollar",
            minorDigits = 2
        ),
        SupportedExpenseCurrency(
            code = "CAD",
            symbol = "C$",
            displayName = "Canadian Dollar",
            minorDigits = 2
        ),
        SupportedExpenseCurrency(
            code = "SGD",
            symbol = "S$",
            displayName = "Singapore Dollar",
            minorDigits = 2
        ),
        SupportedExpenseCurrency(
            code = "CHF",
            symbol = "CHF",
            displayName = "Swiss Franc",
            minorDigits = 2,
            usesTrailingSpace = true
        ),
        SupportedExpenseCurrency(
            code = "KWD",
            symbol = "KWD",
            displayName = "Kuwaiti Dinar",
            minorDigits = 3,
            usesTrailingSpace = true
        )
    )

    private val byCode: Map<String, SupportedExpenseCurrency> =
        supportedCurrencies.associateBy { it.code }

    fun normalizeCode(raw: String?): String {
        val cleaned = raw?.trim()?.uppercase(Locale.US)
        return if (cleaned != null && cleaned.length == 3 && cleaned.all { it in 'A'..'Z' }) {
            cleaned
        } else {
            DEFAULT_CODE
        }
    }

    fun isSupportedCode(raw: String?): Boolean {
        val normalized = raw?.trim()?.uppercase(Locale.US) ?: return false
        return byCode.containsKey(normalized)
    }

    fun resolve(code: String, fallbackMinorDigits: Int? = null): SupportedExpenseCurrency {
        val normalized = normalizeCode(code)
        byCode[normalized]?.let { return it }

        val jvmCurrency = runCatching { Currency.getInstance(normalized) }.getOrNull()
        val resolvedDigits = (fallbackMinorDigits
            ?: jvmCurrency?.defaultFractionDigits?.takeIf { it in 0..3 }
            ?: 2).coerceIn(0, 3)
        val resolvedSymbol = jvmCurrency?.getSymbol(Locale.US)
            ?.takeIf { it.isNotBlank() }
            ?: normalized
        val usesSpace = resolvedSymbol.length > 2 && resolvedSymbol.all { it.isLetter() }
        return SupportedExpenseCurrency(
            code = normalized,
            symbol = resolvedSymbol,
            displayName = jvmCurrency?.getDisplayName(Locale.US) ?: normalized,
            minorDigits = resolvedDigits,
            usesTrailingSpace = usesSpace
        )
    }
}

object ExpenseMoneyFormatter {
    const val MAX_MINOR_UNITS = 999_999_999_999L

    fun parseMajorInputToMinorUnits(
        rawInput: String,
        currencyCode: String,
        minorDigitsOverride: Int? = null
    ): Result<Long> {
        val currency = ExpenseCurrencyCatalog.resolve(currencyCode, minorDigitsOverride)
        val digits = (minorDigitsOverride ?: currency.minorDigits).coerceIn(0, 3)
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) {
            return Result.failure(IllegalArgumentException("Enter a price"))
        }
        if (trimmed.startsWith("-")) {
            return Result.failure(IllegalArgumentException("Price cannot be negative"))
        }
        val decimalRegex = Regex("^\\d+(\\.\\d+)?$|^\\.\\d+$")
        if (!decimalRegex.matches(trimmed)) {
            return Result.failure(IllegalArgumentException("Enter a valid numeric price"))
        }

        val dotIndex = trimmed.indexOf('.')
        if (dotIndex >= 0) {
            val fractionLength = trimmed.length - dotIndex - 1
            if (digits == 0 && fractionLength > 0) {
                return Result.failure(
                    IllegalArgumentException("${currency.code} does not use decimal places")
                )
            }
            if (fractionLength > digits) {
                return Result.failure(
                    IllegalArgumentException(
                        "Enter at most $digits decimal ${if (digits == 1) "place" else "places"} for ${currency.code}"
                    )
                )
            }
        }

        return try {
            val scaled = BigDecimal(trimmed).movePointRight(digits)
            val minor = scaled.longValueExact()
            if (minor < 0L || minor > MAX_MINOR_UNITS) {
                Result.failure(IllegalArgumentException("Price is out of supported range"))
            } else {
                Result.success(minor)
            }
        } catch (_: Throwable) {
            Result.failure(IllegalArgumentException("Enter a valid numeric price"))
        }
    }

    fun formatMinorUnits(
        minorUnits: Long,
        currencyCode: String,
        minorDigits: Int? = null
    ): String {
        val currency = ExpenseCurrencyCatalog.resolve(currencyCode, minorDigits)
        val digits = (minorDigits ?: currency.minorDigits).coerceIn(0, 3)
        val isNegative = minorUnits < 0L
        val absMinor = if (minorUnits == Long.MIN_VALUE) Long.MAX_VALUE else kotlin.math.abs(minorUnits)
        val decimal = BigDecimal.valueOf(absMinor, digits)

        val pattern = when (digits) {
            0 -> "#,##0"
            1 -> "#,##0.0"
            2 -> "#,##0.00"
            else -> "#,##0.000"
        }
        val formatter = DecimalFormat(pattern, DecimalFormatSymbols(Locale.US))
        val formattedNumber = formatter.format(decimal)
        val prefix = if (currency.usesTrailingSpace) "${currency.symbol} " else currency.symbol
        return if (isNegative) "-$prefix$formattedNumber" else "$prefix$formattedNumber"
    }

    fun aggregateMonthlyTotals(
        outings: List<ExpenseOuting>,
        preferredCurrencyCode: String
    ): List<MonthlyCurrencyTotal> {
        if (outings.isEmpty()) return emptyList()
        val normalizedPreferred = ExpenseCurrencyCatalog.normalizeCode(preferredCurrencyCode)
        return outings
            .groupBy { ExpenseCurrencyCatalog.normalizeCode(it.currencyCode) }
            .map { (code, group) ->
                val digits = group.first().currencyMinorDigits.coerceIn(0, 3)
                MonthlyCurrencyTotal(
                    currencyCode = code,
                    minorDigits = digits,
                    totalMinorUnits = group.sumOf { it.totalMinorUnits },
                    outingCount = group.size
                )
            }
            .sortedWith(
                compareByDescending<MonthlyCurrencyTotal> { it.currencyCode == normalizedPreferred }
                    .thenByDescending { it.outingCount }
                    .thenBy { it.currencyCode }
            )
    }
}
