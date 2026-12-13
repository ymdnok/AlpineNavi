package com.example.alpinenavi

import android.location.Location as AndroidLocation
import android.animation.ValueAnimator
import com.mapbox.common.location.LocationError
import com.mapbox.geojson.Point
import com.mapbox.maps.plugin.locationcomponent.DefaultLocationProvider
import com.mapbox.maps.plugin.locationcomponent.LocationConsumer
import com.mapbox.maps.plugin.locationcomponent.LocationProvider
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

/**
 * Filters raw Mapbox location updates before they reach the rendered puck.
 * Stationary GPS scatter is held at the last accepted position; plausible
 * movement is released after consecutive moving samples.
 */
class FilteredLocationProvider(
    context: android.content.Context,
    private val acceptEveryUpdate: Boolean = false
) : LocationProvider {
    private val source = DefaultLocationProvider(context.applicationContext)
    private val consumers = ConcurrentHashMap<LocationConsumer, LocationConsumer>()

    override fun registerLocationConsumer(locationConsumer: LocationConsumer) {
        val filtered = FilteredConsumer(locationConsumer, acceptEveryUpdate)
        consumers.put(locationConsumer, filtered)?.let(source::unRegisterLocationConsumer)
        source.registerLocationConsumer(filtered)
    }

    override fun unRegisterLocationConsumer(locationConsumer: LocationConsumer) {
        consumers.remove(locationConsumer)?.let(source::unRegisterLocationConsumer)
    }

    private class FilteredConsumer(
        private val target: LocationConsumer,
        private val acceptEveryUpdate: Boolean
    ) : LocationConsumer {
        private var accepted: Point? = null
        private var lastRaw: Point? = null
        private var lastRawAt = 0L
        private var movingSamples = 0
        private var estimatedSpeed = 0f
        private var lastBearing: Double? = null
        private var lastAccuracy = 10.0

        override fun onLocationUpdated(vararg location: Point, options: (ValueAnimator.() -> Unit)?) {
            val point = location.lastOrNull() ?: return
            val now = System.currentTimeMillis()
            val previousRaw = lastRaw
            val elapsed = if (lastRawAt > 0L) ((now - lastRawAt) / 1000f).coerceAtLeast(0.1f) else 0f
            val rawDistance = previousRaw?.let { distance(it, point) } ?: 0f
            val rawSpeed = if (elapsed > 0f) rawDistance / elapsed else 0f

            // Reject impossible jumps and isolated high-speed GPS spikes.
            if (previousRaw != null && elapsed <= 5f && rawSpeed > 45f) return

            if (previousRaw != null && elapsed >= 0.5f) {
                if (rawSpeed >= 2.2f && rawDistance >= 1.5f) movingSamples = (movingSamples + 1).coerceAtMost(4)
                else movingSamples = (movingSamples - 1).coerceAtLeast(0)
                estimatedSpeed = estimatedSpeed * 0.65f + rawSpeed * 0.35f
            }

            val anchor = accepted
            val fromAnchor = anchor?.let { distance(it, point) } ?: Float.MAX_VALUE
            val stationaryThreshold = maxOf(5f, minOf(12f, (lastAccuracy * 0.5).toFloat()))
            val shouldAccept = acceptEveryUpdate || anchor == null ||
                (movingSamples >= 2 && fromAnchor >= 3f) ||
                (movingSamples < 2 && fromAnchor >= stationaryThreshold)

            lastRaw = point
            lastRawAt = now
            if (shouldAccept) {
                accepted = point
                target.onLocationUpdated(point, options = options)
            }
        }

        override fun onBearingUpdated(vararg bearing: Double, options: (ValueAnimator.() -> Unit)?) {
            val value = bearing.lastOrNull() ?: return
            if (movingSamples < 2 || estimatedSpeed < 2.2f) return
            val previous = lastBearing
            val smoothed = if (previous == null) value else {
                var delta = (value - previous + 540.0) % 360.0 - 180.0
                if (abs(delta) > 55.0) delta = delta.coerceIn(-55.0, 55.0)
                (previous + delta * 0.35 + 360.0) % 360.0
            }
            lastBearing = smoothed
            target.onBearingUpdated(smoothed, options = options)
        }

        override fun onPuckLocationAnimatorDefaultOptionsUpdated(options: ValueAnimator.() -> Unit) {
            target.onPuckLocationAnimatorDefaultOptionsUpdated(options)
        }

        override fun onPuckBearingAnimatorDefaultOptionsUpdated(options: ValueAnimator.() -> Unit) {
            target.onPuckBearingAnimatorDefaultOptionsUpdated(options)
        }

        override fun onHorizontalAccuracyRadiusUpdated(vararg radius: Double, options: (ValueAnimator.() -> Unit)?) {
            radius.lastOrNull()?.let { lastAccuracy = it.coerceIn(3.0, 100.0) }
            target.onHorizontalAccuracyRadiusUpdated(*radius, options = options)
        }

        override fun onPuckAccuracyRadiusAnimatorDefaultOptionsUpdated(options: ValueAnimator.() -> Unit) {
            target.onPuckAccuracyRadiusAnimatorDefaultOptionsUpdated(options)
        }

        override fun onError(error: LocationError) {
            target.onError(error)
        }

        private fun distance(a: Point, b: Point): Float {
            val result = FloatArray(1)
            AndroidLocation.distanceBetween(a.latitude(), a.longitude(), b.latitude(), b.longitude(), result)
            return result[0]
        }
    }
}


/** Supplies simulated route positions to a Mapbox location puck during demo driving. */
class DemoLocationProvider : LocationProvider {
    private val consumers = ConcurrentHashMap.newKeySet<LocationConsumer>()
    @Volatile private var latestPoint: Point? = null
    @Volatile private var latestBearing: Double? = null

    override fun registerLocationConsumer(locationConsumer: LocationConsumer) {
        consumers.add(locationConsumer)
        latestPoint?.let { locationConsumer.onLocationUpdated(it, options = null) }
        latestBearing?.let { locationConsumer.onBearingUpdated(it, options = null) }
    }

    override fun unRegisterLocationConsumer(locationConsumer: LocationConsumer) {
        consumers.remove(locationConsumer)
    }

    fun update(point: Point?, bearing: Double?) {
        if (point == null) return
        latestPoint = point
        latestBearing = bearing
        consumers.forEach { consumer ->
            consumer.onLocationUpdated(point, options = null)
            if (bearing != null) consumer.onBearingUpdated(bearing, options = null)
        }
    }
}
