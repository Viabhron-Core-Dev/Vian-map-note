package com.example.data.expense

import com.example.data.db.ExpenseItemEntity
import com.example.data.db.ExpenseOutingEntity
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.GregorianCalendar
import java.util.Locale
import java.util.TimeZone

enum class ExpenseMeasurementType(val storageValue: String, val label: String) {
    QUANTITY(ExpenseItemEntity.MEASUREMENT_QUANTITY, "Pieces"),
    WEIGHT(ExpenseItemEntity.MEASUREMENT_WEIGHT, "Weight (kg)"),
    LITRES(ExpenseItemEntity.MEASUREMENT_LITRES, "Litres (L)");

    companion object {
        fun fromStorage(raw: String?): ExpenseMeasurementType =
            entries.firstOrNull { it.storageValue == raw } ?: QUANTITY
    }
}

data class MeasurementPreset(
    val label: String,
    val numericValue: Double?,
    val isCustom: Boolean = false
)

object ExpenseMeasurements {
    const val CUSTOM_PRESET_LABEL = "Custom"

    val weightPresets: List<MeasurementPreset> = listOf(
        MeasurementPreset("1/4 kg", 0.25),
        MeasurementPreset("1/2 kg", 0.5),
        MeasurementPreset("3/4 kg", 0.75),
        MeasurementPreset("1 kg", 1.0),
        MeasurementPreset(CUSTOM_PRESET_LABEL, null, isCustom = true)
    )

    val litrePresets: List<MeasurementPreset> = listOf(
        MeasurementPreset("1/4 L", 0.25),
        MeasurementPreset("1/2 L", 0.5),
        MeasurementPreset("3/4 L", 0.75),
        MeasurementPreset("1 L", 1.0),
        MeasurementPreset(CUSTOM_PRESET_LABEL, null, isCustom = true)
    )

    fun formatCompactDecimal(value: Double): String {
        val roundedInt = value.toLong()
        return if (value == roundedInt.toDouble()) {
            roundedInt.toString()
        } else {
            String.format(Locale.US, "%.3f", value).trimEnd('0').trimEnd('.')
        }
    }
}

object ExpenseCategories {
    const val DEFAULT_CATEGORY = "Food"
    const val DEFAULT_SUBCATEGORY = "Fresh"

    val categoriesMap: LinkedHashMap<String, List<String>> = linkedMapOf(
        "Food" to listOf("Fresh", "Dry", "Spice", "Snack", "Dine out"),
        "Pharmacy" to listOf("Medicine", "Checkup", "Equipment"),
        "Toiletry" to listOf("Soap", "Toothpaste", "Shampoo", "Detergent", "Other"),
        "Bills" to listOf("Electricity", "Water", "Internet", "Phone", "Rent"),
        "Extra" to listOf("Gifts", "Repairs", "Donation", "Miscellaneous"),
        "Transport" to listOf("Auto", "Uber", "Bus", "Train", "Petrol", "Other"),
        "Electronics" to listOf("Gadget", "Accessory", "Battery", "Service"),
        "Clothes" to listOf("Daily wear", "Office", "Party", "Footwear", "Other"),
        "Hardware/Repair Goods" to listOf("Tools", "Materials", "Electrical", "Plumbing", "Paint", "Other")
    )

    val categoryIcons: Map<String, String> = mapOf(
        "Food" to "🍚",
        "Pharmacy" to "💊",
        "Toiletry" to "🛀",
        "Bills" to "💡",
        "Extra" to "🎁",
        "Transport" to "🚕",
        "Electronics" to "📱",
        "Clothes" to "👕",
        "Hardware/Repair Goods" to "🔧"
    )

    val orderedCategories: List<String> = categoriesMap.keys.toList()

    fun subcategoriesFor(category: String): List<String> =
        categoriesMap[category] ?: listOf("Other")

    fun iconFor(category: String): String =
        categoryIcons[category] ?: "📦"
}

/**
 * Narrow read-only summary of a saved Map Place (UserPlaceEntity) for Expense linking.
 * Deliberately excludes coordinates/geometry so Expense never duplicates spatial data.
 */
data class ExpensePlaceSummary(
    val id: String,
    val name: String,
    val category: String
)

sealed class ExpensePlaceLinkStatus {
    data object None : ExpensePlaceLinkStatus()
    data class Linked(
        val placeId: String,
        val placeName: String,
        val placeCategory: String
    ) : ExpensePlaceLinkStatus()

    data class Unavailable(val placeId: String) : ExpensePlaceLinkStatus()
}

data class ExpenseItemSuggestion(
    val itemName: String,
    val lastCategory: String,
    val lastSubcategory: String
)

