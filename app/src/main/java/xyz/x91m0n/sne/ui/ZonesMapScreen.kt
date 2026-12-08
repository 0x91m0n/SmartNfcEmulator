package xyz.x91m0n.sne.ui

import android.graphics.Canvas as AndroidCanvas
import android.graphics.Color as AndroidColor
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint as AndroidPaint
import android.graphics.Point as AndroidPoint
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import org.osmdroid.config.Configuration
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Overlay
import org.osmdroid.views.overlay.Polygon
import xyz.x91m0n.sne.R
import xyz.x91m0n.sne.geo.GeoMath
import xyz.x91m0n.sne.model.GeoPointDto
import xyz.x91m0n.sne.model.GeoZone
import xyz.x91m0n.sne.model.NfcCard
import xyz.x91m0n.sne.model.ZoneShape
import java.util.UUID
import kotlin.math.roundToInt

private val ZoneColors = listOf("#D71921", "#3B82F6", "#22C55E", "#F59E0B", "#A855F7", "#06B6D4")

private fun androidColorWithAlpha(hex: String, alpha: Int): Int {
    val base = runCatching { AndroidColor.parseColor(hex) }.getOrDefault(AndroidColor.rgb(215, 25, 33))
    return AndroidColor.argb(alpha, AndroidColor.red(base), AndroidColor.green(base), AndroidColor.blue(base))
}

private fun buildDarkMapFilter(): ColorMatrixColorFilter = ColorMatrixColorFilter(
    ColorMatrix(
        floatArrayOf(
            -0.88f, 0f, 0f, 0f, 232f,
            0f, -0.88f, 0f, 0f, 232f,
            0f, 0f, -0.84f, 0f, 238f,
            0f, 0f, 0f, 1f, 0f
        )
    )
)

private class UserLocationOverlay(
    private val point: GeoPoint,
    private val accuracyMeters: Float,
    private val density: Float
) : Overlay() {

    private val haloPaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
        color = AndroidColor.argb(46, 37, 99, 235)
        style = AndroidPaint.Style.FILL
    }
    private val haloStrokePaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
        color = AndroidColor.argb(128, 59, 130, 246)
        style = AndroidPaint.Style.STROKE
        strokeWidth = 2f
    }
    private val shadowPaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
        color = AndroidColor.argb(95, 0, 0, 0)
        style = AndroidPaint.Style.FILL
    }
    private val borderPaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
        color = AndroidColor.WHITE
        style = AndroidPaint.Style.FILL
    }
    private val dotPaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
        color = AndroidColor.rgb(37, 99, 235)
        style = AndroidPaint.Style.FILL
    }

    override fun draw(canvas: AndroidCanvas, projection: org.osmdroid.views.Projection) {
        val screenPt = AndroidPoint()
        projection.toPixels(point, screenPt)
        val cx = screenPt.x.toFloat()
        val cy = screenPt.y.toFloat()

        val dotRadius = 6.8f * density
        val borderRadius = 9.5f * density
        val accuracyPx = projection.metersToEquatorPixels(accuracyMeters.coerceAtLeast(10f))
            .coerceIn(18f * density, 130f * density)

        canvas.drawCircle(cx, cy, accuracyPx, haloPaint)
        canvas.drawCircle(cx, cy, accuracyPx, haloStrokePaint)
        canvas.drawCircle(cx, cy + 1f * density, borderRadius + 1.2f * density, shadowPaint)
        canvas.drawCircle(cx, cy, borderRadius, borderPaint)
        canvas.drawCircle(cx, cy, dotRadius, dotPaint)
    }
}

