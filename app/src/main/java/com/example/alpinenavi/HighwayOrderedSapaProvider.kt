package com.example.alpinenavi

import android.content.Context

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

        val facilities = loadNationwideMapHighwayFacilities(appContext)
            .filter { it.sourceName == "HighwayOrderedDS" }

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
