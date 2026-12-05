package com.example.ui.expense

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.Storefront
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.expense.ExpenseCurrencyCatalog
import com.example.data.expense.ExpenseDateUtils
import com.example.data.expense.ExpenseDraftItemInput
import com.example.data.expense.ExpenseMoneyFormatter
import java.util.Locale

private val ComposerDestructiveRed = Color(0xFFB3261E)
private val ComposerEmeraldPrimary = Color(0xFF0F766E)
private val ComposerEmeraldTint = Color(0xFFE6F4F1)
private val ComposerSideBySideMinWidth = 340.dp

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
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
    val formattedRunningTotal = state.formattedRunningTotal
    val matchingShops = remember(state.shopName, pastShopNames) {
        val query = state.shopName.trim().lowercase(Locale.US)
        pastShopNames
            .filter { shop ->
                if (query.isEmpty()) true
                else shop.lowercase(Locale.US).contains(query) && !shop.equals(state.shopName.trim(), ignoreCase = true)
            }
            .take(5)
    }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag("expense_composer_screen"),
        containerColor = MaterialTheme.colorScheme.surface,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            Column(modifier = Modifier.testTag("expense_composer_top_bar")) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        titleContentColor = MaterialTheme.colorScheme.onSurface
                    ),
                    navigationIcon = {
                        IconButton(
                            onClick = onClose,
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
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    actions = {
                        TextButton(
                            onClick = onSave,
                            enabled = !state.isSaving,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("expense_composer_save")
                        ) {
                            Text(
                                text = stringResource(id = R.string.expense_composer_create_action),
                                color = if (state.isSaving) {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                } else {
                                    ComposerEmeraldPrimary
                                },
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                )
                HorizontalDivider(thickness = 0.75.dp, color = MaterialTheme.colorScheme.outlineVariant)
            }
        },
        bottomBar = {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = 2.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("expense_composer_bottom_bar")
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    HorizontalDivider(thickness = 0.75.dp, color = MaterialTheme.colorScheme.outlineVariant)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .windowInsetsPadding(
                                WindowInsets.ime
                                    .union(WindowInsets.navigationBars)
                                    .only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)
                            )
                            .padding(horizontal = 16.dp, vertical = 10.dp)
                    ) {
                        Button(
                            onClick = onOpenAddProduct,
                            enabled = !state.isSaving,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = ComposerEmeraldPrimary,
                                contentColor = Color.White
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("expense_composer_add_product_button")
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
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .testTag("expense_composer_list"),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            state.errorMessage?.let { error ->
                item(key = "composer_error") {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = ComposerDestructiveRed.copy(alpha = 0.08f),
                        border = BorderStroke(1.dp, ComposerDestructiveRed.copy(alpha = 0.25f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("expense_composer_error")
                    ) {
                        Text(
                            text = error,
                            style = MaterialTheme.typography.bodySmall,
                            color = ComposerDestructiveRed,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                }
            }

            // 1. Outing Details — compact, scannable, no heavy decorative card wrapper
            item(key = "composer_outing_details") {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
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

                    BoxWithConstraints(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("expense_composer_date_shop_container")
                    ) {
                        val sideBySide = maxWidth >= ComposerSideBySideMinWidth
                        if (sideBySide) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                ComposerDateSelectorField(
                                    dateIso = state.dateIso,
                                    onClick = onOpenDatePicker,
                                    modifier = Modifier.weight(0.44f)
                                )
                                ComposerShopInputField(
                                    shopName = state.shopName,
                                    onShopChange = onShopChange,
                                    modifier = Modifier.weight(0.56f)
                                )
                            }
                        } else {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                ComposerDateSelectorField(
                                    dateIso = state.dateIso,
                                    onClick = onOpenDatePicker,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                ComposerShopInputField(
                                    shopName = state.shopName,
                                    onShopChange = onShopChange,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }

                    if (matchingShops.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            matchingShops.forEachIndexed { idx, shop ->
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                                    modifier = Modifier
                                        .clickable { onShopChange(shop) }
                                        .testTag("expense_shop_suggestion_$idx")
                                ) {
                                    Text(
                                        text = shop,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                    )
                                }
                            }
                        }
                    }

                    // Compact single-row metadata strip: Currency + Optional Linked Saved Map Place
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = ComposerEmeraldTint,
                            modifier = Modifier
                                .heightIn(min = 36.dp)
                                .semantics(mergeDescendants = true) {}
                                .testTag("expense_composer_currency_badge")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${currency.symbol} ${currency.code}",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = ComposerEmeraldPrimary,
                                    maxLines = 1
                                )
                            }
                        }

                        if (state.linkedPlaceId != null && !state.linkedPlaceName.isNullOrBlank()) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = ComposerEmeraldTint.copy(alpha = 0.7f),
                                border = BorderStroke(1.dp, ComposerEmeraldPrimary.copy(alpha = 0.28f)),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 36.dp)
                                    .clickable(onClick = onOpenPlacePicker)
                                    .testTag("expense_composer_linked_place_chip")
                            ) {
                                Row(
                                    modifier = Modifier.padding(start = 10.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Place,
                                        contentDescription = null,
                                        tint = ComposerEmeraldPrimary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = state.linkedPlaceName,
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                        color = ComposerEmeraldPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    IconButton(
                                        onClick = onUnlinkPlace,
                                        modifier = Modifier
                                            .size(32.dp)
                                            .testTag("expense_composer_unlink_place_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Close,
                                            contentDescription = stringResource(id = R.string.expense_unlink_place_cd),
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }
                        } else {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = Color.Transparent,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 36.dp)
                                    .clickable(onClick = onOpenPlacePicker)
                                    .testTag("expense_composer_link_place_button")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Place,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = stringResource(id = R.string.expense_link_saved_place_action),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 2. Products Section Heading + Running Total
            item(key = "composer_products_header") {
                Column(modifier = Modifier.fillMaxWidth()) {
                    HorizontalDivider(thickness = 0.75.dp, color = MaterialTheme.colorScheme.outlineVariant)
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (state.items.isEmpty()) {
                                stringResource(id = R.string.expense_composer_products_heading)
                            } else {
                                stringResource(id = R.string.expense_composer_items_count_heading, state.items.size)
                            },
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (state.items.isNotEmpty()) {
                            Text(
                                text = stringResource(id = R.string.expense_composer_total_label, formattedRunningTotal),
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = ComposerEmeraldPrimary,
                                modifier = Modifier.testTag("expense_composer_running_total")
                            )
                        }
                    }
                }
            }

            // 3. Products List or Compact Empty State (no duplicate Add Product button)
            if (state.items.isEmpty()) {
                item(key = "composer_empty_products") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                                shape = RoundedCornerShape(10.dp)
                            )
                            .padding(horizontal = 16.dp, vertical = 20.dp)
                            .testTag("expense_composer_empty_items"),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = stringResource(id = R.string.expense_receipt_empty_title),
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = stringResource(id = R.string.expense_receipt_empty_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                itemsIndexed(
                    items = state.items,
                    key = { _, item -> item.tempId }
                ) { index, item ->
                    Column(modifier = Modifier.fillMaxWidth()) {
                        ComposerDraftProductRow(
                            item = item,
                            currencyCode = state.currencyCode,
                            currencyMinorDigits = state.currencyMinorDigits,
                            onRemove = { onRemoveItem(item.tempId) }
                        )
                        if (index < state.items.lastIndex) {
                            HorizontalDivider(
                                thickness = 0.5.dp,
                                color = MaterialTheme.colorScheme.outlineVariant
                            )
                        }
                    }
                }
            }
        }
    }

    if (state.showDatePicker) {
        val initialMillis = remember(state.dateIso) {
            ExpenseDateUtils.utcStartOfDayMillis(state.dateIso)
        }
        val datePickerState = rememberDatePickerState(initialSelectedDateMillis = initialMillis)
        DatePickerDialog(
            onDismissRequest = onDismissDatePicker,
            modifier = Modifier.testTag("expense_date_picker_dialog"),
            confirmButton = {
                TextButton(
                    onClick = {
                        val selected = datePickerState.selectedDateMillis ?: initialMillis
                        if (selected != null) {
                            onSelectDateMillis(selected)
                        } else {
                            onDismissDatePicker()
                        }
                    },
                    modifier = Modifier.testTag("expense_date_picker_confirm")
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
            DatePicker(state = datePickerState)
        }
    }
}

@Composable
private fun ComposerDateSelectorField(
    dateIso: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(4.dp),
        color = Color.Transparent,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = modifier
            .heightIn(min = 48.dp)
            .clickable(onClick = onClick)
            .testTag("expense_composer_date_button")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Outlined.CalendarToday,
                contentDescription = null,
                tint = ComposerEmeraldPrimary,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(id = R.string.expense_composer_date_label),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
                Text(
                    text = ExpenseDateUtils.formatFullDate(dateIso),
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun ComposerShopInputField(
    shopName: String,
    onShopChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    OutlinedTextField(
        value = shopName,
        onValueChange = onShopChange,
        singleLine = true,
        label = { Text(stringResource(id = R.string.expense_composer_shop_label)) },
        placeholder = { Text(stringResource(id = R.string.expense_composer_shop_placeholder)) },
        leadingIcon = {
            Icon(
                imageVector = Icons.Outlined.Storefront,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
        },
        modifier = modifier.testTag("expense_composer_shop_input")
    )
}

@Composable
private fun ComposerDraftProductRow(
    item: ExpenseDraftItemInput,
    currencyCode: String,
    currencyMinorDigits: Int,
    onRemove: () -> Unit
) {
    val formattedPrice = remember(item.priceMinorUnits, currencyCode, currencyMinorDigits) {
        ExpenseMoneyFormatter.formatMinorUnits(item.priceMinorUnits, currencyCode, currencyMinorDigits)
    }
    val detailLine = remember(item.measurementLabel, item.category, item.subcategory) {
        val categoryPart = if (item.subcategory.isNotBlank()) {
            "${item.category} · ${item.subcategory}"
        } else {
            item.category
        }
        listOf(item.measurementLabel, categoryPart)
            .filter { it.isNotBlank() }
            .joinToString("  •  ")
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp)
            .testTag("expense_draft_item_${item.tempId}"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.itemName,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (detailLine.isNotEmpty()) {
                Text(
                    text = detailLine,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (item.comments.isNotBlank()) {
                Text(
                    text = item.comments,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = formattedPrice,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurface
        )
        IconButton(
            onClick = onRemove,
            modifier = Modifier
                .size(48.dp)
                .testTag("expense_draft_remove_${item.tempId}")
        ) {
            Icon(
                imageVector = Icons.Outlined.DeleteOutline,
                contentDescription = stringResource(id = R.string.expense_delete_item_cd, item.itemName),
                tint = ComposerDestructiveRed
            )
        }
    }
}