@Composable
fun ZonesMapTab(
    zones: List<GeoZone>,
    cards: List<NfcCard>,
    darkMapTiles: Boolean,
    onToggleDarkTiles: () -> Unit,
    onSaveZone: (GeoZone) -> Unit,
    onDeleteZone: (String) -> Unit,
    onToggleZone: (GeoZone) -> Unit,
    onRequestLocation: ((Double, Double, Float) -> Unit, (String) -> Unit) -> Unit,
    onSync: () -> Unit,
    onRequestPerms: () -> Unit,
    onOpenBattery: () -> Unit
) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val visuals = LocalSneVisuals.current
    val cs = MaterialTheme.colorScheme

    var editingDraft by remember { mutableStateOf<GeoZone?>(null) }
    var isDrawingFreehand by remember { mutableStateOf(false) }
    var freehandScreenPts by remember { mutableStateOf<List<Offset>>(emptyList()) }
    var selectedZoneId by remember { mutableStateOf<String?>(null) }
    var showZoneDetailsSheet by remember { mutableStateOf(false) }
    var mapMessage by remember { mutableStateOf<String?>(null) }
    var userLocation by remember { mutableStateOf<Triple<Double, Double, Float>?>(null) }

    val snippetPolyText = stringResource(R.string.map_snippet_polygon)
    val newZoneMarkerText = stringResource(R.string.map_new_zone_marker)
    val drawTooSmallText = stringResource(R.string.map_draw_too_small)
    val errDrawFirstText = stringResource(R.string.map_err_draw_first)

    val mapView = remember {
        Configuration.getInstance().userAgentValue = context.packageName
        MapView(context).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            controller.setZoom(13.0)
            val first = zones.firstOrNull()
            controller.setCenter(GeoPoint(first?.latitude ?: 57.1522, first?.longitude ?: 65.5272))
        }
    }

    LaunchedEffect(Unit) {
        onRequestLocation({ lat, lon, acc ->
            userLocation = Triple(lat, lon, acc)
            if (zones.isEmpty()) {
                mapView.controller.animateTo(GeoPoint(lat, lon))
                if (mapView.zoomLevelDouble < 15.0) mapView.controller.setZoom(15.0)
            }
        }, {})
    }

    LaunchedEffect(darkMapTiles, visuals.isDark) {
        mapView.overlayManager.tilesOverlay.setColorFilter(if (darkMapTiles && visuals.isDark) buildDarkMapFilter() else null)
        mapView.invalidate()
    }

    DisposableEffect(lifecycleOwner, mapView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer); mapView.onDetach() }
    }

    val overlappingNames = remember(editingDraft, zones) {
        val draft = editingDraft ?: return@remember emptyList()
        zones.filter { it.id != draft.id && it.enabled }.filter { GeoMath.zonesOverlap(draft, it) }.map { it.name }
    }

    LaunchedEffect(zones, editingDraft, selectedZoneId, userLocation, snippetPolyText, newZoneMarkerText) {
        mapView.overlays.clear()

        mapView.overlays.add(MapEventsOverlay(object : MapEventsReceiver {
            override fun singleTapConfirmedHelper(p: GeoPoint): Boolean {
                val cur = editingDraft
                if (cur != null && cur.shape == ZoneShape.CIRCLE) {
                    editingDraft = cur.copy(latitude = p.latitude, longitude = p.longitude)
                    mapMessage = null
                    return true
                }
                val hit = zones.firstOrNull { GeoMath.isPointInZone(p.latitude, p.longitude, it) }
                selectedZoneId = hit?.id
                return hit != null
            }

            override fun longPressHelper(p: GeoPoint): Boolean {
                val cur = editingDraft
                if (cur != null && cur.shape == ZoneShape.CIRCLE) {
                    editingDraft = cur.copy(latitude = p.latitude, longitude = p.longitude)
                    return true
                }
                return false
            }
        }))

        zones.filter { it.id != editingDraft?.id }.forEach { zone ->
            val isSelected = zone.id == selectedZoneId
            val fillAlpha = when {
                !zone.enabled -> 18
                editingDraft != null -> 34
                isSelected -> 76
                else -> 48
            }
            val strokeAlpha = if (zone.enabled) 225 else 95

            mapView.overlays.add(Polygon(mapView).apply {
                points = if (zone.shape == ZoneShape.POLYGON && zone.polygonPoints.size >= 3) {
                    zone.polygonPoints.map { GeoPoint(it.lat, it.lon) }
                } else {
                    Polygon.pointsAsCircle(GeoPoint(zone.latitude, zone.longitude), zone.radiusMeters.toDouble())
                }
                fillPaint.color = androidColorWithAlpha(zone.colorHex, fillAlpha)
                outlinePaint.color = androidColorWithAlpha(zone.colorHex, strokeAlpha)
                outlinePaint.strokeWidth = if (isSelected) 6f else 3.5f
                title = zone.name
            })

            mapView.overlays.add(Marker(mapView).apply {
                position = GeoPoint(zone.latitude, zone.longitude)
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                title = zone.name
                snippet = if (zone.shape == ZoneShape.POLYGON) snippetPolyText else context.getString(R.string.map_snippet_circle, zone.radiusMeters.roundToInt())
                setOnMarkerClickListener { _, _ -> selectedZoneId = zone.id; true }
            })
        }

        editingDraft?.let { draft ->
            mapView.overlays.add(Polygon(mapView).apply {
                points = if (draft.shape == ZoneShape.POLYGON && draft.polygonPoints.size >= 3) {
                    draft.polygonPoints.map { GeoPoint(it.lat, it.lon) }
                } else {
                    Polygon.pointsAsCircle(GeoPoint(draft.latitude, draft.longitude), draft.radiusMeters.toDouble())
                }
                fillPaint.color = androidColorWithAlpha(draft.colorHex, 75)
                outlinePaint.color = androidColorWithAlpha(draft.colorHex, 255)
                outlinePaint.strokeWidth = 6f
            })

            if (draft.shape == ZoneShape.POLYGON && draft.polygonPoints.size >= 3) {
                mapView.overlays.add(Polygon(mapView).apply {
                    points = Polygon.pointsAsCircle(GeoPoint(draft.latitude, draft.longitude), draft.radiusMeters.toDouble())
                    fillPaint.color = AndroidColor.TRANSPARENT
                    outlinePaint.color = AndroidColor.argb(110, 255, 255, 255)
                    outlinePaint.strokeWidth = 2f
                })
            }

            mapView.overlays.add(Marker(mapView).apply {
                position = GeoPoint(draft.latitude, draft.longitude)
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                title = draft.name.ifBlank { newZoneMarkerText }
            })
        }

        // Draw user blue location dot on top of all polygons & markers
        userLocation?.let { (lat, lon, acc) ->
            mapView.overlays.add(UserLocationOverlay(GeoPoint(lat, lon), acc, mapView.resources.displayMetrics.density))
        }

        mapView.invalidate()
    }

    Box(modifier = Modifier.fillMaxSize()) {
        AndroidView(factory = { mapView }, modifier = Modifier.fillMaxSize())

        if (editingDraft != null && isDrawingFreehand) {
            val strokeColor = parseZoneComposeColor(editingDraft!!.colorHex, cs.primary)
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(editingDraft?.id) {
                        detectDragGestures(
                            onDragStart = { start -> freehandScreenPts = listOf(start) },
                            onDrag = { change, _ -> change.consume(); freehandScreenPts = freehandScreenPts + change.position },
                            onDragEnd = {
                                val proj = mapView.projection
                                val rawGeo = freehandScreenPts.mapNotNull { offset ->
                                    runCatching {
                                        val gp = proj.fromPixels(offset.x.toInt(), offset.y.toInt())
                                        GeoPointDto(gp.latitude, gp.longitude)
                                    }.getOrNull()
                                }
                                val simplified = GeoMath.simplifyStroke(rawGeo)
                                if (simplified.size >= 3) {
                                    val (cLat, cLon, bRadius) = GeoMath.computeBoundingCircle(simplified)
                                    editingDraft = editingDraft?.copy(
                                        shape = ZoneShape.POLYGON,
                                        latitude = cLat,
                                        longitude = cLon,
                                        radiusMeters = bRadius,
                                        polygonPoints = simplified
                                    )
                                    isDrawingFreehand = false
                                    mapMessage = null
                                } else {
                                    mapMessage = drawTooSmallText
                                }
                                freehandScreenPts = emptyList()
                            },
                            onDragCancel = { freehandScreenPts = emptyList() }
                        )
                    }
            ) {
                if (freehandScreenPts.size >= 2) {
                    val path = Path().apply {
                        moveTo(freehandScreenPts.first().x, freehandScreenPts.first().y)
                        for (i in 1 until freehandScreenPts.size) lineTo(freehandScreenPts[i].x, freehandScreenPts[i].y)
                    }
                    drawPath(path, strokeColor, style = Stroke(width = 10f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
            }
        }

        Column(
            modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (editingDraft == null) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        MapPillChip(Icons.Rounded.MyLocation, stringResource(R.string.map_me)) {
                            onRequestLocation({ lat, lon, acc ->
                                userLocation = Triple(lat, lon, acc)
                                mapMessage = null
                                mapView.controller.animateTo(GeoPoint(lat, lon))
                                if (mapView.zoomLevelDouble < 15.5) mapView.controller.setZoom(15.5)
                            }, { mapMessage = it })
                        }
                        MapPillChip(Icons.Rounded.GpsFixed, stringResource(R.string.map_perms), onRequestPerms)
                        MapPillChip(Icons.Rounded.BatterySaver, stringResource(R.string.map_bg), onOpenBattery)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (visuals.isDark) {
                            MapIconChip(if (darkMapTiles) Icons.Rounded.LightMode else Icons.Rounded.DarkMode, onToggleDarkTiles)
                        }
                        MapIconChip(Icons.Rounded.Sync, onSync)
                    }
                }
            } else {
                Surface(color = cs.surface.copy(alpha = 0.95f), shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, cs.outline), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            FilterChip(
                                selected = editingDraft!!.shape == ZoneShape.CIRCLE && !isDrawingFreehand,
                                onClick = { isDrawingFreehand = false; editingDraft = editingDraft!!.copy(shape = ZoneShape.CIRCLE) },
                                label = { Text(stringResource(R.string.map_circle), fontSize = 12.sp, maxLines = 1) },
                                leadingIcon = { Icon(Icons.Rounded.RadioButtonUnchecked, null, Modifier.size(16.dp)) },
                                modifier = Modifier.weight(1f)
                            )
                            FilterChip(
                                selected = isDrawingFreehand || editingDraft!!.shape == ZoneShape.POLYGON,
                                onClick = { editingDraft = editingDraft!!.copy(shape = ZoneShape.POLYGON); isDrawingFreehand = true },
                                label = { Text(stringResource(if (isDrawingFreehand) R.string.map_drawing_now else R.string.map_draw), fontSize = 12.sp, maxLines = 1) },
                                leadingIcon = { Icon(Icons.Rounded.Draw, null, Modifier.size(16.dp)) },
                                modifier = Modifier.weight(1f)
                            )
                            MapIconChip(Icons.Rounded.MyLocation) {
                                onRequestLocation({ lat, lon, acc ->
                                    userLocation = Triple(lat, lon, acc)
                                    mapMessage = null
                                    mapView.controller.animateTo(GeoPoint(lat, lon))
                                    if (mapView.zoomLevelDouble < 15.5) mapView.controller.setZoom(15.5)
                                    if (editingDraft?.shape == ZoneShape.CIRCLE) editingDraft = editingDraft?.copy(latitude = lat, longitude = lon)
                                }, { mapMessage = it })
                            }
                        }
                        Text(
                            text = when {
                                isDrawingFreehand -> stringResource(R.string.map_hint_draw)
                                editingDraft!!.shape == ZoneShape.POLYGON -> stringResource(R.string.map_hint_poly_ready, editingDraft!!.polygonPoints.size)
                                else -> stringResource(R.string.map_hint_circle)
                            },
                            color = cs.onSurfaceVariant,
                            fontSize = 11.sp
                        )
                    }
                }
            }

            if (overlappingNames.isNotEmpty()) {
                Surface(color = Color(0xEE3A2400), shape = RoundedCornerShape(12.dp), border = BorderStroke(1.dp, WarningAmber), modifier = Modifier.fillMaxWidth()) {
                    Row(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Warning, null, tint = WarningAmber, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.map_overlap_warning, overlappingNames.joinToString()), color = Color(0xFFFFE4B5), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            if (mapMessage != null) {
                Surface(color = cs.surface.copy(alpha = 0.94f), shape = RoundedCornerShape(10.dp), border = BorderStroke(1.dp, cs.primary)) {
                    Text(mapMessage!!, color = cs.onSurface, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
                }
            }
        }

        Surface(
            onClick = { uriHandler.openUri("https://www.openstreetmap.org/copyright") },
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 12.dp, bottom = 4.dp),
            color = cs.surface,
            shape = RoundedCornerShape(6.dp)
        ) {
            Text(
                text = "© OpenStreetMap contributors",
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                fontSize = 11.sp
            )
        }

        if (editingDraft == null) {
            Column(modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 42.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Surface(color = cs.surface.copy(alpha = 0.9f), shape = RoundedCornerShape(999.dp), border = BorderStroke(1.dp, cs.outline)) {
                        Text(stringResource(R.string.map_zones_count, zones.size), color = cs.onSurfaceVariant, fontFamily = FontFamily.Monospace, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp))
                    }
                    val defaultZoneName = stringResource(R.string.map_zone_default_name, zones.size + 1)
                    ExtendedFloatingActionButton(
                        onClick = {
                            val center = mapView.mapCenter
                            editingDraft = GeoZone(
                                id = UUID.randomUUID().toString(),
                                name = defaultZoneName,
                                shape = ZoneShape.CIRCLE,
                                latitude = center.latitude,
                                longitude = center.longitude,
                                radiusMeters = 600f,
                                colorHex = ZoneColors[zones.size % ZoneColors.size],
                                enterCardId = cards.firstOrNull()?.id
                            )
                            isDrawingFreehand = false
                            selectedZoneId = null
                        },
                        containerColor = cs.primary,
                        contentColor = cs.onPrimary,
                        icon = { Icon(Icons.Rounded.AddLocationAlt, null) },
                        text = { Text(stringResource(R.string.map_new_zone), fontFamily = visuals.displayFont, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1) }
                    )
                }

                if (zones.isNotEmpty()) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(zones, key = { it.id }) { zone ->
                            val isSel = zone.id == selectedZoneId
                            val zColor = parseZoneComposeColor(zone.colorHex, cs.primary)
                            val enterName = cards.firstOrNull { it.id == zone.enterCardId }?.name ?: "—"
                            val exitName = cards.firstOrNull { it.id == zone.exitCardId }?.name ?: "—"

                            Surface(
                                color = cs.surface.copy(alpha = 0.96f),
                                shape = RoundedCornerShape(visuals.cardCorner),
                                border = BorderStroke(if (isSel) 2.dp else 1.dp, if (isSel) zColor else cs.outline),
                                modifier = Modifier.width(235.dp).clickable {
                                    selectedZoneId = zone.id
                                    mapView.controller.animateTo(GeoPoint(zone.latitude, zone.longitude))
                                }
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                            Box(Modifier.size(10.dp).clip(CircleShape).background(zColor))
                                            Spacer(Modifier.width(8.dp))
                                            Text(zone.name, color = cs.onSurface, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1)
                                        }
                                        Switch(checked = zone.enabled, onCheckedChange = { onToggleZone(zone) }, modifier = Modifier.height(24.dp))
                                    }
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = if (zone.shape == ZoneShape.POLYGON) stringResource(R.string.map_card_polygon) else stringResource(R.string.map_card_circle, zone.radiusMeters.roundToInt()),
                                        color = cs.onSurfaceVariant,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 10.sp
                                    )
                                    Text(stringResource(R.string.map_enter_exit, enterName, exitName), color = cs.onSurfaceVariant, fontSize = 11.sp, maxLines = 1)
                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                        TextButton(onClick = { editingDraft = zone; isDrawingFreehand = false; mapView.controller.animateTo(GeoPoint(zone.latitude, zone.longitude)) }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)) { Text(stringResource(R.string.btn_edit), fontSize = 11.sp) }
                                        TextButton(onClick = { onDeleteZone(zone.id) }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)) { Text(stringResource(R.string.btn_delete), fontSize = 11.sp, color = cs.primary) }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } else {
            val draft = editingDraft!!
            Surface(color = cs.surface.copy(alpha = 0.96f), shape = RoundedCornerShape(20.dp), border = BorderStroke(1.dp, cs.outline), modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = 10.dp, end = 10.dp, bottom = 42.dp)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (draft.shape == ZoneShape.CIRCLE) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(R.string.map_circle_radius), color = cs.onSurface, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            Text(stringResource(R.string.map_radius_meters, draft.radiusMeters.roundToInt()), color = cs.primary, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        }
                        Slider(value = draft.radiusMeters, onValueChange = { r -> editingDraft = draft.copy(radiusMeters = (r / 50f).roundToInt() * 50f) }, valueRange = 100f..5000f)
                    } else {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = if (draft.polygonPoints.size >= 3) stringResource(R.string.map_area_ready, draft.polygonPoints.size) else stringResource(R.string.map_area_not_drawn),
                                color = cs.onSurface,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            TextButton(onClick = { isDrawingFreehand = true }) {
                                Icon(Icons.Rounded.Refresh, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(stringResource(R.string.btn_redraw), fontSize = 12.sp)
                            }
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(onClick = { editingDraft = null; isDrawingFreehand = false; mapMessage = null }, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.btn_cancel)) }
                        Button(
                            onClick = {
                                if (draft.shape == ZoneShape.POLYGON && draft.polygonPoints.size < 3) mapMessage = errDrawFirstText
                                else showZoneDetailsSheet = true
                            },
                            modifier = Modifier.weight(1.6f)
                        ) { Text(stringResource(R.string.map_choose_cards)) }
                    }
                }
            }
        }
    }

    if (showZoneDetailsSheet && editingDraft != null) {
        ZoneCardsSheetDialog(
            draft = editingDraft!!,
            cards = cards,
            onDismiss = { showZoneDetailsSheet = false },
            onConfirm = { finalZone ->
                onSaveZone(finalZone)
                showZoneDetailsSheet = false
                editingDraft = null
                isDrawingFreehand = false
                mapMessage = null
            }
        )
    }
}

