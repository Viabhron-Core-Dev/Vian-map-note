package com.example.ui.expense

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.expense.ExpenseCategories
import com.example.data.expense.ExpenseCurrencyCatalog
import com.example.data.expense.ExpenseDateUtils
import com.example.data.expense.ExpenseDraftItemInput
import com.example.data.expense.ExpenseMeasurementType
import com.example.data.expense.ExpenseMoneyFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExpenseComposerScreen(
    state: ExpenseComposerState,
    pastShopNames: List<String>,
    onClose: () -> Unit,
    onSave: () -> Unit,
    onNameChange: (String) -> Unit,
    onOpenDatePicker: () -> Unit,
    onDismissDatePicker: () -> Unit,
    onSelectDateMillis: (Long) -> Unit,
    onShopChange: (String) -> Unit,
    onOpenPlacePicker: () -> Unit,
    onUnlinkPlace: () -> Unit,
    onOpenAddProduct: () -> Unit,
    onRemoveItem: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val currency = remember(state.currencyCode, state.currencyMinorDigits) {
        ExpenseCurrencyCatalog.resolve(state.currencyCode, state.currencyMinorDigits)
    }
    var showShopSuggestions by remember { mutableStateOf(false) }
    val filteredShopSuggestions = remember(state.shopName, pastShopNames) {
        val query = state.shopName.trim().lowercase()
        pastShopNames
            .filter { shop ->
                val lower = shop.lowercase()
                (query.isEmpty() || lower.contains(query)) && lower != query
            }
            .take(5)
    }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag("expense_composer_screen"),
        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = ExpenseEmeraldDarkCard,
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White
                ),
                navigationIcon = {
                    IconButton(
                        onClick = onClose,
                        enabled = !state.isSaving,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("expense_composer_close")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(id = R.string.expense_composer_close_cd)
                        )
                    }
                },
                title = {
                    Text(
                        text = stringResource(id = R.string.expense_composer_title),
                        fontWeight = FontWeight.Bold
                    )
                },
                actions = {
                    TextButton(
                        onClick = onSave,
                        enabled = state.items.isNotEmpty() && !state.isSaving,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("expense_composer_save")
                    ) {
                        Text(
                            text = stringResource(id = R.string.expense_composer_create_action),
                            fontWeight = FontWeight.ExtraBold,
                            color = if (state.items.isNotEmpty() && !state.isSaving) {
                                ExpenseAmberHighlight
                            } else {
                                Color.White.copy(alpha = 0.35f)
                            }
                        )
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = onOpenAddProduct,
                containerColor = ExpenseEmeraldPrimary,
                contentColor = Color.White,
                shape = CircleShape,
                modifier = Modifier.testTag("expense_composer_fab_add_product")
            ) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = stringResource(id = R.string.expense_add_product_action)
                )
            }
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item(key = "composer_metadata_card") {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        OutlinedTextField(
                            value = state.name,
                            onValueChange = onNameChange,
                            singleLine = true,
                            label = { Text(stringResource(id = R.string.expense_composer_name_label)) },
                            placeholder = { Text(stringResource(id = R.string.expense_composer_name_placeholder)) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("expense_composer_name_input")
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                onClick = onOpenDatePicker,
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 56.dp)
                                    .testTag("expense_composer_date_button")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.CalendarToday,
                                        contentDescription = null,
                                        tint = ExpenseEmeraldPrimary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Column {
                                        Text(
                                            text = stringResource(id = R.string.expense_composer_date_label),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Text(
                                            text = ExpenseDateUtils.formatFullDate(state.dateIso),
                                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                }
                            }

                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = ExpenseEmeraldTint,
                                border = BorderStroke(1.dp, ExpenseEmeraldBorder),
                                modifier = Modifier
                                    .heightIn(min = 56.dp)
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center
                                ) {
                                    Text(
                                        text = stringResource(id = R.string.expense_composer_currency_label),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = ExpenseEmeraldPrimary
                                    )
                                    Text(
                                        text = "${currency.symbol} ${currency.code}",
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                        color = ExpenseEmeraldDarkCard,
                                        modifier = Modifier.testTag("expense_composer_currency_badge")
                                    )
                                }
                            }
                        }

                        Column(modifier = Modifier.fillMaxWidth()) {
                            OutlinedTextField(
                                value = state.shopName,
                                onValueChange = {
                                    onShopChange(it)
                                    showShopSuggestions = true
                                },
                                singleLine = true,
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Default.Storefront,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                },
                                label = { Text(stringResource(id = R.string.expense_composer_shop_label)) },
                                placeholder = { Text(stringResource(id = R.string.expense_composer_shop_placeholder)) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("expense_composer_shop_input")
                            )

                            if (showShopSuggestions && filteredShopSuggestions.isNotEmpty()) {
                                Spacer(modifier = Modifier.height(6.dp))
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("expense_shop_suggestions_list")
                                ) {
                                    Column(modifier = Modifier.fillMaxWidth()) {
                                        filteredShopSuggestions.forEachIndexed { idx, shop ->
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clickable {
                                                        onShopChange(shop)
                                                        showShopSuggestions = false
                                                    }
                                                    .padding(horizontal = 14.dp, vertical = 12.dp)
                                                    .testTag("expense_shop_suggestion_$idx"),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Storefront,
                                                    contentDescription = null,
                                                    tint = ExpenseEmeraldPrimary,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                                Spacer(modifier = Modifier.width(8.dp))
                                                Text(
                                                    text = shop,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    color = MaterialTheme.colorScheme.onSurface
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Optional Saved Map Place link (pure Room lookup — zero MapLibre activation)
                        if (state.linkedPlaceId != null && !state.linkedPlaceName.isNullOrBlank()) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = ExpenseEmeraldTint,
                                border = BorderStroke(1.dp, ExpenseEmeraldBorder),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("expense_composer_linked_place_chip")
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Place,
                                        contentDescription = null,
                                        tint = ExpenseEmeraldPrimary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = stringResource(id = R.string.expense_linked_place_label),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = ExpenseEmeraldPrimary
                                        )
                                        Text(
                                            text = state.linkedPlaceName,
                                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                            color = ExpenseEmeraldDarkCard,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    TextButton(
                                        onClick = onOpenPlacePicker,
                                        modifier = Modifier.testTag("expense_composer_change_place_button")
                                    ) {
                                        Text(
                                            text = stringResource(id = R.string.expense_change_place_action),
                                            color = ExpenseEmeraldPrimary
                                        )
                                    }
                                    IconButton(
                                        onClick = onUnlinkPlace,
                                        modifier = Modifier
                                            .size(48.dp)
                                            .testTag("expense_composer_unlink_place_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Close,
                                            contentDescription = stringResource(id = R.string.expense_unlink_place_cd),
                                            tint = ExpenseEmeraldDarkCard,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        } else {
                            OutlinedButton(
                                onClick = onOpenPlacePicker,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("expense_composer_link_place_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Place,
                                    contentDescription = null,
                                    tint = ExpenseEmeraldPrimary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = stringResource(id = R.string.expense_link_saved_place_action),
                                    color = ExpenseEmeraldPrimary,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }

                        state.errorMessage?.let { error ->
                            Text(
                                text = error,
                                style = MaterialTheme.typography.bodySmall,
                                color = ExpenseDestructiveRed,
                                modifier = Modifier.testTag("expense_composer_error")
                            )
                        }
                    }
                }
            }

            item(key = "composer_items_header") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = if (state.items.isEmpty()) {
                            stringResource(id = R.string.expense_composer_products_heading)
                        } else {
                            stringResource(id = R.string.expense_composer_items_count_heading, state.items.size)
                        },
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 1.2.sp
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (state.items.isNotEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = ExpenseEmeraldTint,
                            border = BorderStroke(1.dp, ExpenseEmeraldBorder)
                        ) {
                            Text(
                                text = stringResource(
                                    id = R.string.expense_composer_total_label,
                                    state.formattedRunningTotal
                                ),
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.ExtraBold),
                                color = ExpenseEmeraldDarkCard,
                                modifier = Modifier
                                    .padding(horizontal = 12.dp, vertical = 6.dp)
                                    .testTag("expense_composer_running_total")
                            )
                        }
                    }
                }
            }

            if (state.items.isEmpty()) {
                item(key = "composer_empty_receipt") {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("expense_composer_empty_receipt")
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 24.dp, vertical = 28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(ExpenseEmeraldTint),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Outlined.ReceiptLong,
                                    contentDescription = null,
                                    tint = ExpenseEmeraldPrimary,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                            Spacer(modifier = Modifier.height(12.dp))
                            Text(
                                text = stringResource(id = R.string.expense_receipt_empty_title),
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = stringResource(id = R.string.expense_receipt_empty_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            Button(
                                onClick = onOpenAddProduct,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = ExpenseEmeraldPrimary,
                                    contentColor = Color.White
                                ),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("expense_composer_empty_add_product")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Add,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = stringResource(id = R.string.expense_add_product_action),
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
            } else {
                items(
                    items = state.items,
                    key = { it.tempId }
                ) { item ->
                    ExpenseDraftItemCard(
                        item = item,
                        currencyCode = state.currencyCode,
                        currencyMinorDigits = state.currencyMinorDigits,
                        onRemove = { onRemoveItem(item.tempId) }
                    )
                }

                item(key = "composer_add_another") {
                    OutlinedButton(
                        onClick = onOpenAddProduct,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .testTag("expense_composer_inline_add_product")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = null,
                            tint = ExpenseEmeraldPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(id = R.string.expense_add_another_product_action),
                            color = ExpenseEmeraldPrimary,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }

    if (state.showDatePicker) {
        val initialMillis = remember(state.dateIso) {
            ExpenseDateUtils.utcStartOfDayMillis(state.dateIso)
        }
        val pickerState = rememberDatePickerState(initialSelectedDateMillis = initialMillis)
        DatePickerDialog(
            onDismissRequest = onDismissDatePicker,
            confirmButton = {
                TextButton(
                    onClick = {
                        pickerState.selectedDateMillis?.let(onSelectDateMillis)
                            ?: onDismissDatePicker()
                    }
                ) {
                    Text(stringResource(id = R.string.notes_action_ok))
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissDatePicker) {
                    Text(stringResource(id = R.string.notes_action_cancel))
                }
            }
        ) {
            DatePicker(state = pickerState)
        }
    }
}

@Composable
private fun ExpenseDraftItemCard(
    item: ExpenseDraftItemInput,
    currencyCode: String,
    currencyMinorDigits: Int,
    onRemove: () -> Unit
) {
    val meta = remember(item) {
        buildList {
            if (item.subcategory.isNotBlank()) add(item.subcategory)
            when (item.measurementType) {
                ExpenseMeasurementType.QUANTITY -> {
                    val qty = item.quantityCount ?: 1
                    if (qty > 1) add("$qty pcs")
                }
                ExpenseMeasurementType.WEIGHT,
                ExpenseMeasurementType.LITRES -> {
                    if (item.measurementLabel.isNotBlank()) add(item.measurementLabel)
                }
            }
            if (item.comments.isNotBlank()) add(item.comments)
        }.joinToString(" • ")
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("expense_draft_item_${item.tempId}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                Text(text = ExpenseCategories.iconFor(item.category), fontSize = 18.sp)
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.itemName,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (meta.isNotEmpty()) {
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(modifier = Modifier.width(8.dp))

            Text(
                text = ExpenseMoneyFormatter.formatMinorUnits(
                    minorUnits = item.priceMinorUnits,
                    currencyCode = currencyCode,
                    minorDigits = currencyMinorDigits
                ),
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.ExtraBold),
                color = MaterialTheme.colorScheme.onSurface
            )

            IconButton(
                onClick = onRemove,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("expense_draft_item_remove_${item.tempId}")
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = stringResource(id = R.string.expense_delete_item_cd, item.itemName),
                    tint = ExpenseDestructiveRed,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}
