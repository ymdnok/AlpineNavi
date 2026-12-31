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
    SMART_IC,
    JCT,
    SA,
    PA,
    /** OSM service/rest area where SA vs PA is not explicitly verified. */
    REST_AREA
}

/** IC, smart IC and JCT are all route-matched interchange facilities. */
fun HighwayFacilityType.isHighwayJunctionType(): Boolean =
    this == HighwayFacilityType.IC ||
        this == HighwayFacilityType.SMART_IC ||
        this == HighwayFacilityType.JCT

/**
 * Normalize explicit Japanese expressway direction markers. Compass directions and
 * generic inbound/outbound values are intentionally not guessed as 上り/下り.
 */
fun normalizeHighwayFacilityDirection(value: String?): String? {
    val normalized = value?.trim()?.replace(Regex("[\\s　]+"), "") ?: return null
    return when (normalized.lowercase(java.util.Locale.ROOT)) {
        "上り", "上り線", "上り方向", "up", "upward", "ascending" -> "上り"
        "下り", "下り線", "下り方向", "down", "downward", "descending" -> "下り"
        else -> null
    }
}

/** Extract 上り/下り only when it is an explicit suffix or parenthesized marker. */
fun inferHighwayFacilityDirection(name: String): String? {
    val value = name.trim()
    return when {
        Regex("[（(［【]\\s*上り(?:線|方向)?\\s*[）)］】]\\s*$").containsMatchIn(value) ||
            Regex("(?:上り)(?:線|方向)?$").containsMatchIn(value) -> "上り"
        Regex("[（(［【]\\s*下り(?:線|方向)?\\s*[）)］】]\\s*$").containsMatchIn(value) ||
            Regex("(?:下り)(?:線|方向)?$").containsMatchIn(value) -> "下り"
        else -> null
    }
}

/** Remove only a trailing explicit direction token, preserving it separately for display. */
fun stripHighwayFacilityDirection(name: String): String =
    name.replace(
        Regex("[（(［【]\\s*(?:上り|下り)(?:線|方向)?\\s*[）)］】]\\s*$|[\\s　・／/]+(?:上り|下り)(?:線|方向)?\\s*$|(?:上り|下り)(?:線|方向)?$"),
        ""
    ).trim()

/** Resolve SA/PA even when a source appends its direction after the type suffix. */
fun highwayRestAreaTypeFromName(name: String): HighwayFacilityType? {
    val normalized = java.text.Normalizer.normalize(
        stripHighwayFacilityDirection(name),
        java.text.Normalizer.Form.NFKC
    ).trim()
    // Match ASCII abbreviations as complete trailing tokens. A name such as
    // "MUSA" or "KAMPA" is not a service/parking-area suffix.
    // The source appends linked IC / bus-stop markers to some genuine
    // SA/PA names (PA/SIC, SA/BS/SIC, PA[8]). Accept the SA/PA token only
    // when it is a terminal type token or starts a recognized suffix chain.
    val hasSaToken = normalized.endsWith("サービスエリア") ||
        Regex("(?i)(?<![A-Z])SA(?=$|\\s*[/／]|\\s*\\[\\d+\\])")
            .containsMatchIn(normalized)
    val hasPaToken = normalized.endsWith("パーキングエリア") ||
        Regex("(?i)(?<![A-Z])PA(?=$|\\s*[/／]|\\s*\\[\\d+\\])")
            .containsMatchIn(normalized)
    // Some source names literally say "SA/PA". That does not identify either
    // facility type, so keep it unknown instead of arbitrarily choosing one.
    if (hasSaToken && hasPaToken) return null
    return when {
        hasPaToken -> HighwayFacilityType.PA
        hasSaToken -> HighwayFacilityType.SA
        else -> null
    }
}

/** True when OSM name variants explicitly disagree or include an ambiguous SA/PA label. */
fun hasConflictingHighwayRestAreaNames(names: Iterable<String>): Boolean {
    val candidates = names.toList()
    val explicitTypes = candidates.mapNotNull(::highwayRestAreaTypeFromName).distinct()
    val hasAmbiguousLabel = candidates.any { name ->
        val normalized = java.text.Normalizer.normalize(
            stripHighwayFacilityDirection(name),
            java.text.Normalizer.Form.NFKC
        ).trim()
        val hasSa = normalized.contains("サービスエリア") ||
            Regex("(?i)(?<![A-Z])SA(?![A-Z])").containsMatchIn(normalized)
        val hasPa = normalized.contains("パーキングエリア") ||
            Regex("(?i)(?<![A-Z])PA(?![A-Z])").containsMatchIn(normalized)
        hasSa && hasPa
    }
    return explicitTypes.size > 1 || (hasAmbiguousLabel && explicitTypes.isNotEmpty())
}