@Composable
private fun MapPillChip(icon: ImageVector, text: String, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Surface(color = cs.surface.copy(alpha = 0.93f), shape = RoundedCornerShape(999.dp), border = BorderStroke(1.dp, cs.outline), modifier = Modifier.clickable { onClick() }) {
        Row(modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = cs.primary, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(4.dp))
            Text(text, color = cs.onSurface, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun MapIconChip(icon: ImageVector, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Surface(color = cs.surface.copy(alpha = 0.93f), shape = CircleShape, border = BorderStroke(1.dp, cs.outline), modifier = Modifier.size(34.dp).clickable { onClick() }) {
        Box(contentAlignment = Alignment.Center) { Icon(icon, null, tint = cs.onSurface, modifier = Modifier.size(17.dp)) }
    }
}

@Composable
private fun ZoneCardsSheetDialog(draft: GeoZone, cards: List<NfcCard>, onDismiss: () -> Unit, onConfirm: (GeoZone) -> Unit) {
    var name by remember { mutableStateOf(draft.name) }
    var colorHex by remember { mutableStateOf(draft.colorHex) }
    var enterCardId by remember { mutableStateOf(draft.enterCardId) }
    var exitCardId by remember { mutableStateOf(draft.exitCardId) }
    var error by remember { mutableStateOf<String?>(null) }
    val enterNameErr = stringResource(R.string.err_enter_name)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.zone_dialog_title)) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it; error = null }, label = { Text(stringResource(R.string.zone_dialog_name_label)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Text(stringResource(R.string.zone_dialog_color), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ZoneColors.forEach { hex ->
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(28.dp).clip(CircleShape).background(parseZoneComposeColor(hex, NothingRed)).clickable { colorHex = hex }) {
                            if (colorHex == hex) Icon(Icons.Rounded.Check, null, tint = Color.White, modifier = Modifier.size(16.dp))
                        }
                    }
                }
                CardPickerDropdown(stringResource(R.string.zone_dialog_enter_card), cards, enterCardId) { enterCardId = it }
                CardPickerDropdown(stringResource(R.string.zone_dialog_exit_card), cards, exitCardId) { exitCardId = it }
                if (error != null) Text(error!!, color = MaterialTheme.colorScheme.primary, fontSize = 12.sp)
            }
        },
        confirmButton = {
            Button(onClick = {
                if (name.isBlank()) error = enterNameErr
                else onConfirm(draft.copy(name = name.trim(), colorHex = colorHex, enterCardId = enterCardId, exitCardId = exitCardId))
            }) { Text(stringResource(R.string.btn_save_zone)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.btn_back)) } }
    )
}

private fun parseZoneComposeColor(hex: String, fallback: Color): Color =
    runCatching { Color(AndroidColor.parseColor(hex)) }.getOrDefault(fallback)
