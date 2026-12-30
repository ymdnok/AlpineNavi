package com.example.alpinenavi

import com.mapbox.geojson.Point
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RoutePointIndexTest {
    @Test
    fun nearestReturnsClosestRouteVertexForNormalManeuverPoints() {
        val index = RoutePointIndex(
            listOf(
                Point.fromLngLat(139.0, 35.0),
                Point.fromLngLat(139.005, 35.0),
                Point.fromLngLat(139.01, 35.0)
            )
        )

        assertEquals(1, index.nearest(Point.fromLngLat(139.0049, 35.0)))
        assertEquals(2, index.nearest(Point.fromLngLat(139.0099, 35.0)))
    }

    @Test
    fun rejectsValidButDistantIntersectionCoordinates() {
        val index = RoutePointIndex(
            listOf(
                Point.fromLngLat(139.0, 35.0),
                Point.fromLngLat(139.01, 35.0)
            )
        )

        assertNull(index.nearest(Point.fromLngLat(140.0, 36.0)))
    }

    @Test
    fun rejectsInvalidQueryAndGeometryCoordinates() {
        val validIndex = RoutePointIndex(listOf(Point.fromLngLat(139.0, 35.0)))
        assertNull(validIndex.nearest(Point.fromLngLat(Double.NaN, 35.0)))

        val invalidIndex = RoutePointIndex(
            listOf(
                Point.fromLngLat(139.0, 35.0),
                Point.fromLngLat(181.0, 35.0)
            )
        )
        assertNull(invalidIndex.nearest(Point.fromLngLat(139.0, 35.0)))
    }
}