/** Resolve all OSM aliases together so contradictory names never become SA or PA. */
fun resolveHighwayRestAreaTypeFromNames(names: Iterable<String>): HighwayFacilityType {
    val candidates = names.toList()
    if (hasConflictingHighwayRestAreaNames(candidates)) {
        return HighwayFacilityType.REST_AREA
    }
    return candidates.mapNotNull(::highwayRestAreaTypeFromName).distinct().singleOrNull()
        ?: HighwayFacilityType.REST_AREA
}

/** Resolve a display name without mistaking an OSM road ref for a rest-area name. */
fun resolveOpenStreetMapHighwayFacilityName(
    type: HighwayFacilityType,
    nameCandidates: Iterable<String>,
    roadReference: String?
): String? {
    val candidates = nameCandidates.map { it.trim() }.filter { it.isNotBlank() }.distinct()
    if (type == HighwayFacilityType.REST_AREA &&
        hasConflictingHighwayRestAreaNames(candidates)
    ) return "休憩施設（SA/PA分類不明）"
    candidates.firstOrNull()?.let { return it }
    if (type.isHighwayJunctionType()) {
        return roadReference?.trim()?.takeIf { it.isNotBlank() }
    }
    return when (type) {
        HighwayFacilityType.SA -> "SA（名称未登録）"
        HighwayFacilityType.PA -> "PA（名称未登録）"
        HighwayFacilityType.REST_AREA -> "休憩施設（名称未登録）"
        else -> null
    }
}

/** Filter out OSM features explicitly marked private, inaccessible, disused or abandoned. */
fun isUsableOpenStreetMapFeature(
    access: String?,
    disused: String?,
    abandoned: String?,
    vehicle: String? = null,
    motorVehicle: String? = null,
    motorcar: String? = null
): Boolean {
    // Follow OSM access hierarchy: the most specific motorcar tag overrides
    // motor_vehicle, vehicle and the general access value.
    val effectiveAccess = sequenceOf(motorcar, motorVehicle, vehicle, access)
        .mapNotNull { value -> value?.trim()?.takeIf { it.isNotEmpty() } }
        .firstOrNull()
        ?.lowercase(java.util.Locale.ROOT)
    val isDisused = disused?.trim()?.equals("yes", ignoreCase = true) == true
    val isAbandoned = abandoned?.trim()?.equals("yes", ignoreCase = true) == true
    val restrictedAccess = setOf(
        "no", "private", "agricultural", "forestry", "military", "emergency"
    )
    return effectiveAccess !in restrictedAccess && !isDisused && !isAbandoned
}

/** OSM food outlets that should appear under the highway-panel restaurant icon. */
fun isOpenStreetMapFoodAmenity(
    value: String?,
    restaurantTag: String? = null
): Boolean =
    value?.trim()?.lowercase(java.util.Locale.ROOT) in
        setOf("restaurant", "fast_food", "cafe", "food_court") ||
        restaurantTag?.trim()?.equals("yes", ignoreCase = true) == true

/** Convert a direct OSM amenity=* tag into the highway-panel amenity category. */
fun openStreetMapAmenityFromTag(value: String?): HighwayAmenity? =
    when (value?.trim()?.lowercase(java.util.Locale.ROOT)) {
        "fuel" -> HighwayAmenity.GAS_STATION
        "restaurant", "fast_food", "cafe", "food_court" -> HighwayAmenity.RESTAURANT
        "toilets" -> HighwayAmenity.RESTROOM
        "shower" -> HighwayAmenity.SHOWER
        "drinking_water" -> HighwayAmenity.DRINKING_WATER
        "atm" -> HighwayAmenity.ATM
        "vending_machine" -> HighwayAmenity.VENDING_MACHINE
        else -> null
    }

/**
 * Extract every explicitly tagged amenity from a nearby OSM POI.
 * One OSM element may describe several services (for example fuel + a shop +
 * toilets); do not collapse it to whichever tag happens to be checked first.
 */
