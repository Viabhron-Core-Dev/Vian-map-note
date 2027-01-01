package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.AltRoute
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Place
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.db.OsmPoiRecord
import com.example.data.db.UserPlaceEntity
import com.example.data.places.SavedRouteModel
import com.example.map.engine.Map3dFloatingCardAnchor
import com.example.map.engine.Map3dSelectedRoad
import com.example.map.engine.Map3dSelection
import com.example.ui.theme.SkyBlueBorder
import com.example.ui.theme.SkyBlueDim
import com.example.ui.theme.SkyBlueLight
import com.example.ui.theme.SkyBluePrimary
import com.example.ui.theme.SurfaceBorderLight
import com.example.ui.theme.SurfaceOffWhite
import com.example.ui.theme.SurfaceWhite
import com.example.ui.theme.TextDarkMuted
import com.example.ui.theme.TextDarkPrimary
import com.example.ui.theme.TextDarkSecondary
import org.json.JSONObject
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Lightweight screen-facing floating selection card overlay for geographic 3D mode.
 *
 * Uses projected screen coordinates from MapLibre's [projection.toScreenLocation] via
 * [Map3dFloatingCardAnchor.computeClampedCardPosition] so the card tracks the tapped
 * feature as the camera rotates, tilts, pans, and settles — with ZERO extra 3D renderer
 * and ZERO full-screen touch blocking.
 */
