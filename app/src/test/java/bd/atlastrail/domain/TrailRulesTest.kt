package bd.atlastrail.domain

import org.junit.Assert.*
import org.junit.Test

class TrailRulesTest {
    private fun item(id: Long, score: Double) = Landmark(id,"Place $id",23.7,90.4,"",score,0,null)
    @Test fun filtersAndSorts() {
        val rows = listOf(item(1,7.0),item(2,12.0),item(3,-1.0),item(4,7.0))
        assertEquals(listOf(2L,1L,4L),TrailRules.filter(rows,7.0,true).map { it.id })
        assertEquals(listOf(3L,1L,4L,2L),TrailRules.filter(rows,null,false).map { it.id })
        assertTrue(TrailRules.filter(rows,20.0,true).isEmpty())
    }
    @Test fun coordinateBoundaries() {
        assertTrue(TrailRules.validCoordinates(90.0,-180.0))
        assertFalse(TrailRules.validCoordinates(90.1,0.0))
        assertFalse(TrailRules.validCoordinates(Double.NaN,0.0))
        assertFalse(TrailRules.validCoordinates(0.0,Double.POSITIVE_INFINITY))
    }
    @Test fun scoreBands() {
        assertEquals(0,TrailRules.scoreBand(-5.0,-5.0,10.0))
        assertEquals(1,TrailRules.scoreBand(2.0,-5.0,10.0))
        assertEquals(2,TrailRules.scoreBand(10.0,-5.0,10.0))
        assertEquals(1,TrailRules.scoreBand(1.0,1.0,1.0))
    }
    @Test fun retryPolicy() {
        assertTrue(TrailRules.retryableHttp(429)); assertTrue(TrailRules.retryableHttp(503))
        assertFalse(TrailRules.retryableHttp(403)); assertFalse(TrailRules.retryableHttp(404))
        assertTrue(TrailRules.isTerminal("done")); assertTrue(TrailRules.isTerminal("failed"))
        assertFalse(TrailRules.isTerminal("pending")); assertFalse(TrailRules.isTerminal("queued"))
    }
    @Test fun imagePolicy() {
        assertTrue(TrailRules.allowedImage("image/png",2_000_000))
        assertFalse(TrailRules.allowedImage("image/png",2_000_001))
        assertFalse(TrailRules.allowedImage("image/gif",200))
        assertFalse(TrailRules.allowedImage("image/jpeg",0))
    }
}
