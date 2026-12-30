package com.example.alpinenavi

import android.content.Context

/**
 * MLIT N06 nationwide interchange/junction point provider.
 * The asset is generated from the official N06 archive during the CI build.
 */
class MlItHighwayJointProvider(
    context: Context
) : HighwayFacilityProvider {
    private val appContext = context.applicationContext

    override suspend fun findAlongRoute(route: Route): HighwayFacilityLookup {
        val facilities = loadNationwideMapHighwayFacilities(appContext)
            .filter { it.sourceName == "MLIT N06" }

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
