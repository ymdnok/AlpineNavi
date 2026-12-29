package com.example.alpinenavi

import android.content.Context
import org.json.JSONObject

/**
 * Supplemental nationwide SA/PA points from HighwayOrderedDS (CC BY-SA 3.0).
 * The source notes that some locations are estimated from kilometre posts,
 * so a conservative route-distance match is used.
 */
class HighwayOrderedSapaProvider(
    context: Context
) : HighwayFacilityProvider {
    private val appContext = context.applicationContext

    override suspend fun findAlongRoute(route: Route): HighwayFacilityLookup {
        if (route.pts.size < 2) {
            return HighwayFacilityLookup(
                FacilityLookupStatus.AVAILABLE,
                message = "ルート形状がありません"
            )
        }

        val facilities = try {
            val root = JSONObject(
                appContext.assets.open("highway_sapa.json")
                    .bufferedReader(Charsets.UTF_8).use { it.readText() }
            )
            val entries = root.optJSONArray("entries")
                ?: return HighwayFacilityLookup(
                    FacilityLookupStatus.FAILED,
                    message = "全国SA・PA補助データが見つかりません"
                )
            buildList<HighwayFacility> {
                for (i in 0 until entries.length()) {
                    val item = entries.optJSONObject(i) ?: continue
                    val name = item.optString("name").trim()
                    val roadName = item.optString("road_name").trim()
                    val sourceType = item.optString("type")
                    val lon = item.optDouble("lon", Double.NaN)
                    val lat = item.optDouble("lat", Double.NaN)
                    val type = when (sourceType) {
                        "SA" -> HighwayFacilityType.SA
                        "PA" -> HighwayFacilityType.PA
                        else -> highwayRestAreaTypeFromName(name) ?: HighwayFacilityType.REST_AREA
                    }
                    val direction = normalizeHighwayFacilityDirection(item.optString("direction"))
                        ?: inferHighwayFacilityDirection(name)
                    if (name.isBlank() || !lon.isFinite() || !lat.isFinite() ||
                        lon !in -180.0..180.0 || lat !in -90.0..90.0
                    ) continue

                    add(
                        HighwayFacility(
                            facilityId = "HODS:$name:${direction ?: "unknown"}:$lon:$lat",
                            sourceName = "HighwayOrderedDS",
                            name = name,
                            roadName = roadName.takeIf { it.isNotBlank() },
                            direction = direction,
                            type = type,
                            latitude = lat,
                            longitude = lon,
                            sourceUrl = "https://github.com/yH3PO4/HighwayOrderedDS"
                        )
                    )
                }
            }
        } catch (error: Exception) {
            return HighwayFacilityLookup(
                FacilityLookupStatus.FAILED,
                message = error.message ?: "全国SA・PA補助データを読み込めませんでした"
            )
        }

        // SA/PA補助点は、選択ルートの高速道路区間に沿う場合だけ採用する。
        // 一般道を挟むルートや近接する別道路への誤スナップを防ぐ。
        val matched = matchFacilitiesToRoute(
            facilities,
            route,
            MAX_ROUTE_DISTANCE_METERS,
            route.highwayProgressRanges(includeRamps = false)
        )
        return HighwayFacilityLookup(
            status = FacilityLookupStatus.AVAILABLE,
            facilities = matched,
            message = "全国SA・PA補助データ ${matched.size}件（位置推定を含む）"
        )
    }

    private companion object {
        const val MAX_ROUTE_DISTANCE_METERS = 2000.0
    }
}
