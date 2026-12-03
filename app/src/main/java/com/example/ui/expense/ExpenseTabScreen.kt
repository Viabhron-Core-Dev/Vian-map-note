package com.example.ui.expense

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.LocationOff
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.expense.ExpenseCategories
import com.example.data.expense.ExpenseDateUtils
import com.example.data.expense.ExpenseLineItem
import com.example.data.expense.ExpenseMoneyFormatter
import com.example.data.expense.ExpenseOuting
import com.example.data.expense.ExpensePlaceLinkStatus
import com.example.data.expense.ExpenseYearMonth
import com.example.data.expense.MonthlyCurrencyTotal

internal val ExpenseEmeraldPrimary = Color(0xFF0F766E)
internal val ExpenseEmeraldDarkCard = Color(0xFF134E4A)
internal val ExpenseEmeraldTint = Color(0xFFECFDF5)
internal val ExpenseEmeraldBorder = Color(0xFF99F6E4)
internal val ExpenseAmberHighlight = Color(0xFFF59E0B)
internal val ExpenseDestructiveRed = Color(0xFFDC2626)

@Composable
fun ExpenseTabScreen(
    selectedMonth: ExpenseYearMonth,
    defaultCurrencyCode: String,
    monthlyOutings: List<ExpenseOuting>,
    monthlyTotals: List<MonthlyCurrencyTotal>,
    expandedOutingId: String?,
    isSelectionMode: Boolean,
    selectedOutingIds: Set<String>,
    isLoading: Boolean,
    onPreviousMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onOutingClick: (String) -> Unit,
    onOutingLongClick: (String) -> Unit,
    onRequestDeleteItem: (outingId: String, item: ExpenseLineItem) -> Unit,
    onArchiveOuting: (String) -> Unit,
    onRequestDeleteOuting: (ExpenseOuting) -> Unit,
    onRequestNewOuting: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
            .testTag("expense_tab_root")
    ) {
        ExpenseMonthNavigationBar(
            selectedMonth = selectedMonth,
            onPreviousMonth = onPreviousMonth,
            onNextMonth = onNextMonth
        )
        HorizontalDivider(thickness = 0.75.dp, color = MaterialTheme.colorScheme.outlineVariant)

        if (isLoading) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(color = ExpenseEmeraldPrimary)
            }
            return
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .testTag("expense_outings_list"),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "expense_summary_card") {
                ExpenseMonthlySummaryCard(
                    defaultCurrencyCode = defaultCurrencyCode,
                    monthlyTotals = monthlyTotals,
                    tripCount = monthlyOutings.size
                )
            }

            if (monthlyOutings.isEmpty()) {
                item(key = "expense_empty_month") {
                    ExpenseEmptyMonthCard(
                        onRequestNewOuting = onRequestNewOuting
                    )
                }
            } else {
                items(
                    items = monthlyOutings,
                    key = { it.id }
                ) { outing ->
                    val isSelected = outing.id in selectedOutingIds
                    val isExpanded = expandedOutingId == outing.id && !isSelectionMode
                    ExpenseOutingCard(
                        outing = outing,
                        isSelected = isSelected,
                        isSelectionMode = isSelectionMode,
                        isExpanded = isExpanded,
                        onClick = { onOutingClick(outing.id) },
                        onLongClick = { onOutingLongClick(outing.id) },
                        onRequestDeleteItem = { item -> onRequestDeleteItem(outing.id, item) },
                        onArchiveOuting = { onArchiveOuting(outing.id) },
                        onRequestDeleteOuting = { onRequestDeleteOuting(outing) }
                    )
                }
            }
        }
    }
}

