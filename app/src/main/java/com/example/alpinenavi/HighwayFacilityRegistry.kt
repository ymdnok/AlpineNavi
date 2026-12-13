package com.example.alpinenavi

/**
 * Runs independently maintained highway-facility providers without mixing their
 * identities or claiming that one provider's missing data means another provider
 * has confirmed absence.
 *
 * Add a provider here only after its data source and reuse terms are verified.
 * The current OSM provider is licensed under ODbL and must retain attribution.
 * NEXCO / expressway-company feeds are intentionally not enabled until a public
 * API or explicit bulk-use / redistribution permission is confirmed.
 */
class HighwayFacilityRegistry(
    private val providers: List<HighwayFacilityProvider>
) : HighwayFacilityProvider {

    override suspend fun findAlongRoute(route: Route): HighwayFacilityLookup {
        if (providers.isEmpty()) {
            return HighwayFacilityLookup(
                status = FacilityLookupStatus.NOT_CONFIGURED,
                message = "利用可能な高速道路施設データ提供元がありません"
            )
        }

        val collected = ArrayList<HighwayFacility>()
        val successes = ArrayList<String>()
        val failures = ArrayList<String>()
        val providerMessages = ArrayList<String>()

        // Keep providers isolated: a failure in one source must not discard
        // valid results already returned by another source.
        for (provider in providers) {
            val result = runCatching { provider.findAlongRoute(route) }.getOrElse {
                HighwayFacilityLookup(
                    status = FacilityLookupStatus.FAILED,
                    message = it.message ?: it.javaClass.simpleName
                )
            }
            when (result.status) {
                FacilityLookupStatus.AVAILABLE -> {
                    successes += provider.javaClass.simpleName
                    collected += result.facilities
                    result.message?.takeIf { it.isNotBlank() }?.let { providerMessages += it }
                }
                FacilityLookupStatus.FAILED ->
                    failures += "${provider.javaClass.simpleName}: ${result.message ?: "取得失敗"}"
                FacilityLookupStatus.NOT_CONFIGURED -> Unit
            }
        }

        if (successes.isEmpty()) {
            return HighwayFacilityLookup(
                status = if (failures.isEmpty()) FacilityLookupStatus.NOT_CONFIGURED
                    else FacilityLookupStatus.FAILED,
                message = failures.joinToString(" / ").ifBlank { "有効なデータ提供元がありません" }
            )
        }

        val unique = collected
            .distinctBy { it.sourceName to it.facilityId }
            .filter { it.routeProgressMeters?.isFinite() == true }
            .sortedBy { it.routeProgressMeters }

        val message = buildList {
            add("取得元: ${successes.joinToString(", ")}")
            if (failures.isNotEmpty()) add("一部取得失敗: ${failures.joinToString(" / ")}")
            if (successes.any { it == "OpenStreetMapHighwayProvider" }) add("© OpenStreetMap contributors")
            if (successes.any { it == "MlItHighwayJointProvider" }) add("国土交通省 国土数値情報 N06")
            if (successes.any { it == "HighwayOrderedSapaProvider" }) add("© HighwayOrderedDS (CC BY-SA 3.0・一部位置推定)")
            providerMessages.forEach { add(it) }
        }.joinToString(" / ")

        return HighwayFacilityLookup(
            status = FacilityLookupStatus.AVAILABLE,
            facilities = unique,
            message = message
        )
    }
}

/**
 * Provider composition for AlpineNavi.
 *
 * OSM is the only currently enabled source. Official expressway-company sources
 * must be added as separate HighwayFacilityProvider implementations after their
 * API availability and reuse permissions have been verified.
 */
fun createHighwayFacilityProvider(context: android.content.Context): HighwayFacilityProvider =
    HighwayFacilityRegistry(
        providers = listOf(
            MlItHighwayJointProvider(context),
            HighwayOrderedSapaProvider(context),
            OpenStreetMapHighwayProvider()
        )
    )