fun openStreetMapAmenitiesFromPoiTags(
    amenityTag: String?,
    shopTag: String?,
    fuelTag: String? = null,
    restaurantTag: String? = null,
    toiletsTag: String? = null,
    atmTag: String? = null,
    vendingMachineTag: String? = null,
    drinkingWaterTag: String? = null,
    showerTag: String? = null,
    picnicTableTag: String? = null
): List<HighwayAmenity> = buildList {
    openStreetMapAmenityFromTag(amenityTag)?.let(::add)
    if (fuelTag?.trim()?.equals("yes", ignoreCase = true) == true) {
        add(HighwayAmenity.GAS_STATION)
    }
    if (isOpenStreetMapFoodAmenity(amenityTag, restaurantTag)) {
        add(HighwayAmenity.RESTAURANT)
    }
    if (toiletsTag?.trim()?.equals("yes", ignoreCase = true) == true) {
        add(HighwayAmenity.RESTROOM)
    }
    if (atmTag?.trim()?.equals("yes", ignoreCase = true) == true) {
        add(HighwayAmenity.ATM)
    }
    if (vendingMachineTag?.trim()?.equals("yes", ignoreCase = true) == true) {
        add(HighwayAmenity.VENDING_MACHINE)
    }
    if (drinkingWaterTag?.trim()?.equals("yes", ignoreCase = true) == true) {
        add(HighwayAmenity.DRINKING_WATER)
    }
    if (showerTag?.trim()?.equals("yes", ignoreCase = true) == true) {
        add(HighwayAmenity.SHOWER)
    }
    if (picnicTableTag?.trim()?.equals("yes", ignoreCase = true) == true) {
        add(HighwayAmenity.PARK_AND_REST)
    }
    when (shopTag?.trim()?.lowercase(java.util.Locale.ROOT)) {
        "convenience" -> add(HighwayAmenity.CONVENIENCE_STORE)
        null, "", "no" -> Unit
        else -> add(HighwayAmenity.SHOP)
    }
}.distinct().sortedBy { it.ordinal }

/** Remove the SA/PA suffix but keep the direction visible in the facility list. */
fun displayHighwayFacilityName(name: String, direction: String? = null): String {
    val resolvedDirection = normalizeHighwayFacilityDirection(direction)
        ?: inferHighwayFacilityDirection(name)
    val withoutDirection = stripHighwayFacilityDirection(name)
    val base = stripHighwayRestAreaTypeSuffix(withoutDirection)
    val displayBase = base.ifBlank { withoutDirection.ifBlank { name.trim() } }
    return if (resolvedDirection != null) "$displayBase（$resolvedDirection）" else displayBase
}

/** Remove a facility-type suffix from the visible name so the separate type label is not duplicated. */
fun displayHighwayFacilityLabelName(
    name: String,
    type: HighwayFacilityType,
    direction: String? = null
): String {
    if (type in setOf(HighwayFacilityType.SA, HighwayFacilityType.PA, HighwayFacilityType.REST_AREA)) {
        return displayHighwayFacilityName(name, direction)
    }
    // Direction markers may follow the IC/JCT suffix (e.g. "川越IC（上り）").
    // Strip and restore them around the normalized facility name.
    val resolvedDirection = normalizeHighwayFacilityDirection(direction)
        ?: inferHighwayFacilityDirection(name)
    val withoutDirection = stripHighwayFacilityDirection(name)
    val suffix = when (type) {
        HighwayFacilityType.IC ->
            Regex("(?i)\\s*(?:I\\s*C|ＩＣ|インターチェンジ)\\s*$")
        HighwayFacilityType.SMART_IC ->
            Regex("(?i)\\s*(?:S\\s*I\\s*C|ＳＩＣ|SMART\\s*I\\s*C|スマート(?:S\\s*I\\s*C|ＳＩＣ|I\\s*C|ＩＣ|インターチェンジ))\\s*$")
        HighwayFacilityType.JCT ->
            Regex("(?i)\\s*(?:J\\s*C\\s*T|ＪＣＴ|J\\s*C|ＪＣ|ジャンクション)\\s*$")
        HighwayFacilityType.SA,
        HighwayFacilityType.PA,
        HighwayFacilityType.REST_AREA -> null
    }
    val base = suffix?.let { stripFacilitySuffix(withoutDirection, it) }
        ?: withoutDirection.trim().ifBlank { name.trim() }
    return if (resolvedDirection != null) "$base（$resolvedDirection）" else base
}

private fun stripFacilitySuffix(name: String, suffix: Regex): String =
    name.replace(suffix, "").trim().ifBlank { name.trim() }

/** Normalize SA/PA names for conservative cross-source identity matching. */

/**
 * Keep a selected facility stable when an asynchronous provider refresh replaces
 * its source record (for example, a local SA/PA record becomes a Mapbox/OSM record).
 * This is intentionally stricter than visual proximity: type, direction, name,
 * coordinates, and route progress must all agree.
 */
