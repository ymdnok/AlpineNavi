package com.example.alpinenavi

import android.content.Context
import org.json.JSONObject

/**
 * MLIT N06 nationwide interchange/junction point provider.
 * The asset is generated from the official N06 archive during the CI build.
 */
class MlItHighwayJointProvider(
    context: Context
) : HighwayFacilityProvider {
    private val appContext = context.applicationContext

    override suspend fun findAlongRoute(route: Route): HighwayFacilityLookup {
        val facilities: List<HighwayFacility> = try {
            val root = JSONObject(
                appContext.assets.open("highway_joints.json")
                    .bufferedReader(Charsets.UTF_8).use { it.readText() }
            )
            val entries = root.optJSONArray("entries")
                ?: return HighwayFacilityLookup(
                    FacilityLookupStatus.FAILED,
                    message = "国土交通省IC・JCTデータが見つかりません"
                )

            val parsedFacilities = mutableListOf<HighwayFacility>()
            for (i in 0 until entries.length()) {
                val item = entries.optJSONObject(i) ?: continue
                val name = item.optString("name").trim()
                val sourceType = item.optString("type")
                val lon = item.optDouble("lon", Double.NaN)
                val lat = item.optDouble("lat", Double.NaN)

                val facilityType: HighwayFacilityType? = when (sourceType) {
                    "IC" -> HighwayFacilityType.IC
                    "SMART_IC" -> HighwayFacilityType.SMART_IC
                    "JCT" -> HighwayFacilityType.JCT
                    else -> null
                }
                if (facilityType == null || name.isBlank() ||
                    !lon.isFinite() || !lat.isFinite()
                ) {
                    continue
                }

                parsedFacilities.add(
                    HighwayFacility(
                        facilityId = "N06:$sourceType:$name:$lon:$lat",
                        sourceName = "MLIT N06",
                        name = name,
                        type = facilityType,
                        latitude = lat,
                        longitude = lon,
                        sourceUrl = "https://nlftp.mlit.go.jp/ksj/gml/datalist/KsjTmplt-N06-2025.html"
                    )
                )
            }
            parsedFacilities
        } catch (error: Exception) {
            return HighwayFacilityLookup(
                FacilityLookupStatus.FAILED,
                message = error.message ?: "国土交通省IC・JCTデータを読み込めませんでした"
            )
        }

        val highwayRanges = route.highwayProgressRanges(expandMeters = INTERCHANGE_RAMP_EXTENSION_METERS)
        return HighwayFacilityLookup(
            status = FacilityLookupStatus.AVAILABLE,
            facilities = matchFacilitiesToRoute(
                facilities,
                route,
                MAX_ROUTE_DISTANCE_METERS,
                highwayRanges
            ),
            message = "国土交通省 国土数値情報 N06"
        )
    }

    private companion object {
        // N06 joint points may be offset from the actual ramp geometry.
        const val MAX_ROUTE_DISTANCE_METERS = 800.0
        const val INTERCHANGE_RAMP_EXTENSION_METERS = 500.0
    }
}