@Composable
fun Map3dSelectionOverlay(
    selection: Map3dSelection,
    anchorScreenX: Float?,
    anchorScreenY: Float?,
    placemarks: List<UserPlaceEntity>,
    savedRoutes: List<SavedRouteModel>,
    showPoiDetailsDialog: Boolean,
    onCenter: () -> Unit,
    onOpenPoiDetails: () -> Unit,
    onDismissPoiDetails: () -> Unit,
    onEditPlacemark: (UserPlaceEntity) -> Unit,
    onDeletePlacemark: (String) -> Unit,
    onEditRoute: (SavedRouteModel) -> Unit,
    onDeleteRoute: (String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (selection is Map3dSelection.None) return

    val density = LocalDensity.current
    val safeTop = WindowInsets.statusBars
        .union(WindowInsets.displayCutout)
        .only(WindowInsetsSides.Top)
        .getTop(density)
        .toFloat()
    val safeBottom = WindowInsets.navigationBars
        .union(WindowInsets.displayCutout)
        .only(WindowInsetsSides.Bottom)
        .getBottom(density)
        .toFloat()

    // Reserve breathing room below top-bar Close/Compass buttons and above bottom navigation bubbles.
    val topReservePx = safeTop + with(density) { 56.dp.toPx() }
    val bottomReservePx = safeBottom + with(density) { 12.dp.toPx() }
    val marginPx = with(density) { 12.dp.toPx() }
    val verticalGapPx = with(density) { 16.dp.toPx() }

    // Retain last measured card size so clamping is immediate and flicker-free.
    var cardSize by remember(selection) {
        mutableStateOf(
            IntSize(
                width = with(density) { 276.dp.toPx().roundToInt() },
                height = with(density) { 132.dp.toPx().roundToInt() }
            )
        )
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .testTag("map_3d_selection_overlay")
    ) {
        val viewportW = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        val viewportH = constraints.maxHeight.toFloat().coerceAtLeast(1f)
        val resolvedX = anchorScreenX ?: (viewportW / 2f)
        val resolvedY = anchorScreenY ?: (viewportH / 2f)

        val clamped = Map3dFloatingCardAnchor.computeClampedCardPosition(
            anchorX = resolvedX,
            anchorY = resolvedY,
            cardWidthPx = cardSize.width.toFloat(),
            cardHeightPx = cardSize.height.toFloat(),
            viewportWidthPx = viewportW,
            viewportHeightPx = viewportH,
            marginPx = marginPx,
            topInsetPx = topReservePx,
            bottomInsetPx = bottomReservePx,
            verticalGapPx = verticalGapPx
        )

        val cardModifier = Modifier
            .offset { IntOffset(clamped.xPx.roundToInt(), clamped.yPx.roundToInt()) }
            .onSizeChanged { measured ->
                if (measured.width > 0 && measured.height > 0) {
                    cardSize = measured
                }
            }

        when (selection) {
            is Map3dSelection.Poi -> {
                Map3dPoiSelectionCard(
                    poi = selection.poi,
                    categoryLabel = selection.categoryLabel,
                    markerColorHex = selection.markerColorHex,
                    isOffScreen = anchorScreenX != null && clamped.isOffScreen,
                    onOpenDetails = onOpenPoiDetails,
                    onCenter = onCenter,
                    onDismiss = onDismiss,
                    modifier = cardModifier
                )
                if (showPoiDetailsDialog) {
                    Map3dPoiDetailsDialog(
                        poi = selection.poi,
                        categoryLabel = selection.categoryLabel,
                        markerColorHex = selection.markerColorHex,
                        onDismiss = onDismissPoiDetails
                    )
                }
            }
            is Map3dSelection.Road -> {
                Map3dRoadSelectionCard(
                    road = selection.road,
                    isOffScreen = anchorScreenX != null && clamped.isOffScreen,
                    onCenter = onCenter,
                    onDismiss = onDismiss,
                    modifier = cardModifier
                )
            }
            is Map3dSelection.Placemark -> {
                val place = placemarks.firstOrNull { it.id == selection.placeId }
                if (place != null) {
                    SelectedPlacemarkBanner(
                        place = place,
                        onCenter = onCenter,
                        onEdit = { onEditPlacemark(place) },
                        onDelete = { onDeletePlacemark(place.id) },
                        onDismiss = onDismiss,
                        modifier = cardModifier
                    )
                }
            }
            is Map3dSelection.Route -> {
                val routeModel = savedRoutes.firstOrNull { it.route.id == selection.routeId }
                if (routeModel != null) {
                    SelectedRouteBanner(
                        routeModel = routeModel,
                        onCenter = onCenter,
                        onEdit = { onEditRoute(routeModel) },
                        onDelete = { onDeleteRoute(routeModel.route.id) },
                        onDismiss = onDismiss,
                        modifier = cardModifier
                    )
                }
            }
            Map3dSelection.None -> Unit
        }
    }
}

@Composable
fun Map3dPoiSelectionCard(
    poi: OsmPoiRecord,
    categoryLabel: String?,
    markerColorHex: String?,
    isOffScreen: Boolean,
    onOpenDetails: () -> Unit,
    onCenter: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cardShape = RoundedCornerShape(14.dp)
    val accentColor = remember(markerColorHex) { parseMarkerColorOrDefault(markerColorHex, SkyBluePrimary) }
    val accentBg = remember(accentColor) { accentColor.copy(alpha = 0.14f) }
    val displayName = poi.name.trim().ifEmpty { stringResource(R.string.map_3d_poi_unnamed) }
    val displayCategory = buildString {
        append(categoryLabel?.trim()?.takeIf { it.isNotEmpty() } ?: formatToken(poi.category))
        poi.subCategory?.trim()?.takeIf { it.isNotEmpty() && !it.equals(poi.category, ignoreCase = true) }?.let {
            append(" · ")
            append(formatToken(it))
        }
    }

    Column(
        modifier = modifier
            .widthIn(min = 240.dp, max = 304.dp)
            .shadow(6.dp, cardShape)
            .clip(cardShape)
            .background(SurfaceWhite)
            .border(1.dp, SkyBlueBorder, cardShape)
            .clickable(onClick = onOpenDetails)
            .padding(start = 10.dp, end = 4.dp, top = 8.dp, bottom = 4.dp)
            .testTag("map_3d_poi_card")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top
        ) {
            Box(
                modifier = Modifier
                    .padding(top = 2.dp)
                    .size(30.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(accentBg),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Place,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(18.dp)
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = displayName,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextDarkPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Surface(color = accentBg, shape = RoundedCornerShape(4.dp)) {
                        Text(
                            text = displayCategory,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextDarkPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                        )
                    }
                    if (isOffScreen) {
                        Surface(color = SurfaceOffWhite, shape = RoundedCornerShape(4.dp)) {
                            Text(
                                text = stringResource(R.string.map_3d_card_offscreen_badge),
                                fontSize = 9.sp,
                                color = TextDarkSecondary,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = stringResource(R.string.map_3d_poi_local_badge),
                    fontSize = 9.sp,
                    color = TextDarkMuted
                )
                Text(
                    text = format3dCoord(poi.latitude, poi.longitude),
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    color = TextDarkSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                    .minimumInteractiveComponentSize()
                    .testTag("map_3d_card_dismiss_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = stringResource(R.string.map_3d_card_dismiss_cd),
                    tint = TextDarkSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        HorizontalDivider(
            color = SurfaceBorderLight,
            thickness = 0.5.dp,
            modifier = Modifier.padding(top = 4.dp, end = 6.dp)
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(
                onClick = onCenter,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                modifier = Modifier
                    .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                    .minimumInteractiveComponentSize()
                    .testTag("map_3d_card_center_button")
            ) {
                Icon(
                    imageVector = Icons.Default.MyLocation,
                    contentDescription = null,
                    tint = SkyBluePrimary,
                    modifier = Modifier.size(15.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = stringResource(R.string.map_3d_card_center),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = SkyBlueDim
                )
            }
            TextButton(
                onClick = onOpenDetails,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                modifier = Modifier
                    .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                    .minimumInteractiveComponentSize()
                    .testTag("map_3d_poi_details_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Info,
                    contentDescription = null,
                    tint = SkyBluePrimary,
                    modifier = Modifier.size(15.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = stringResource(R.string.map_3d_poi_details_action),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = SkyBlueDim
                )
            }
        }
    }
}

@Composable
fun Map3dRoadSelectionCard(
    road: Map3dSelectedRoad,
    isOffScreen: Boolean,
    onCenter: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cardShape = RoundedCornerShape(14.dp)
    val metadataRows = remember(road) { road.metadataRows }

    Column(
        modifier = modifier
            .widthIn(min = 240.dp, max = 304.dp)
            .shadow(6.dp, cardShape)
            .clip(cardShape)
            .background(SurfaceWhite)
            .border(1.dp, SkyBlueBorder, cardShape)
            .padding(start = 10.dp, end = 4.dp, top = 8.dp, bottom = 4.dp)
            .testTag("map_3d_road_card")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top
        ) {
            Box(
                modifier = Modifier
                    .padding(top = 2.dp)
                    .size(30.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(SkyBlueLight),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.AltRoute,
                    contentDescription = null,
                    tint = SkyBluePrimary,
                    modifier = Modifier.size(18.dp)
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = road.displayTitle,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextDarkPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text(
                        text = stringResource(R.string.map_3d_road_tile_local_note),
                        fontSize = 9.sp,
                        color = TextDarkMuted,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (isOffScreen) {
                        Surface(color = SurfaceOffWhite, shape = RoundedCornerShape(4.dp)) {
                            Text(
                                text = stringResource(R.string.map_3d_card_offscreen_badge),
                                fontSize = 9.sp,
                                color = TextDarkSecondary,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(3.dp))
                if (metadataRows.isEmpty()) {
                    Text(
                        text = stringResource(R.string.map_3d_road_no_extra_metadata),
                        fontSize = 10.sp,
                        color = TextDarkSecondary
                    )
                } else {
                    metadataRows.forEach { (label, value) ->
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "$label:",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = TextDarkMuted
                            )
                            Text(
                                text = value,
                                fontSize = 10.sp,
                                color = TextDarkPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                if (!road.hasHighlightGeometry) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = stringResource(R.string.map_3d_road_highlight_unavailable),
                        fontSize = 9.sp,
                        color = TextDarkMuted
                    )
                }
            }
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                    .minimumInteractiveComponentSize()
                    .testTag("map_3d_card_dismiss_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = stringResource(R.string.map_3d_card_dismiss_cd),
                    tint = TextDarkSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        HorizontalDivider(
            color = SurfaceBorderLight,
            thickness = 0.5.dp,
            modifier = Modifier.padding(top = 4.dp, end = 6.dp)
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(
                onClick = onCenter,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                modifier = Modifier
                    .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                    .minimumInteractiveComponentSize()
                    .testTag("map_3d_card_center_button")
            ) {
                Icon(
                    imageVector = Icons.Default.MyLocation,
                    contentDescription = null,
                    tint = SkyBluePrimary,
                    modifier = Modifier.size(15.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = stringResource(R.string.map_3d_card_center),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = SkyBlueDim
                )
            }
        }
    }
}

@Composable
fun Map3dPoiDetailsDialog(
    poi: OsmPoiRecord,
    categoryLabel: String?,
    markerColorHex: String?,
    onDismiss: () -> Unit
) {
    val accentColor = remember(markerColorHex) { parseMarkerColorOrDefault(markerColorHex, SkyBluePrimary) }
    val displayName = poi.name.trim().ifEmpty { stringResource(R.string.map_3d_poi_unnamed) }
    val parsedTags = remember(poi.tagsJson) { parseRealPoiTags(poi.tagsJson) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = displayName,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextDarkPrimary
                )
                Text(
                    text = stringResource(R.string.map_3d_poi_local_badge),
                    fontSize = 11.sp,
                    color = accentColor,
                    fontWeight = FontWeight.SemiBold
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                DetailRow("Category", categoryLabel?.takeIf { it.isNotBlank() } ?: formatToken(poi.category))
                poi.subCategory?.trim()?.takeIf { it.isNotEmpty() }?.let {
                    DetailRow("Subcategory", formatToken(it))
                }
                DetailRow("Coordinates", format3dCoord(poi.latitude, poi.longitude), monospace = true)
                DetailRow("OSM ID", poi.osmId.toString(), monospace = true)
                DetailRow("Source Layer", poi.layerName.ifBlank { "poi" })
                DetailRow("Source Tile", "z${poi.sourceTileZ} / x${poi.sourceTileX} / y${poi.sourceTileY}", monospace = true)
                if (parsedTags.isNotEmpty()) {
                    HorizontalDivider(color = SurfaceBorderLight, thickness = 0.5.dp, modifier = Modifier.padding(vertical = 2.dp))
                    Text(
                        text = "Stored Tags",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TextDarkMuted
                    )
                    parsedTags.forEach { (k, v) ->
                        DetailRow(k, v)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("map_3d_poi_details_close_button")
            ) {
                Text(stringResource(R.string.map_3d_poi_details_close), color = SkyBlueDim, fontWeight = FontWeight.SemiBold)
            }
        },
        containerColor = SurfaceWhite,
        modifier = Modifier.testTag("map_3d_poi_details_dialog")
    )
}

@Composable
private fun DetailRow(label: String, value: String, monospace: Boolean = false) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = TextDarkMuted,
            modifier = Modifier.width(88.dp)
        )
        Text(
            text = value,
            fontSize = 11.sp,
            color = TextDarkPrimary,
            fontFamily = if (monospace) FontFamily.Monospace else FontFamily.Default,
            modifier = Modifier.weight(1f)
        )
    }
}

private fun parseMarkerColorOrDefault(hex: String?, fallback: Color): Color {
    if (hex.isNullOrBlank()) return fallback
    return try {
        Color(android.graphics.Color.parseColor(hex.trim()))
    } catch (_: Throwable) {
        fallback
    }
}

private fun format3dCoord(lat: Double, lng: Double): String {
    return String.format(Locale.US, "%.5f, %.5f", lat, lng)
}

private fun formatToken(raw: String): String {
    return raw.trim()
        .replace('_', ' ')
        .replace('-', ' ')
        .split(Regex("\\s+"))
        .filter { it.isNotEmpty() }
        .joinToString(" ") { token ->
            token.replaceFirstChar { ch ->
                if (ch.isLowerCase()) ch.titlecase(Locale.US) else ch.toString()
            }
        }
}

internal fun parseRealPoiTags(tagsJson: String): List<Pair<String, String>> {
    if (tagsJson.isBlank() || tagsJson.trim() == "{}") return emptyList()
    return try {
        val obj = JSONObject(tagsJson)
        buildList {
            val keys = obj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val raw = obj.opt(key) ?: continue
                if (raw === JSONObject.NULL) continue
                val str = raw.toString().trim()
                if (str.isNotEmpty() && !str.equals("null", ignoreCase = true)) {
                    add(key to str)
                }
            }
        }.sortedBy { it.first }
    } catch (_: Throwable) {
        emptyList()
    }
}