fun areSameHighwayFacilityForSelection(
    first: HighwayFacility,
    second: HighwayFacility,
    maxCoordinateDelta: Double = 0.001,
    maxRouteProgressDeltaMeters: Double = 150.0
): Boolean {
    if (first.sourceName == second.sourceName && first.facilityId == second.facilityId) {
        return true
    }
    if (!maxCoordinateDelta.isFinite() || maxCoordinateDelta < 0.0 ||
        !maxRouteProgressDeltaMeters.isFinite() || maxRouteProgressDeltaMeters < 0.0
    ) return false

    val firstProgress = first.routeProgressMeters ?: return false
    val secondProgress = second.routeProgressMeters ?: return false
    if (!firstProgress.isFinite() || !secondProgress.isFinite() ||
        kotlin.math.abs(firstProgress - secondProgress) > maxRouteProgressDeltaMeters
    ) return false

    val firstIsIcFamily = first.type == HighwayFacilityType.IC ||
        first.type == HighwayFacilityType.SMART_IC
    val secondIsIcFamily = second.type == HighwayFacilityType.IC ||
        second.type == HighwayFacilityType.SMART_IC
    if (firstIsIcFamily && secondIsIcFamily) {
        return areSameHighwayJunctions(
            first,
            second,
            maxCoordinateDelta,
            maxRouteProgressDeltaMeters
        )
    }
    if (first.type == HighwayFacilityType.JCT && second.type == HighwayFacilityType.JCT) {
        return areSameHighwayJunctions(
            first,
            second,
            maxCoordinateDelta,
            maxRouteProgressDeltaMeters
        )
    }
    val firstRestAreaType = resolvedHighwayRestAreaType(first)
    val secondRestAreaType = resolvedHighwayRestAreaType(second)
    if (firstRestAreaType != null && firstRestAreaType == secondRestAreaType) {
        return areSameHighwayRestAreas(first, second, maxCoordinateDelta)
    }
    return false
}

/**
 * Normalize IC / SIC / JCT aliases to a source-independent label key.
 * Direction, physical coordinates and route progress are checked separately.
 */
internal fun normalizedHighwayJunctionNameForIdentity(facility: HighwayFacility): String {
    val normalizedName = java.text.Normalizer.normalize(
        stripHighwayFacilityDirection(facility.name),
        java.text.Normalizer.Form.NFKC
    )
    // Keep SMART_IC distinct from an ordinary IC with the same base place name.
    // OSM may label a smart interchange as generic IC, so the explicit name
    // suffix must be enough to retain the smart identity across provider types.
    val isSmartIc = facility.type == HighwayFacilityType.SMART_IC ||
        Regex("(?i)(?<![A-Z])(?:S\\s*I\\s*C|SMART\\s*I\\s*C)(?![A-Z])$")
            .containsMatchIn(normalizedName) ||
        Regex("スマート(?:IC|インターチェンジ)?$").containsMatchIn(normalizedName)
    val name = normalizedName
        .replace(Regex("(?i)(?<![A-Z])\\s*(?:S\\s*I\\s*C|SMART\\s*I\\s*C|I\\s*C|J\\s*C\\s*T)(?![A-Z])$"), "")
        .replace(Regex("(?:スマートインターチェンジ|インターチェンジ|ジャンクション|スマート)$"), "")
        .replace(Regex("[\\s　・（）()【】\\[\\]]+"), "")
        .lowercase(java.util.Locale.ROOT)
    return if (isSmartIc) "$name:smart" else name
}

/**
 * Location-only identity for static map labels and route-matched provider records.
 * Static nationwide records have no route progress, so the strict route matcher
 * below adds an along-route distance requirement.
 */
fun areSameHighwayJunctionLocations(
    first: HighwayFacility,
    second: HighwayFacility,
    maxCoordinateDelta: Double = 0.001
): Boolean {
    val firstIsIc = first.type == HighwayFacilityType.IC || first.type == HighwayFacilityType.SMART_IC
    val secondIsIc = second.type == HighwayFacilityType.IC || second.type == HighwayFacilityType.SMART_IC
    val compatibleTypes = (firstIsIc && secondIsIc) ||
        (first.type == HighwayFacilityType.JCT && second.type == HighwayFacilityType.JCT)
    if (!compatibleTypes || !maxCoordinateDelta.isFinite() || maxCoordinateDelta < 0.0) return false

    val firstLat = first.latitude ?: return false
    val firstLon = first.longitude ?: return false
    val secondLat = second.latitude ?: return false
    val secondLon = second.longitude ?: return false
    val firstDirection = normalizeHighwayFacilityDirection(first.direction)
        ?: inferHighwayFacilityDirection(first.name)
    val secondDirection = normalizeHighwayFacilityDirection(second.direction)
        ?: inferHighwayFacilityDirection(second.name)
    if (firstDirection != null && secondDirection != null &&
        firstDirection != secondDirection
    ) return false
    val coordinateTolerance = if (firstDirection == null || secondDirection == null) {
        minOf(maxCoordinateDelta, 0.0002)
    } else {
        maxCoordinateDelta
    }
    if (kotlin.math.abs(firstLat - secondLat) > coordinateTolerance ||
        kotlin.math.abs(firstLon - secondLon) > coordinateTolerance
    ) return false

    val firstName = normalizedHighwayJunctionNameForIdentity(first)
    return firstName.isNotBlank() &&
        firstName == normalizedHighwayJunctionNameForIdentity(second)
}

/**
 * Match IC / smart IC / JCT records from separate providers without conflating
 * a nearby junction or two similarly named ramps. SMART_IC and IC are compatible
 * only after name, direction, coordinates and route progress agree.
 */
