package com.example.ui.expense

import android.view.WindowManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import com.example.R
import com.example.data.expense.ExpenseCategories
import com.example.data.expense.ExpenseCurrencyCatalog
import com.example.data.expense.ExpenseDateUtils
import com.example.data.expense.ExpenseItemSuggestion
import com.example.data.expense.ExpenseMeasurementType
import com.example.data.expense.ExpenseMeasurements
import com.example.data.expense.ExpenseOuting
import com.example.data.expense.ExpensePlaceSummary

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExpenseAddProductDialog(
    state: ExpenseAddProductDialogState,
    currencyCode: String,
    currencyMinorDigits: Int,
    pastItemSuggestions: List<ExpenseItemSuggestion>,
    onUpdate: ((ExpenseAddProductDialogState) -> ExpenseAddProductDialogState) -> Unit,
    onApplySuggestion: (ExpenseItemSuggestion) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    hostSafeDrawingInsets: WindowInsets = WindowInsets(0, 0, 0, 0)
) {
    val currency = remember(currencyCode, currencyMinorDigits) {
        ExpenseCurrencyCatalog.resolve(currencyCode, currencyMinorDigits)
    }
    var showSuggestions by remember { mutableStateOf(false) }
    var categoryExpanded by remember { mutableStateOf(false) }
    var subcategoryExpanded by remember { mutableStateOf(false) }

    val matchingSuggestions = remember(state.itemName, pastItemSuggestions) {
        val q = state.itemName.trim().lowercase()
        if (q.isEmpty()) {
            emptyList()
        } else {
            pastItemSuggestions
                .filter { s ->
                    val lower = s.itemName.lowercase()
                    lower.contains(q) && lower != q
                }
                .take(5)
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        val dialogWindow = (LocalView.current.parent as? DialogWindowProvider)?.window
        @Suppress("DEPRECATION")
        SideEffect {
            if (dialogWindow != null) {
                dialogWindow.setLayout(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT
                )
                WindowCompat.setDecorFitsSystemWindows(dialogWindow, false)
                dialogWindow.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
                dialogWindow.statusBarColor = android.graphics.Color.TRANSPARENT
                dialogWindow.navigationBarColor = android.graphics.Color.TRANSPARENT
                ViewCompat.requestApplyInsets(dialogWindow.decorView)
            }
        }
        val effectiveSafeDrawing = WindowInsets.safeDrawing.union(hostSafeDrawingInsets)
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(effectiveSafeDrawing)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            contentAlignment = Alignment.Center
        ) {
            val maxDialogHeight = maxHeight
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                tonalElevation = 2.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 520.dp)
                    .heightIn(max = maxDialogHeight)
                    .testTag("expense_add_product_dialog")
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(id = R.string.expense_add_product_title),
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = stringResource(
                                    id = R.string.expense_add_product_currency_caption,
                                    currency.symbol,
                                    currency.code
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("expense_product_close_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = stringResource(id = R.string.notes_action_cancel),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    HorizontalDivider(thickness = 0.75.dp, color = MaterialTheme.colorScheme.outlineVariant)

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                            .testTag("expense_add_product_scroll_body"),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                    // 1. Item Name + past suggestions
                    Column(modifier = Modifier.fillMaxWidth()) {
                        OutlinedTextField(
                            value = state.itemName,
                            onValueChange = { value ->
                                onUpdate { it.copy(itemName = value) }
                                showSuggestions = true
                            },
                            singleLine = true,
                            label = { Text(stringResource(id = R.string.expense_product_name_label)) },
                            placeholder = { Text(stringResource(id = R.string.expense_product_name_placeholder)) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("expense_product_name_input")
                        )
                        if (showSuggestions && matchingSuggestions.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("expense_item_suggestions_list")
                            ) {
                                Column {
                                    matchingSuggestions.forEachIndexed { idx, suggestion ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable {
                                                    onApplySuggestion(suggestion)
                                                    showSuggestions = false
                                                }
                                                .padding(horizontal = 12.dp, vertical = 10.dp)
                                                .testTag("expense_item_suggestion_$idx"),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text(
                                                text = suggestion.itemName,
                                                style = MaterialTheme.typography.bodyMedium.copy(
                                                    fontWeight = FontWeight.SemiBold
                                                ),
                                                color = MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Surface(
                                                shape = RoundedCornerShape(8.dp),
                                                color = MaterialTheme.colorScheme.surface
                                            ) {
                                                Text(
                                                    text = "${ExpenseCategories.iconFor(suggestion.lastCategory)} ${suggestion.lastCategory}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 2. Price (strictly line total cost)
                    OutlinedTextField(
                        value = state.priceInput,
                        onValueChange = { value -> onUpdate { it.copy(priceInput = value) } },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = if (currency.minorDigits == 0) {
                                KeyboardType.Number
                            } else {
                                KeyboardType.Decimal
                            }
                        ),
                        label = {
                            Text(
                                stringResource(
                                    id = R.string.expense_product_price_label,
                                    currency.symbol
                                )
                            )
                        },
                        supportingText = {
                            Text(stringResource(id = R.string.expense_product_price_helper))
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("expense_product_price_input")
                    )

                    // 3. Measurement Type selector
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = stringResource(id = R.string.expense_product_metric_label),
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            ExpenseMeasurementType.entries.forEach { type ->
                                val selected = state.measurementType == type
                                val tag = when (type) {
                                    ExpenseMeasurementType.QUANTITY -> "expense_metric_quantity"
                                    ExpenseMeasurementType.WEIGHT -> "expense_metric_weight"
                                    ExpenseMeasurementType.LITRES -> "expense_metric_litres"
                                }
                                FilterChip(
                                    selected = selected,
                                    onClick = { onUpdate { it.copy(measurementType = type) } },
                                    label = {
                                        Text(
                                            text = type.label,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            fontSize = 12.sp
                                        )
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = ExpenseEmeraldTint,
                                        selectedLabelColor = ExpenseEmeraldDarkCard
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag(tag)
                                )
                            }
                        }
                    }

                    // 4. Metric Details (Qty OR Weight Presets + Custom OR Litre Presets + Custom)
                    when (state.measurementType) {
                        ExpenseMeasurementType.QUANTITY -> {
                            OutlinedTextField(
                                value = state.quantityInput,
                                onValueChange = { v -> onUpdate { it.copy(quantityInput = v) } },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                label = { Text(stringResource(id = R.string.expense_product_qty_label)) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("expense_product_qty_input")
                            )
                        }
                        ExpenseMeasurementType.WEIGHT -> {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = stringResource(id = R.string.expense_product_weight_option_label),
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    ExpenseMeasurements.weightPresets.forEachIndexed { idx, preset ->
                                        FilterChip(
                                            selected = state.weightPresetLabel == preset.label,
                                            onClick = {
                                                onUpdate { it.copy(weightPresetLabel = preset.label) }
                                            },
                                            label = { Text(preset.label) },
                                            colors = FilterChipDefaults.filterChipColors(
                                                selectedContainerColor = ExpenseEmeraldTint,
                                                selectedLabelColor = ExpenseEmeraldDarkCard
                                            ),
                                            modifier = Modifier.testTag("expense_weight_preset_$idx")
                                        )
                                    }
                                }
                                if (state.weightPresetLabel == ExpenseMeasurements.CUSTOM_PRESET_LABEL) {
                                    OutlinedTextField(
                                        value = state.customWeightInput,
                                        onValueChange = { v -> onUpdate { it.copy(customWeightInput = v) } },
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        label = { Text(stringResource(id = R.string.expense_product_custom_weight_label)) },
                                        placeholder = { Text("e.g. 1.25") },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("expense_product_custom_weight_input")
                                    )
                                }
                            }
                        }
                        ExpenseMeasurementType.LITRES -> {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = stringResource(id = R.string.expense_product_litre_option_label),
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    ExpenseMeasurements.litrePresets.forEachIndexed { idx, preset ->
                                        FilterChip(
                                            selected = state.litrePresetLabel == preset.label,
                                            onClick = {
                                                onUpdate { it.copy(litrePresetLabel = preset.label) }
                                            },
                                            label = { Text(preset.label) },
                                            colors = FilterChipDefaults.filterChipColors(
                                                selectedContainerColor = ExpenseEmeraldTint,
                                                selectedLabelColor = ExpenseEmeraldDarkCard
                                            ),
                                            modifier = Modifier.testTag("expense_litre_preset_$idx")
                                        )
                                    }
                                }
                                if (state.litrePresetLabel == ExpenseMeasurements.CUSTOM_PRESET_LABEL) {
                                    OutlinedTextField(
                                        value = state.customLitreInput,
                                        onValueChange = { v -> onUpdate { it.copy(customLitreInput = v) } },
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        label = { Text(stringResource(id = R.string.expense_product_custom_litre_label)) },
                                        placeholder = { Text("e.g. 1.5") },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("expense_product_custom_litre_input")
                                    )
                                }
                            }
                        }
                    }

                    // 5. Category & Subcategory dropdowns (side-by-side when wide enough, stacked on narrow screens)
                    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                        val stackCategories = maxWidth < 290.dp
                        if (stackCategories) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                ExpenseCategorySelectorField(
                                    category = state.category,
                                    expanded = categoryExpanded,
                                    onExpandedChange = { categoryExpanded = it },
                                    onSelectCategory = { cat ->
                                        val firstSub = ExpenseCategories.subcategoriesFor(cat).first()
                                        onUpdate { it.copy(category = cat, subcategory = firstSub) }
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                ExpenseSubcategorySelectorField(
                                    category = state.category,
                                    subcategory = state.subcategory,
                                    expanded = subcategoryExpanded,
                                    onExpandedChange = { subcategoryExpanded = it },
                                    onSelectSubcategory = { sub ->
                                        onUpdate { it.copy(subcategory = sub) }
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                ExpenseCategorySelectorField(
                                    category = state.category,
                                    expanded = categoryExpanded,
                                    onExpandedChange = { categoryExpanded = it },
                                    onSelectCategory = { cat ->
                                        val firstSub = ExpenseCategories.subcategoriesFor(cat).first()
                                        onUpdate { it.copy(category = cat, subcategory = firstSub) }
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                                ExpenseSubcategorySelectorField(
                                    category = state.category,
                                    subcategory = state.subcategory,
                                    expanded = subcategoryExpanded,
                                    onExpandedChange = { subcategoryExpanded = it },
                                    onSelectSubcategory = { sub ->
                                        onUpdate { it.copy(subcategory = sub) }
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }

                    // 6. Optional Comments
                    OutlinedTextField(
                        value = state.comments,
                        onValueChange = { v -> onUpdate { it.copy(comments = v) } },
                        singleLine = true,
                        label = { Text(stringResource(id = R.string.expense_product_comment_label)) },
                        placeholder = { Text(stringResource(id = R.string.expense_product_comment_placeholder)) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("expense_product_comment_input")
                    )

                    state.errorMessage?.let { error ->
                        Text(
                            text = error,
                            style = MaterialTheme.typography.bodySmall,
                            color = ExpenseDestructiveRed,
                            modifier = Modifier.testTag("expense_product_error")
                        )
                    }
                }

                // 7. Pinned Footer Actions (always reachable above keyboard and navigation bar)
                HorizontalDivider(thickness = 0.75.dp, color = MaterialTheme.colorScheme.outlineVariant)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                        .testTag("expense_add_product_footer"),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("expense_product_cancel_button")
                    ) {
                        Text(stringResource(id = R.string.notes_action_cancel))
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = onConfirm,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ExpenseEmeraldPrimary,
                            contentColor = Color.White
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("expense_product_done_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(id = R.string.expense_product_done_action),
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
    }
}

@Composable
private fun ExpenseCategorySelectorField(
    category: String,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onSelectCategory: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier) {
        OutlinedButton(
            onClick = { onExpandedChange(true) },
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .testTag("expense_product_category_button")
        ) {
            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = Alignment.Start
            ) {
                Text(
                    text = stringResource(id = R.string.expense_product_category_label),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "${ExpenseCategories.iconFor(category)} $category",
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                imageVector = Icons.Default.ArrowDropDown,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { onExpandedChange(false) }
        ) {
            ExpenseCategories.orderedCategories.forEach { cat ->
                DropdownMenuItem(
                    text = { Text("${ExpenseCategories.iconFor(cat)} $cat") },
                    onClick = {
                        onExpandedChange(false)
                        onSelectCategory(cat)
                    },
                    modifier = Modifier.testTag("expense_category_option_$cat")
                )
            }
        }
    }
}

@Composable
private fun ExpenseSubcategorySelectorField(
    category: String,
    subcategory: String,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onSelectSubcategory: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier) {
        OutlinedButton(
            onClick = { onExpandedChange(true) },
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .testTag("expense_product_subcategory_button")
        ) {
            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = Alignment.Start
            ) {
                Text(
                    text = stringResource(id = R.string.expense_product_subcategory_label),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = subcategory,
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                imageVector = Icons.Default.ArrowDropDown,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { onExpandedChange(false) }
        ) {
            ExpenseCategories.subcategoriesFor(category).forEach { sub ->
                DropdownMenuItem(
                    text = { Text(sub) },
                    onClick = {
                        onExpandedChange(false)
                        onSelectSubcategory(sub)
                    },
                    modifier = Modifier.testTag("expense_subcategory_option_$sub")
                )
            }
        }
    }
}

@Composable
fun ExpenseCurrencyPickerDialog(
    selectedCurrencyCode: String,
    onSelectCurrency: (String) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("expense_currency_dialog"),
        title = {
            Text(text = stringResource(id = R.string.expense_currency_dialog_title))
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = stringResource(id = R.string.expense_currency_dialog_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(10.dp))
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp)
                        .testTag("expense_currency_options_list"),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items(
                        items = ExpenseCurrencyCatalog.supportedCurrencies,
                        key = { it.code }
                    ) { currency ->
                        val isSelected = currency.code == selectedCurrencyCode
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectCurrency(currency.code) }
                                .padding(vertical = 6.dp, horizontal = 4.dp)
                                .testTag("expense_currency_option_${currency.code}"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = isSelected,
                                onClick = { onSelectCurrency(currency.code) }
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = currency.labelWithSymbol,
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                    ),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = stringResource(
                                        id = R.string.expense_currency_decimals_caption,
                                        currency.minorDigits
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(stringResource(id = R.string.notes_action_cancel))
            }
        }
    )
}

@Composable
fun ExpenseSavedPlacePickerDialog(
    places: List<ExpensePlaceSummary>,
    linkedPlaceId: String?,
    onSelectPlace: (ExpensePlaceSummary) -> Unit,
    onDismiss: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(places, query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) {
            places
        } else {
            places.filter {
                it.name.lowercase().contains(q) || it.category.lowercase().contains(q)
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("expense_place_picker_dialog"),
        title = {
            Text(text = stringResource(id = R.string.expense_place_picker_title))
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (places.isEmpty()) {
                    Text(
                        text = stringResource(id = R.string.expense_place_picker_empty),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("expense_place_picker_empty_text")
                    )
                } else {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                        placeholder = { Text(stringResource(id = R.string.expense_place_picker_search_hint)) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("expense_place_picker_search")
                    )
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 260.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(
                            items = filtered,
                            key = { it.id }
                        ) { place ->
                            val isSelected = place.id == linkedPlaceId
                            Surface(
                                onClick = { onSelectPlace(place) },
                                shape = RoundedCornerShape(12.dp),
                                color = if (isSelected) ExpenseEmeraldTint else MaterialTheme.colorScheme.surfaceVariant,
                                border = BorderStroke(
                                    width = 1.dp,
                                    color = if (isSelected) ExpenseEmeraldPrimary else MaterialTheme.colorScheme.outlineVariant
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("expense_place_option_${place.id}")
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Place,
                                        contentDescription = null,
                                        tint = ExpenseEmeraldPrimary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = place.name,
                                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = place.category,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    if (isSelected) {
                                        Icon(
                                            imageVector = Icons.Default.Check,
                                            contentDescription = null,
                                            tint = ExpenseEmeraldPrimary
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(stringResource(id = R.string.notes_action_cancel))
            }
        }
    )
}

@Composable
fun ExpenseArchivedOutingsDialog(
    archivedOutings: List<ExpenseOuting>,
    onRestore: (String) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("expense_archived_dialog"),
        title = {
            Text(text = stringResource(id = R.string.expense_archived_dialog_title))
        },
        text = {
            if (archivedOutings.isEmpty()) {
                Text(
                    text = stringResource(id = R.string.expense_archived_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(
                        items = archivedOutings,
                        key = { it.id }
                    ) { outing ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = outing.displayName,
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${ExpenseDateUtils.formatFullDate(outing.dateIso)} • ${outing.formattedTotal}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                TextButton(
                                    onClick = { onRestore(outing.id) },
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("expense_archived_restore_${outing.id}")
                                ) {
                                    Text(
                                        text = stringResource(id = R.string.habits_action_restore),
                                        color = ExpenseEmeraldPrimary,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(stringResource(id = R.string.notes_action_ok))
            }
        }
    )
}

@Composable
fun ExpenseDeleteOutingConfirmDialog(
    outingName: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("expense_delete_outing_dialog"),
        title = { Text(stringResource(id = R.string.expense_delete_outing_title)) },
        text = {
            Text(stringResource(id = R.string.expense_delete_outing_body, outingName))
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(
                    containerColor = ExpenseDestructiveRed,
                    contentColor = Color.White
                ),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("expense_delete_outing_confirm")
            ) {
                Text(stringResource(id = R.string.notes_action_delete))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(stringResource(id = R.string.notes_action_cancel))
            }
        }
    )
}

@Composable
fun ExpenseBulkDeleteConfirmDialog(
    selectedCount: Int,
    isProcessing: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = { if (!isProcessing) onDismiss() },
        modifier = Modifier.testTag("expense_bulk_delete_dialog"),
        title = {
            Text(
                text = if (selectedCount == 1) {
                    stringResource(id = R.string.expense_bulk_delete_title_single)
                } else {
                    stringResource(id = R.string.expense_bulk_delete_title_multiple, selectedCount)
                }
            )
        },
        text = {
            Text(
                text = if (selectedCount == 1) {
                    stringResource(id = R.string.expense_bulk_delete_body_single)
                } else {
                    stringResource(id = R.string.expense_bulk_delete_body_multiple, selectedCount)
                }
            )
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                enabled = !isProcessing,
                colors = ButtonDefaults.buttonColors(
                    containerColor = ExpenseDestructiveRed,
                    contentColor = Color.White
                ),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("expense_bulk_delete_confirm")
            ) {
                Text(stringResource(id = R.string.notes_action_delete))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !isProcessing,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(stringResource(id = R.string.notes_action_cancel))
            }
        }
    )
}

@Composable
fun ExpenseDeleteItemConfirmDialog(
    itemName: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("expense_delete_item_dialog"),
        title = { Text(stringResource(id = R.string.expense_delete_item_title)) },
        text = {
            Text(stringResource(id = R.string.expense_delete_item_body, itemName))
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(
                    containerColor = ExpenseDestructiveRed,
                    contentColor = Color.White
                ),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("expense_delete_item_confirm")
            ) {
                Text(stringResource(id = R.string.notes_action_delete))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(stringResource(id = R.string.notes_action_cancel))
            }
        }
    )
}

@Composable
fun ExpenseDiscardDraftDialog(
    onConfirmDiscard: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("expense_discard_draft_dialog"),
        title = { Text(stringResource(id = R.string.expense_discard_draft_title)) },
        text = { Text(stringResource(id = R.string.expense_discard_draft_body)) },
        confirmButton = {
            Button(
                onClick = onConfirmDiscard,
                colors = ButtonDefaults.buttonColors(
                    containerColor = ExpenseDestructiveRed,
                    contentColor = Color.White
                ),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("expense_discard_draft_confirm")
            ) {
                Text(stringResource(id = R.string.notes_action_discard))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(stringResource(id = R.string.notes_action_cancel))
            }
        }
    )
}
