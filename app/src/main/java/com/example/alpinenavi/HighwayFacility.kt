package com.example.alpinenavi

/**
 * Highway facility data contract.
 *
 * A facility is identified by a stable source-specific ID. Amenities belong to that
 * facility record; callers must never merge amenities by display name or proximity.
 * No hours-of-operation data is stored because the highway UI does not need it.
 */
enum class HighwayFacilityType {
    IC,
    JCT,
    SA,
    PA
}

enum class HighwayAmenity {
    GAS_STATION,
    RESTAURANT,
    SHOP,
    CONVENIENCE_STORE,
    PARK_AND_REST
}

/**
 * PRESENT and ABSENT must only be emitted when supported by the source.
 * UNKNOWN means the source did not provide enough information; it is not absence.
 */
enum class FacilityPresence {
    PRESENT,
    ABSENT,
    UNKNOWN
}

data class HighwayAmenityInfo(
    val amenity: HighwayAmenity,
    val presence: FacilityPresence,
    val sourceName: String? = null,
    val sourceUrl: String? = null,
    val verifiedAtEpochMillis: Long? = null
)

data class HighwayFacility(
    /** Stable ID from the source/provider, unique at least within sourceName. */
    val facilityId: String,
    val sourceName: String,
    val name: String,
    val roadName: String? = null,
    /** Examples: UP, DOWN, INBOUND, OUTBOUND. Keep null when not verified. */
    val direction: String? = null,
    val type: HighwayFacilityType,
    val latitude: Double? = null,
    val longitude: Double? = null,
    /** Distance along the selected route, populated only after route matching. */
    val routeProgressMeters: Double? = null,
    val amenities: List<HighwayAmenityInfo> = emptyList(),
    val sourceUrl: String? = null
) {
    init {
        require(facilityId.isNotBlank()) { "facilityId must not be blank" }
        require(sourceName.isNotBlank()) { "sourceName must not be blank" }
        require(name.isNotBlank()) { "name must not be blank" }
        require((latitude == null) == (longitude == null)) {
            "latitude and longitude must either both be set or both be null"
        }
        require(latitude == null || latitude in -90.0..90.0) { "invalid latitude" }
        require(longitude == null || longitude in -180.0..180.0) { "invalid longitude" }
        require(routeProgressMeters == null || routeProgressMeters >= 0.0) {
            "routeProgressMeters must not be negative"
        }
        require(amenities.map { it.amenity }.distinct().size == amenities.size) {
            "each amenity may only appear once per facility"
        }
    }
}

enum class FacilityLookupStatus {
    /** A source returned data; the list may legitimately be empty. */
    AVAILABLE,
    /** No approved/implemented data provider is configured. */
    NOT_CONFIGURED,
    /** A configured provider failed. */
    FAILED
}

data class HighwayFacilityLookup(
    val status: FacilityLookupStatus,
    val facilities: List<HighwayFacility> = emptyList(),
    val message: String? = null
) {
    init {
        require(status == FacilityLookupStatus.AVAILABLE || facilities.isEmpty()) {
            "Facilities must not be shown when lookup did not succeed"
        }
        require(facilities.map { it.sourceName to it.facilityId }.distinct().size == facilities.size) {
            "Duplicate facility IDs from the same source"
        }
    }
}

/**
 * Provider boundary for official NEXCO / other approved datasets.
 *
 * Implementations must return only facilities confirmed to lie on the selected route.
 * They must not infer missing amenities or use opening hours as a display dependency.
 */
interface HighwayFacilityProvider {
    suspend fun findAlongRoute(route: Route): HighwayFacilityLookup
}

/** Only confirmed PRESENT amenities should produce an icon in the highway UI. */
fun HighwayFacility.visibleAmenities(): List<HighwayAmenity> =
    amenities.filter { it.presence == FacilityPresence.PRESENT }.map { it.amenity }

/**
 * Stable route ordering for facilities already matched by a provider.
 * Unknown route positions are excluded rather than guessed from list order.
 */
fun orderFacilitiesAlongRoute(facilities: List<HighwayFacility>): List<HighwayFacility> =
    facilities.filter { it.routeProgressMeters != null }
        .sortedBy { it.routeProgressMeters }