fun areSameHighwayJunctions(
    first: HighwayFacility,
    second: HighwayFacility,
    maxCoordinateDelta: Double = 0.001,
    maxRouteProgressDeltaMeters: Double = 150.0
): Boolean {
    if (!maxRouteProgressDeltaMeters.isFinite() || maxRouteProgressDeltaMeters < 0.0 ||
        !areSameHighwayJunctionLocations(first, second, maxCoordinateDelta)
    ) return false
    val firstProgress = first.routeProgressMeters ?: return false
    val secondProgress = second.routeProgressMeters ?: return false
    return firstProgress.isFinite() && secondProgress.isFinite() &&
        kotlin.math.abs(firstProgress - secondProgress) <= maxRouteProgressDeltaMeters
}

private fun stripHighwayRestAreaTypeSuffix(value: String): String {
    val normalized = java.text.Normalizer.normalize(
        value,
        java.text.Normalizer.Form.NFKC
    )
    // Keep this tied to a real SA/PA token so ordinary names such as MUSA
    // are not shortened. Trailing SIC / BS / footnote markers are metadata.
    return normalized.replace(
        Regex(
            "(?i)(?:(?<![A-Z])(?:SA|PA)(?:\\s*/\\s*(?:SA|PA|SIC|BS))*(?:\\s*\\[\\d+\\])?|サービスエリア|パーキングエリア)\\s*$"
        ),
        ""
    ).trim()
}

fun normalizeHighwayRestAreaNameForMatch(value: String): String {
    val withoutDirection = stripHighwayFacilityDirection(value)
    return stripHighwayRestAreaTypeSuffix(withoutDirection)
        .replace(Regex("[\\s　・（）()【】\\[\\]/／]+"), "")
        .lowercase(java.util.Locale.ROOT)
}

private fun resolvedHighwayRestAreaType(facility: HighwayFacility): HighwayFacilityType? =
    when (facility.type) {
        HighwayFacilityType.SA, HighwayFacilityType.PA -> facility.type
        // OSM sometimes keeps the generic REST_AREA type even when the facility
        // name explicitly identifies SA or PA. Trust only an unambiguous suffix.
        HighwayFacilityType.REST_AREA -> highwayRestAreaTypeFromName(facility.name)
        else -> null
    }

/** Same SA/PA only when name, verified direction, type and physical location agree. */
fun areSameHighwayRestAreas(
    first: HighwayFacility,
    second: HighwayFacility,
    maxCoordinateDelta: Double = 0.001
): Boolean {
    if (!maxCoordinateDelta.isFinite() || maxCoordinateDelta < 0.0) return false
    val firstType = resolvedHighwayRestAreaType(first) ?: return false
    val secondType = resolvedHighwayRestAreaType(second) ?: return false
    if (firstType != secondType) return false

    val firstName = normalizeHighwayRestAreaNameForMatch(first.name)
    if (firstName.isBlank() || firstName != normalizeHighwayRestAreaNameForMatch(second.name)) {
        return false
    }
    val firstDirection = normalizeHighwayFacilityDirection(first.direction)
        ?: inferHighwayFacilityDirection(first.name)
    val secondDirection = normalizeHighwayFacilityDirection(second.direction)
        ?: inferHighwayFacilityDirection(second.name)
    // An explicit conflict is decisive. A missing direction is not a conflict,
    // but it requires near-identical coordinates so an unknown-direction polygon
    // cannot absorb a different carriageway's service area.
    if (firstDirection != null && secondDirection != null &&
        firstDirection != secondDirection
    ) return false

    // When either source omits 上り/下り, keep matching deliberately local.
    // Explicit same-direction records may use the wider tolerance for differing
    // site centroids because the direction independently disambiguates carriageways.
    val coordinateTolerance = if (firstDirection == null || secondDirection == null) {
        minOf(maxCoordinateDelta, 0.0002)
    } else {
        maxCoordinateDelta
    }

    val firstLat = first.latitude ?: return false
    val firstLon = first.longitude ?: return false
    val secondLat = second.latitude ?: return false
    val secondLon = second.longitude ?: return false
    return kotlin.math.abs(firstLat - secondLat) <= coordinateTolerance &&
        kotlin.math.abs(firstLon - secondLon) <= coordinateTolerance
}

/** True when a provider has a typed stop but its optional name was not supplied. */
fun hasUnnamedHighwayRestAreaLabel(name: String): Boolean {
    val normalized = java.text.Normalizer.normalize(name, java.text.Normalizer.Form.NFKC)
        .replace(Regex("[\\s　]+"), "")
    return normalized.isBlank() || normalized.contains("名称未登録")
}

/**
 * Match a name-less provider rest stop to a named facility only by verified type,
 * compatible direction and near-identical coordinates. Route-progress proximity
 * must still be checked by the caller.
 */