data class ExpenseLineItem(
    val id: String,
    val outingId: String,
    val itemName: String,
    val priceMinorUnits: Long,
    val measurementType: ExpenseMeasurementType,
    val quantityCount: Int?,
    val measurementValue: Double?,
    val measurementLabel: String,
    val category: String,
    val subcategory: String,
    val comments: String,
    val sortOrder: Int,
    val isArchived: Boolean,
    val archivedAt: Long?,
    val isDeleted: Boolean,
    val deletedAt: Long?,
    val createdAt: Long,
    val modifiedAt: Long
) {
    val metadataSummary: String
        get() {
            val parts = buildList {
                if (subcategory.isNotBlank()) add(subcategory)
                when (measurementType) {
                    ExpenseMeasurementType.QUANTITY -> {
                        val qty = quantityCount ?: 1
                        if (qty > 1) add("$qty pcs")
                    }
                    ExpenseMeasurementType.WEIGHT,
                    ExpenseMeasurementType.LITRES -> {
                        if (measurementLabel.isNotBlank()) add(measurementLabel)
                    }
                }
                if (comments.isNotBlank()) add(comments)
            }
            return parts.joinToString(" • ")
        }
}

data class ExpenseOuting(
    val id: String,
    val name: String,
    val dateIso: String,
    val shopName: String,
    val mapPlaceId: String?,
    val placeLinkStatus: ExpensePlaceLinkStatus,
    val currencyCode: String,
    val currencyMinorDigits: Int,
    val totalMinorUnits: Long,
    val isArchived: Boolean,
    val archivedAt: Long?,
    val isDeleted: Boolean,
    val deletedAt: Long?,
    val createdAt: Long,
    val modifiedAt: Long,
    val items: List<ExpenseLineItem>
) {
    val displayName: String
        get() = name.ifBlank {
            if (items.size == 1) "1 Item" else "${items.size} Items"
        }

    val displayShop: String
        get() = shopName.ifBlank {
            when (val status = placeLinkStatus) {
                is ExpensePlaceLinkStatus.Linked -> status.placeName
                else -> "Various Shops"
            }
        }

    val formattedTotal: String
        get() = ExpenseMoneyFormatter.formatMinorUnits(
            minorUnits = totalMinorUnits,
            currencyCode = currencyCode,
            minorDigits = currencyMinorDigits
        )
}

data class ExpenseDraftItemInput(
    val tempId: String,
    val itemName: String,
    val priceMinorUnits: Long,
    val measurementType: ExpenseMeasurementType,
    val quantityCount: Int?,
    val measurementValue: Double?,
    val measurementLabel: String,
    val category: String,
    val subcategory: String,
    val comments: String
)

data class ExpenseCreateOutingRequest(
    val name: String,
    val dateIso: String,
    val shopName: String,
    val mapPlaceId: String?,
    val currencyCode: String,
    val items: List<ExpenseDraftItemInput>
)

data class ExpenseBulkActionResult(
    val requestedCount: Int,
    val succeededCount: Int,
    val failedCount: Int
) {
    val hasPartialFailure: Boolean get() = succeededCount > 0 && failedCount > 0
}

/**
 * Pure domain snapshot contract ready to plug into the future shared App Backup & Restore engine.
 * Preserves stable IDs, parent-child links, ISO currency snapshots, and soft Map Place IDs.
 */
data class ExpenseBackupSnapshot(
    val schemaVersion: Int,
    val exportedAtEpochMs: Long,
    val outings: List<ExpenseOutingEntity>,
    val items: List<ExpenseItemEntity>
)

/**
 * API-24-safe year-month value object (avoids java.time.YearMonth API 26 requirement).
 */
data class ExpenseYearMonth(
    val year: Int,
    val month: Int // 1..12
) {
    fun plusMonths(delta: Int): ExpenseYearMonth {
        val totalMonths = year * 12 + (month - 1) + delta
        val nextYear = Math.floorDiv(totalMonths, 12)
        val nextMonth = Math.floorMod(totalMonths, 12) + 1
        return ExpenseYearMonth(nextYear, nextMonth)
    }

    fun minusMonths(delta: Int): ExpenseYearMonth = plusMonths(-delta)
}

object ExpenseDateUtils {
    private val isoRegex = Regex("^(\\d{4})-(\\d{2})-(\\d{2})$")
    private val utcZone: TimeZone = TimeZone.getTimeZone("UTC")

