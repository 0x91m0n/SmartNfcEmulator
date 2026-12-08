package xyz.x91m0n.sne.geo

import xyz.x91m0n.sne.model.GeoPointDto
import xyz.x91m0n.sne.model.GeoZone
import xyz.x91m0n.sne.model.ZoneShape
import kotlin.math.*

object GeoMath {

    private const val EARTH_RADIUS_M = 6_371_000.0

    fun distanceMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2).pow(2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2)
        return 2.0 * EARTH_RADIUS_M * asin(sqrt(a.coerceIn(0.0, 1.0)))
    }

    fun computeBoundingCircle(points: List<GeoPointDto>): Triple<Double, Double, Float> {
        if (points.isEmpty()) return Triple(57.1522, 65.5272, 300f)
        val minLat = points.minOf { it.lat }
        val maxLat = points.maxOf { it.lat }
        val minLon = points.minOf { it.lon }
        val maxLon = points.maxOf { it.lon }
        val centerLat = (minLat + maxLat) / 2.0
        val centerLon = (minLon + maxLon) / 2.0
        val maxDist = points.maxOf { distanceMeters(centerLat, centerLon, it.lat, it.lon) }
        return Triple(centerLat, centerLon, (maxDist + 40.0).toFloat().coerceAtLeast(120f))
    }

    fun simplifyStroke(raw: List<GeoPointDto>, maxPoints: Int = 36): List<GeoPointDto> {
        if (raw.size <= 4) return raw
        val (_, _, approxRadius) = computeBoundingCircle(raw)
        val minStepMeters = (approxRadius / 18.0).coerceIn(8.0, 180.0)
        val filtered = mutableListOf(raw.first())
        for (i in 1 until raw.size) {
            if (distanceMeters(filtered.last().lat, filtered.last().lon, raw[i].lat, raw[i].lon) >= minStepMeters) {
                filtered.add(raw[i])
            }
        }
        if (filtered.size <= maxPoints) return filtered
        val step = filtered.size.toDouble() / maxPoints
        return List(maxPoints) { idx -> filtered[(idx * step).toInt().coerceIn(0, filtered.lastIndex)] }
    }

    fun isPointInPolygon(lat: Double, lon: Double, polygon: List<GeoPointDto>): Boolean {
        val n = polygon.size
        if (n < 3) return false
        var inside = false
        var j = n - 1
        for (i in 0 until n) {
            val yi = polygon[i].lat
            val xi = polygon[i].lon
            val yj = polygon[j].lat
            val xj = polygon[j].lon
            val intersects = ((yi > lat) != (yj > lat)) &&
                (lon < (xj - xi) * (lat - yi) / ((yj - yi) + 1e-12) + xi)
            if (intersects) inside = !inside
            j = i
        }
        return inside
    }

    fun isPointInZone(lat: Double, lon: Double, zone: GeoZone): Boolean = when (zone.shape) {
        ZoneShape.CIRCLE -> distanceMeters(lat, lon, zone.latitude, zone.longitude) <= zone.radiusMeters
        ZoneShape.POLYGON -> if (zone.polygonPoints.size < 3) {
            distanceMeters(lat, lon, zone.latitude, zone.longitude) <= zone.radiusMeters
        } else {
            isPointInPolygon(lat, lon, zone.polygonPoints)
        }
    }

    fun zonesOverlap(a: GeoZone, b: GeoZone): Boolean {
        if (distanceMeters(a.latitude, a.longitude, b.latitude, b.longitude) > (a.radiusMeters + b.radiusMeters)) return false
        if (a.shape == ZoneShape.CIRCLE && b.shape == ZoneShape.CIRCLE) return true

        val polyA = toPolygonVertices(a)
        val polyB = toPolygonVertices(b)
        if (polyA.any { isPointInPolygon(it.lat, it.lon, polyB) }) return true
        if (polyB.any { isPointInPolygon(it.lat, it.lon, polyA) }) return true
        if (isPointInPolygon(a.latitude, a.longitude, polyB)) return true
        if (isPointInPolygon(b.latitude, b.longitude, polyA)) return true

        for (i in polyA.indices) {
            val a1 = polyA[i]
            val a2 = polyA[(i + 1) % polyA.size]
            for (j in polyB.indices) {
                val b1 = polyB[j]
                val b2 = polyB[(j + 1) % polyB.size]
                if (segmentsIntersect(a1, a2, b1, b2)) return true
            }
        }
        return false
    }

    private fun toPolygonVertices(zone: GeoZone): List<GeoPointDto> {
        if (zone.shape == ZoneShape.POLYGON && zone.polygonPoints.size >= 3) return zone.polygonPoints
        val cosLat = cos(Math.toRadians(zone.latitude)).coerceAtLeast(0.01)
        val degLat = zone.radiusMeters / 111_320.0
        val degLon = zone.radiusMeters / (111_320.0 * cosLat)
        return List(24) { idx ->
            val angle = 2.0 * PI * idx / 24.0
            GeoPointDto(zone.latitude + degLat * sin(angle), zone.longitude + degLon * cos(angle))
        }
    }

    private fun orientation(p: GeoPointDto, q: GeoPointDto, r: GeoPointDto): Int {
        val v = (q.lon - p.lon) * (r.lat - q.lat) - (q.lat - p.lat) * (r.lon - q.lon)
        return when {
            abs(v) < 1e-12 -> 0
            v > 0 -> 1
            else -> 2
        }
    }

    private fun segmentsIntersect(p1: GeoPointDto, q1: GeoPointDto, p2: GeoPointDto, q2: GeoPointDto): Boolean =
        orientation(p1, q1, p2) != orientation(p1, q1, q2) && orientation(p2, q2, p1) != orientation(p2, q2, q1)
}