fun areSameHighwayRestAreasWhenNameMissing(
    first: HighwayFacility,
    second: HighwayFacility,
    maxCoordinateDelta: Double = 0.001
): Boolean {
    if (!maxCoordinateDelta.isFinite() || maxCoordinateDelta < 0.0) return false
    if (!hasUnnamedHighwayRestAreaLabel(first.name) &&
        !hasUnnamedHighwayRestAreaLabel(second.name)
    ) return false
    val firstType = resolvedHighwayRestAreaType(first) ?: return false
    val secondType = resolvedHighwayRestAreaType(second) ?: return false
    if (firstType != secondType) return false

    val firstDirection = normalizeHighwayFacilityDirection(first.direction)
        ?: inferHighwayFacilityDirection(first.name)
    val secondDirection = normalizeHighwayFacilityDirection(second.direction)
        ?: inferHighwayFacilityDirection(second.name)
    if (firstDirection != null && secondDirection != null &&
        firstDirection != secondDirection
    ) return false
    val tolerance = if (firstDirection == null || secondDirection == null) {
        minOf(maxCoordinateDelta, 0.0002)
    } else {
        maxCoordinateDelta
    }

    val firstLat = first.latitude ?: return false
    val firstLon = first.longitude ?: return false
    val secondLat = second.latitude ?: return false
    val secondLon = second.longitude ?: return false
    return kotlin.math.abs(firstLat - secondLat) <= tolerance &&
        kotlin.math.abs(firstLon - secondLon) <= tolerance
}

/**
 * Match a route result to the map label that represents it.
 *
 * A nameless Mapbox rest stop may be promoted onto a named nationwide label.
 * That fallback is safe for selection only when both records still refer to
 * the same route progress; coordinate/name fallback alone could select a
 * different facility with the same type on another section of the route.
 */
fun areSameHighwayFacilitiesForMapSelection(
    first: HighwayFacility,
    second: HighwayFacility,
    maxRouteProgressDeltaMeters: Double = 120.0
): Boolean {
    if (first.sourceName == second.sourceName && first.facilityId == second.facilityId) {
        return true
    }
    if (areSameHighwayRestAreas(first, second) ||
        areSameHighwayJunctionLocations(first, second)
    ) return true

    if (!maxRouteProgressDeltaMeters.isFinite() || maxRouteProgressDeltaMeters < 0.0) {
        return false
    }
    val firstProgress = normalizeHighwayPanelProgress(first.routeProgressMeters) ?: return false
    val secondProgress = normalizeHighwayPanelProgress(second.routeProgressMeters) ?: return false
    return kotlin.math.abs(firstProgress - secondProgress) <= maxRouteProgressDeltaMeters &&
        areSameHighwayRestAreasWhenNameMissing(first, second)
}

enum class HighwayAmenity {
    GAS_STATION,
    RESTAURANT,
    SHOP,
    CONVENIENCE_STORE,
    PARK_AND_REST,
    RESTROOM,
    SHOWER,
    DRINKING_WATER,
    ATM,
    VENDING_MACHINE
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
    /** Normalized 上り/下り only; retain null for compass or inbound/outbound-only data. */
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
        require(routeProgressMeters == null || (routeProgressMeters.isFinite() && routeProgressMeters >= 0.0)) {
            "routeProgressMeters must be finite and not negative"
        }
        require(amenities.map { it.amenity }.distinct().size == amenities.size) {
            "each amenity may only appear once per facility"
        }
    }
}

/**
 * True when a facility has a displayable highway type. A generic REST_AREA is
 * eligible only when its own name unambiguously identifies SA or PA.
 */
fun HighwayFacility.isHighwayMapLabelFacility(): Boolean =
    when (type) {
        HighwayFacilityType.IC,
        HighwayFacilityType.SMART_IC,
        HighwayFacilityType.JCT,
        HighwayFacilityType.SA,
        HighwayFacilityType.PA -> true
        HighwayFacilityType.REST_AREA ->
            highwayRestAreaTypeFromName(name) in setOf(
                HighwayFacilityType.SA,
                HighwayFacilityType.PA
            )
    }

/**
 * An IC can be selected as an entrance only while it is still ahead of the
 * current route position. Keep a small tolerance for GPS/projection jitter.
 */
fun HighwayFacility.isUpcomingHighwayIc(
    currentProgressMeters: Double?,
    passedToleranceMeters: Double = 5.0
): Boolean {
    if (type !in setOf(HighwayFacilityType.IC, HighwayFacilityType.SMART_IC) ||
        !passedToleranceMeters.isFinite() || passedToleranceMeters < 0.0
    ) return false
    val progress = normalizeHighwayPanelProgress(routeProgressMeters) ?: return false
    val current = normalizeHighwayPanelProgress(currentProgressMeters) ?: return true
    return progress >= current - passedToleranceMeters
}