    fun todayIso(): String {
        val cal = Calendar.getInstance()
        return formatIso(
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH) + 1,
            cal.get(Calendar.DAY_OF_MONTH)
        )
    }

    fun currentYearMonth(): ExpenseYearMonth {
        val cal = Calendar.getInstance()
        return ExpenseYearMonth(cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1)
    }

    fun isValidIsoDate(raw: String): Boolean = parseIsoTripleOrNull(raw) != null

    private fun parseIsoTripleOrNull(raw: String): Triple<Int, Int, Int>? {
        val match = isoRegex.matchEntire(raw.trim()) ?: return null
        val year = match.groupValues[1].toIntOrNull() ?: return null
        val month = match.groupValues[2].toIntOrNull() ?: return null
        val day = match.groupValues[3].toIntOrNull() ?: return null
        if (month !in 1..12 || day !in 1..31) return null
        val cal = GregorianCalendar(utcZone).apply {
            isLenient = false
            clear()
            set(year, month - 1, day)
        }
        return try {
            val checkYear = cal.get(Calendar.YEAR)
            val checkMonth = cal.get(Calendar.MONTH) + 1
            val checkDay = cal.get(Calendar.DAY_OF_MONTH)
            if (checkYear == year && checkMonth == month && checkDay == day) {
                Triple(year, month, day)
            } else {
                null
            }
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    fun yearMonthOf(dateIso: String): ExpenseYearMonth? =
        parseIsoTripleOrNull(dateIso)?.let { (y, m, _) -> ExpenseYearMonth(y, m) }

    fun utcStartOfDayMillis(dateIso: String): Long? {
        val (year, month, day) = parseIsoTripleOrNull(dateIso) ?: return null
        return GregorianCalendar(utcZone).apply {
            clear()
            set(year, month - 1, day, 0, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    fun utcMillisToIsoDate(utcMillis: Long): String {
        val cal = GregorianCalendar(utcZone).apply {
            timeInMillis = utcMillis
        }
        return formatIso(
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH) + 1,
            cal.get(Calendar.DAY_OF_MONTH)
        )
    }

    fun formatMonthYear(yearMonth: ExpenseYearMonth): String {
        val cal = GregorianCalendar(utcZone).apply {
            clear()
            set(yearMonth.year, yearMonth.month - 1, 1)
        }
        val fmt = SimpleDateFormat("MMMM yyyy", Locale.US).apply { timeZone = utcZone }
        return fmt.format(cal.time)
    }

    fun formatOutingCardDate(dateIso: String): String {
        val millis = utcStartOfDayMillis(dateIso) ?: return dateIso
        val fmt = SimpleDateFormat("MMM d", Locale.US).apply { timeZone = utcZone }
        return fmt.format(java.util.Date(millis))
    }

    fun formatFullDate(dateIso: String): String {
        val millis = utcStartOfDayMillis(dateIso) ?: return dateIso
        val fmt = SimpleDateFormat("MMM d, yyyy", Locale.US).apply { timeZone = utcZone }
        return fmt.format(java.util.Date(millis))
    }

    private fun formatIso(year: Int, month: Int, day: Int): String =
        String.format(Locale.US, "%04d-%02d-%02d", year, month, day)
}

object ExpenseValidator {
    const val MAX_OUTING_NAME_LENGTH = 100
    const val MAX_SHOP_NAME_LENGTH = 100
    const val MAX_ITEM_NAME_LENGTH = 120
    const val MAX_COMMENT_LENGTH = 240

    fun validateOutingRequest(request: ExpenseCreateOutingRequest): Result<ExpenseCreateOutingRequest> {
        if (!ExpenseDateUtils.isValidIsoDate(request.dateIso)) {
            return Result.failure(IllegalArgumentException("Choose a valid date (YYYY-MM-DD)"))
        }
        if (request.items.isEmpty()) {
            return Result.failure(IllegalArgumentException("Add at least one item before saving"))
        }
        val cleanName = request.name.trim().take(MAX_OUTING_NAME_LENGTH)
        val cleanShop = request.shopName.trim().take(MAX_SHOP_NAME_LENGTH)
        val cleanCurrency = ExpenseCurrencyCatalog.normalizeCode(request.currencyCode)
        val validatedItems = mutableListOf<ExpenseDraftItemInput>()
        for (item in request.items) {
            val cleanItemName = item.itemName.trim().take(MAX_ITEM_NAME_LENGTH)
            if (cleanItemName.isEmpty()) {
                return Result.failure(IllegalArgumentException("Item name cannot be empty"))
            }
            if (item.priceMinorUnits < 0L || item.priceMinorUnits > ExpenseMoneyFormatter.MAX_MINOR_UNITS) {
                return Result.failure(IllegalArgumentException("Item price is out of valid range"))
            }
            validatedItems.add(
                item.copy(
                    itemName = cleanItemName,
                    comments = item.comments.trim().take(MAX_COMMENT_LENGTH)
                )
            )
        }
        val fallbackName = cleanName.ifEmpty {
            if (validatedItems.size == 1) "1 Item" else "${validatedItems.size} Items"
        }
        return Result.success(
            request.copy(
                name = fallbackName,
                dateIso = request.dateIso.trim(),
                shopName = cleanShop,
                mapPlaceId = request.mapPlaceId?.trim()?.takeIf { it.isNotEmpty() },
                currencyCode = cleanCurrency,
                items = validatedItems
            )
        )
    }

    fun validateDraftItem(
        itemName: String,
        priceInput: String,
        currencyCode: String,
        measurementType: ExpenseMeasurementType,
        quantityInput: String,
        weightPresetLabel: String,
        customWeightInput: String,
        litrePresetLabel: String,
        customLitreInput: String,
        category: String,
        subcategory: String,
        comments: String,
        tempId: String
    ): Result<ExpenseDraftItemInput> {
        val cleanName = itemName.trim().take(MAX_ITEM_NAME_LENGTH)
        if (cleanName.isEmpty()) {
            return Result.failure(IllegalArgumentException("Enter an item name"))
        }
        val minorUnits = ExpenseMoneyFormatter.parseMajorInputToMinorUnits(
            rawInput = priceInput,
            currencyCode = currencyCode
        ).getOrElse { return Result.failure(it) }

        var quantityCount: Int? = null
        var measurementValue: Double? = null
        var measurementLabel = ""

        when (measurementType) {
            ExpenseMeasurementType.QUANTITY -> {
                val trimmedQty = quantityInput.trim()
                val parsedQty = if (trimmedQty.isEmpty()) {
                    1
                } else {
                    trimmedQty.toIntOrNull()
                        ?: return Result.failure(IllegalArgumentException("Enter a valid whole number for quantity"))
                }
                if (parsedQty <= 0 || parsedQty > 100_000) {
                    return Result.failure(IllegalArgumentException("Quantity must be at least 1"))
                }
                quantityCount = parsedQty
                measurementLabel = if (parsedQty == 1) "1 pc" else "$parsedQty pcs"
            }
            ExpenseMeasurementType.WEIGHT -> {
                if (weightPresetLabel == ExpenseMeasurements.CUSTOM_PRESET_LABEL) {
                    val parsed = customWeightInput.trim().toDoubleOrNull()
                    if (parsed == null || !parsed.isFinite() || parsed <= 0.0 || parsed > 100_000.0) {
                        return Result.failure(IllegalArgumentException("Enter a valid custom weight in kg"))
                    }
                    measurementValue = parsed
                    measurementLabel = "${ExpenseMeasurements.formatCompactDecimal(parsed)} kg"
                } else {
                    val preset = ExpenseMeasurements.weightPresets.firstOrNull { it.label == weightPresetLabel }
                        ?: ExpenseMeasurements.weightPresets.first { it.label == "1 kg" }
                    measurementValue = preset.numericValue
                    measurementLabel = preset.label
                }
            }
            ExpenseMeasurementType.LITRES -> {
                if (litrePresetLabel == ExpenseMeasurements.CUSTOM_PRESET_LABEL) {
                    val parsed = customLitreInput.trim().toDoubleOrNull()
                    if (parsed == null || !parsed.isFinite() || parsed <= 0.0 || parsed > 100_000.0) {
                        return Result.failure(IllegalArgumentException("Enter a valid custom volume in L"))
                    }
                    measurementValue = parsed
                    measurementLabel = "${ExpenseMeasurements.formatCompactDecimal(parsed)} L"
                } else {
                    val preset = ExpenseMeasurements.litrePresets.firstOrNull { it.label == litrePresetLabel }
                        ?: ExpenseMeasurements.litrePresets.first { it.label == "1 L" }
                    measurementValue = preset.numericValue
                    measurementLabel = preset.label
                }
            }
        }

        val cleanCategory = category.trim().ifEmpty { ExpenseCategories.DEFAULT_CATEGORY }
        val cleanSubcategory = subcategory.trim().ifEmpty {
            ExpenseCategories.subcategoriesFor(cleanCategory).first()
        }

        return Result.success(
            ExpenseDraftItemInput(
                tempId = tempId,
                itemName = cleanName,
                priceMinorUnits = minorUnits,
                measurementType = measurementType,
                quantityCount = quantityCount,
                measurementValue = measurementValue,
                measurementLabel = measurementLabel,
                category = cleanCategory,
                subcategory = cleanSubcategory,
                comments = comments.trim().take(MAX_COMMENT_LENGTH)
            )
        )
    }
}
