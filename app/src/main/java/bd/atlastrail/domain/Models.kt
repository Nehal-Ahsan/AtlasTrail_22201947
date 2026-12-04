package bd.atlastrail.domain

data class Landmark(
    val id: Long, val title: String, val lat: Double, val lon: Double,
    val image: String, val score: Double, val visits: Int, val averageDistance: Double?
)

data class Visit(
    val id: String, val landmarkId: Long, val title: String,
    val lat: Double, val lon: Double, val time: Long,
    val jobId: Long? = null, val status: String = "queued",
    val distance: Double? = null, val error: String? = null
)

data class JobReply(val id: Long, val status: String, val distance: Double?, val error: String?)

object TrailRules {
    fun validCoordinates(lat: Double, lon: Double) = lat.isFinite() && lon.isFinite() && lat in -90.0..90.0 && lon in -180.0..180.0
    fun filter(rows: List<Landmark>, minimum: Double?, descending: Boolean): List<Landmark> {
        val selected = rows.filter { minimum == null || it.score >= minimum }
        return if (descending) selected.sortedByDescending { it.score } else selected.sortedBy { it.score }
    }
    // Scores are server-defined, so the marker palette is relative to the visible dataset.
    fun scoreBand(score: Double, min: Double, max: Double): Int {
        if (max <= min) return 1
        val fraction = (score - min) / (max - min)
        return when { fraction < 1.0 / 3 -> 0; fraction < 2.0 / 3 -> 1; else -> 2 }
    }
    fun retryableHttp(code: Int) = code == 408 || code == 429 || code in 500..599
    fun isTerminal(status: String) = status == "done" || status == "failed"
    fun allowedImage(mime: String?, bytes: Int) = mime in setOf("image/jpeg", "image/png", "image/webp") && bytes in 1..2_000_000
}