/**
 * Resolve the selected panel/map facility after an asynchronous provider refresh.
 * Preserve the selected physical facility across source-ID changes; otherwise
 * select the nearest displayable facility still ahead. Return -1 when none remain.
 */
fun resolveHighwayFacilitySelectionIndex(
    facilities: List<HighwayFacility>,
    previouslySelected: HighwayFacility?,
    currentProgressMeters: Double?
): Int {
    val progress = normalizeHighwayPanelProgress(currentProgressMeters)
    val preservedIndex = previouslySelected?.let { selected ->
        facilities.indexOfFirst { candidate ->
            candidate.isHighwayMapLabelFacility() &&
                (progress == null ||
                    candidate.routeProgressMeters?.let { it >= progress - 30.0 } == true) &&
                ((candidate.sourceName == selected.sourceName &&
                    candidate.facilityId == selected.facilityId) ||
                    areSameHighwayFacilityForSelection(selected, candidate))
        }.takeIf { it >= 0 }
    }
    if (preservedIndex != null) return preservedIndex

    progress ?: return -1
    return facilities.withIndex()
        .filter { (_, facility) ->
            facility.isHighwayMapLabelFacility() &&
                facility.routeProgressMeters?.let { it >= progress - 30.0 } == true
        }
        .minByOrNull { it.value.routeProgressMeters ?: Double.MAX_VALUE }
        ?.index ?: -1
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
 * Provider boundary for route-matched highway facility datasets, including OpenStreetMap.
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

/** Reject invalid latitude/longitude pairs before geometry or distance calculations. */
internal fun isValidGeographicCoordinate(latitude: Double, longitude: Double): Boolean =
    latitude.isFinite() && longitude.isFinite() &&
        latitude in -90.0..90.0 && longitude in -180.0..180.0

/**
 * A cumulative route-distance array is valid only when it aligns with the
 * geometry, begins at the route origin, and never moves backwards.
 */
internal fun isValidRouteCumulativeDistances(
    cumulative: List<Double>,
    expectedPointCount: Int
): Boolean {
    if (expectedPointCount < 2 || cumulative.size != expectedPointCount) return false
    val first = cumulative.firstOrNull() ?: return false
    return first.isFinite() && kotlin.math.abs(first) <= 0.000001 &&
        cumulative.all { it.isFinite() } &&
        cumulative.zipWithNext().all { (previous, current) -> current >= previous }
}

/**
 * Accept only a usable non-negative route progress value for highway-panel
 * filtering and distance calculations. Invalid GPS/intermediate values are
 * treated as not-yet-available instead of hiding the entire facility list.
 */
fun normalizeHighwayPanelProgress(progressMeters: Double?): Double? =
    progressMeters?.takeIf { it.isFinite() && it >= 0.0 }

/**
 * Stable route ordering for facilities already matched by a provider.
 * Unknown route positions are excluded rather than guessed from list order.
 */
fun orderFacilitiesAlongRoute(facilities: List<HighwayFacility>): List<HighwayFacility> =
    facilities.filter { normalizeHighwayPanelProgress(it.routeProgressMeters) != null }
        .sortedBy { it.routeProgressMeters }

/**
 * Attach route progress to source-verified facilities using their coordinates.
 *
 * Each facility is projected onto the nearest segment of the selected route.
 * Facilities farther than maxDistanceMeters are excluded, rather than being
 * assigned an approximate position. The route's own cumulative distances are
 * used when available; otherwise they are calculated from its geometry.
 */
fun matchFacilitiesToRoute(
    facilities: List<HighwayFacility>,
    route: Route,
    maxDistanceMeters: Double = 250.0,
    allowedProgressRanges: List<ClosedFloatingPointRange<Double>>? = null
): List<HighwayFacility> {
    require(maxDistanceMeters.isFinite() && maxDistanceMeters >= 0.0) {
        "maxDistanceMeters must be finite and not negative"
    }
    if (route.pts.size < 2) return emptyList()
    if (route.pts.any { point ->
        !isValidGeographicCoordinate(point.latitude(), point.longitude())
    }) return emptyList()
    val validAllowedRanges = allowedProgressRanges?.filter { range ->
        range.start.isFinite() && range.endInclusive.isFinite() &&
            range.start >= 0.0 && range.endInclusive >= range.start
    }
    if (allowedProgressRanges != null && validAllowedRanges.isNullOrEmpty()) return emptyList()

    // Nationwide datasets contain facilities across the entire country. Reject
    // points outside the route's expanded bounding box before projecting them
    // against every route segment.
    val minRouteLatitude = route.pts.minOf { it.latitude() }
    val maxRouteLatitude = route.pts.maxOf { it.latitude() }
    val minRouteLongitude = route.pts.minOf { it.longitude() }
    val maxRouteLongitude = route.pts.maxOf { it.longitude() }
    val maxAbsRouteLatitude = maxOf(kotlin.math.abs(minRouteLatitude), kotlin.math.abs(maxRouteLatitude))
        .coerceAtMost(85.0)
    val latitudeMargin = maxDistanceMeters / 110_540.0
    val metersPerLongitudeDegree = 111_320.0 * kotlin.math.cos(Math.toRadians(maxAbsRouteLatitude))
    val longitudeMargin = maxDistanceMeters / metersPerLongitudeDegree.coerceAtLeast(1.0)
    val minAllowedLatitude = minRouteLatitude - latitudeMargin
    val maxAllowedLatitude = maxRouteLatitude + latitudeMargin
    val minAllowedLongitude = minRouteLongitude - longitudeMargin
    val maxAllowedLongitude = maxRouteLongitude + longitudeMargin

    // Reject malformed cumulative distances; recompute them from route geometry.
    val suppliedCumulativeIsValid =
        isValidRouteCumulativeDistances(route.cum, route.pts.size)

    val cumulative = if (suppliedCumulativeIsValid) {
        route.cum
    } else {
        buildList {
            add(0.0)
            for (i in 1 until route.pts.size) {
                add(last() + dm(route.pts[i - 1], route.pts[i]))
            }
        }
    }

    return facilities.mapNotNull { facility ->
        val lat = facility.latitude?.takeIf { it.isFinite() && it in -90.0..90.0 }
            ?: return@mapNotNull null
        val lon = facility.longitude?.takeIf { it.isFinite() && it in -180.0..180.0 }
            ?: return@mapNotNull null
        if (lat !in minAllowedLatitude..maxAllowedLatitude ||
            lon !in minAllowedLongitude..maxAllowedLongitude
        ) return@mapNotNull null
        var bestDistance = Double.POSITIVE_INFINITY
        var bestProgress: Double? = null

        for (i in 0 until route.pts.lastIndex) {
            val segmentProgressStart = cumulative[i]
            val segmentProgressEnd = cumulative[i + 1]
            val progressSpan = segmentProgressEnd - segmentProgressStart
            if (!progressSpan.isFinite() || progressSpan <= 0.0) continue

            val a = route.pts[i]
            val b = route.pts[i + 1]
            // Local equirectangular projection in meters; adequate for short
            // route segments and avoids treating latitude/longitude as meters.
            val meanLatRad = Math.toRadians((a.latitude() + b.latitude() + lat) / 3.0)
            val metersPerLon = 111_320.0 * kotlin.math.cos(meanLatRad)
            val metersPerLat = 110_540.0
            val bx = (b.longitude() - a.longitude()) * metersPerLon
            val by = (b.latitude() - a.latitude()) * metersPerLat
            val px = (lon - a.longitude()) * metersPerLon
            val py = (lat - a.latitude()) * metersPerLat
            val lengthSquared = bx * bx + by * by
            val segmentLength = kotlin.math.sqrt(lengthSquared)
            if (segmentLength < 0.01) continue
            val projectedT = (px * bx + py * by) / lengthSquared

            // Evaluate clipped intervals directly instead of allocating a
            // temporary list for every route segment and every facility.
            if (allowedProgressRanges == null) {
                val t = projectedT.coerceIn(0.0, 1.0)
                val dx = px - t * bx
                val dy = py - t * by
                val distance = kotlin.math.sqrt(dx * dx + dy * dy)
                if (distance < bestDistance) {
                    bestDistance = distance
                    bestProgress = segmentProgressStart + progressSpan * t
                }
            } else {
                for (range in validAllowedRanges.orEmpty()) {
                    val clipStart = maxOf(segmentProgressStart, range.start)
                    val clipEnd = minOf(segmentProgressEnd, range.endInclusive)
                    if (clipEnd <= clipStart) continue
                    val minT = ((clipStart - segmentProgressStart) / progressSpan).coerceIn(0.0, 1.0)
                    val maxT = ((clipEnd - segmentProgressStart) / progressSpan).coerceIn(0.0, 1.0)
                    if (maxT < minT) continue
                    val t = projectedT.coerceIn(minT, maxT)
                    val dx = px - t * bx
                    val dy = py - t * by
                    val distance = kotlin.math.sqrt(dx * dx + dy * dy)
                    if (distance < bestDistance) {
                        bestDistance = distance
                        bestProgress = segmentProgressStart + progressSpan * t
                    }
                }
            }
        }

        // 日本のSA/PAは上下線で敷地ポリゴンを共有する場合がある。
        // 左右位置だけで除外せず、まず選択ルートの高速道路区間内で照合する。
        if (!bestDistance.isFinite() ||
            bestDistance > maxDistanceMeters || bestProgress == null || !bestProgress.isFinite()
        ) null else facility.copy(routeProgressMeters = bestProgress)
    }.sortedBy { it.routeProgressMeters }
}