@Composable
private fun ExpenseMonthNavigationBar(
    selectedMonth: ExpenseYearMonth,
    onPreviousMonth: () -> Unit,
    onNextMonth: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(
                onClick = onPreviousMonth,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("expense_month_prev")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                    contentDescription = stringResource(id = R.string.expense_month_prev_cd),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Text(
                text = ExpenseDateUtils.formatMonthYear(selectedMonth),
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 1.6.sp
                ),
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.testTag("expense_month_label")
            )

            IconButton(
                onClick = onNextMonth,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("expense_month_next")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = stringResource(id = R.string.expense_month_next_cd),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun ExpenseMonthlySummaryCard(
    defaultCurrencyCode: String,
    monthlyTotals: List<MonthlyCurrencyTotal>,
    tripCount: Int
) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = ExpenseEmeraldDarkCard,
        contentColor = Color.White,
        shadowElevation = 4.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("expense_summary_card")
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 20.dp)
        ) {
            Icon(
                imageVector = Icons.Default.ShoppingCart,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.08f),
                modifier = Modifier
                    .size(88.dp)
                    .align(Alignment.BottomEnd)
            )

            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = stringResource(id = R.string.expense_monthly_expenditure_label),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.4.sp
                    ),
                    color = Color.White.copy(alpha = 0.72f)
                )
                Spacer(modifier = Modifier.height(6.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        val headlineText = if (monthlyTotals.isEmpty()) {
                            ExpenseMoneyFormatter.formatMinorUnits(0L, defaultCurrencyCode)
                        } else {
                            monthlyTotals.first().formattedTotal
                        }
                        Text(
                            text = headlineText,
                            style = MaterialTheme.typography.headlineLarge.copy(
                                fontWeight = FontWeight.Black,
                                letterSpacing = (-0.5).sp
                            ),
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("expense_summary_total")
                        )

                        if (monthlyTotals.size > 1) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Column(
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                                modifier = Modifier.testTag("expense_summary_multi_currency_breakdown")
                            ) {
                                monthlyTotals.drop(1).forEach { secondary ->
                                    Text(
                                        text = "${secondary.formattedTotal} (${secondary.currencyCode})",
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontWeight = FontWeight.SemiBold
                                        ),
                                        color = Color.White.copy(alpha = 0.86f),
                                        modifier = Modifier.testTag("expense_summary_currency_${secondary.currencyCode}")
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.width(12.dp))

                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.testTag("expense_summary_trips")
                    ) {
                        Text(
                            text = tripCount.toString(),
                            style = MaterialTheme.typography.headlineSmall.copy(
                                fontWeight = FontWeight.Black
                            ),
                            color = ExpenseAmberHighlight,
                            modifier = Modifier.testTag("expense_summary_trips_count")
                        )
                        Text(
                            text = stringResource(id = R.string.expense_summary_trips_label),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 1.sp
                            ),
                            color = Color.White.copy(alpha = 0.72f)
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ExpenseOutingCard(
    outing: ExpenseOuting,
    isSelected: Boolean,
    isSelectionMode: Boolean,
    isExpanded: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onRequestDeleteItem: (ExpenseLineItem) -> Unit,
    onArchiveOuting: () -> Unit,
    onRequestDeleteOuting: () -> Unit
) {
    val cardColor = if (isSelected) ExpenseEmeraldTint else MaterialTheme.colorScheme.surface
    val cardBorder = if (isSelected) {
        BorderStroke(1.5.dp, ExpenseEmeraldPrimary)
    } else {
        BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = cardColor,
        border = cardBorder,
        shadowElevation = if (isSelected) 0.dp else 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
            .testTag("expense_outing_card_${outing.id}")
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(
                            if (isSelected) ExpenseEmeraldPrimary else MaterialTheme.colorScheme.surfaceVariant
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isSelected) Icons.Default.Check else Icons.Default.ShoppingCart,
                        contentDescription = null,
                        tint = if (isSelected) Color.White else ExpenseEmeraldPrimary,
                        modifier = Modifier.size(22.dp)
                    )
                }

                Spacer(modifier = Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = outing.displayName,
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontWeight = FontWeight.Bold
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "${ExpenseDateUtils.formatOutingCardDate(outing.dateIso)} • ${outing.displayShop}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    when (val placeStatus = outing.placeLinkStatus) {
                        is ExpensePlaceLinkStatus.Linked -> {
                            Spacer(modifier = Modifier.height(3.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.testTag("expense_outing_place_linked_${outing.id}")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Place,
                                    contentDescription = null,
                                    tint = ExpenseEmeraldPrimary,
                                    modifier = Modifier.size(13.dp)
                                )
                                Spacer(modifier = Modifier.width(3.dp))
                                Text(
                                    text = placeStatus.placeName,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = FontWeight.Medium
                                    ),
                                    color = ExpenseEmeraldPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        is ExpensePlaceLinkStatus.Unavailable -> {
                            Spacer(modifier = Modifier.height(3.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.testTag("expense_outing_place_unavailable_${outing.id}")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.LocationOff,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(13.dp)
                                )
                                Spacer(modifier = Modifier.width(3.dp))
                                Text(
                                    text = stringResource(id = R.string.expense_place_unavailable),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1
                                )
                            }
                        }
                        ExpensePlaceLinkStatus.None -> Unit
                    }
                }

                Spacer(modifier = Modifier.width(8.dp))

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = outing.formattedTotal,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.ExtraBold
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.testTag("expense_outing_total_${outing.id}")
                    )
                    if (!isSelectionMode) {
                        Spacer(modifier = Modifier.width(4.dp))
                        Icon(
                            imageVector = if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = stringResource(
                                id = if (isExpanded) R.string.expense_collapse_outing_cd else R.string.expense_expand_outing_cd
                            ),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            if (isExpanded) {
                HorizontalDivider(
                    thickness = 0.75.dp,
                    color = MaterialTheme.colorScheme.outlineVariant,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 10.dp)
                        .semantics(mergeDescendants = true) {}
                        .testTag("expense_outing_expanded_${outing.id}")
                ) {
                    if (outing.items.isEmpty()) {
                        Text(
                            text = stringResource(id = R.string.expense_outing_no_items_remaining),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 8.dp)
                        )
                    } else {
                        outing.items.forEach { item ->
                            ExpenseExpandedLineItemRow(
                                item = item,
                                currencyCode = outing.currencyCode,
                                currencyMinorDigits = outing.currencyMinorDigits,
                                onDeleteClick = { onRequestDeleteItem(item) }
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))
                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = MaterialTheme.colorScheme.outlineVariant,
                        modifier = Modifier.padding(end = 8.dp)
                    )
                    Spacer(modifier = Modifier.height(4.dp))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(end = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(
                            onClick = onArchiveOuting,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("expense_archive_outing_${outing.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Archive,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(id = R.string.expense_action_archive_outing),
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        TextButton(
                            onClick = onRequestDeleteOuting,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("expense_delete_outing_${outing.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Default.DeleteOutline,
                                contentDescription = null,
                                tint = ExpenseDestructiveRed,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(id = R.string.expense_action_delete_outing),
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                color = ExpenseDestructiveRed
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ExpenseExpandedLineItemRow(
    item: ExpenseLineItem,
    currencyCode: String,
    currencyMinorDigits: Int,
    onDeleteClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .semantics(mergeDescendants = true) {}
            .testTag("expense_line_item_${item.id}"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = ExpenseCategories.iconFor(item.category),
                fontSize = 16.sp
            )
        }

        Spacer(modifier = Modifier.width(10.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.itemName,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val meta = item.metadataSummary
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
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurface
        )

        IconButton(
            onClick = onDeleteClick,
            modifier = Modifier
                .size(48.dp)
                .testTag("expense_delete_item_${item.id}")
        ) {
            Icon(
                imageVector = Icons.Default.Close,
                contentDescription = stringResource(id = R.string.expense_delete_item_cd, item.itemName),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun ExpenseEmptyMonthCard(
    onRequestNewOuting: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("expense_empty_state")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(ExpenseEmeraldTint),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.ReceiptLong,
                    contentDescription = null,
                    tint = ExpenseEmeraldPrimary,
                    modifier = Modifier.size(28.dp)
                )
            }
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = stringResource(id = R.string.expense_empty_month_title),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = stringResource(id = R.string.expense_empty_month_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(18.dp))
            Button(
                onClick = onRequestNewOuting,
                colors = ButtonDefaults.buttonColors(
                    containerColor = ExpenseEmeraldPrimary,
                    contentColor = Color.White
                ),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("expense_empty_add_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(id = R.string.expense_action_new_outing),
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}
