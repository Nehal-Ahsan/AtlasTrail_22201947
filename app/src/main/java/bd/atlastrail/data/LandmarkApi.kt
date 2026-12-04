package bd.atlastrail.data

import bd.atlastrail.BuildConfig
import bd.atlastrail.domain.*
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

class ApiException(val code: Int, message: String) : IOException(message)

object LandmarkApi {
    private const val ROOT = "https://labs.anontech.info/cse489/exm3/"
    private val client = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS).writeTimeout(25, TimeUnit.SECONDS)
        .retryOnConnectionFailure(false).build()

    private fun request(action: String, body: RequestBody? = null, job: Long? = null): String {
        val url = (ROOT + "api.php").toHttpUrl().newBuilder()
            .addQueryParameter("action", action).addQueryParameter("key", BuildConfig.STUDENT_KEY)
        if (job != null) url.addQueryParameter("job_id", job.toString())
        val builder = Request.Builder().url(url.build()).header("Accept", "application/json")
        if (body != null) builder.post(body)
        return client.newCall(builder.build()).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val message = if (response.code == 403) "Student key is invalid or expired" else
                    runCatching {
                        JSONObject(text).optString("error").ifBlank { "HTTP ${response.code}" }
                    }.getOrDefault("HTTP ${response.code}")
                throw ApiException(response.code, message)
            }
            text
        }
    }


    fun landmarks(): List<Landmark> {
        val array = JSONArray(request("get_landmarks"))

        return (0 until array.length()).mapNotNull { index ->
            val row = array.optJSONObject(index)
                ?: return@mapNotNull null

            if (row.optInt("is_active", 1) == 0) {
                return@mapNotNull null
            }

            val id = row.optLong("id", -1L)
            val lat = row.optDouble("lat", Double.NaN)
            val lon = row.optDouble("lon", Double.NaN)

            if (id <= 0 || !TrailRules.validCoordinates(lat, lon)) {
                return@mapNotNull null
            }

            val title = row.optString("title", "").trim()
                .takeIf {
                    it.isNotBlank() &&
                            !it.equals("null", ignoreCase = true)
                } ?: "Untitled Landmark"

            Landmark(
                id = id,
                title = title,
                lat = lat,
                lon = lon,
                image = if (row.isNull("image")) ""
                else row.optString("image"),
                score = row.optDouble("score", 0.0)
                    .takeIf { it.isFinite() } ?: 0.0,
                visits = row.optInt("visit_count", 0),
                averageDistance = row.optDouble("avg_distance")
                    .takeIf { it.isFinite() }
            )
        }
    }

    fun submitVisit(visit: Visit): JobReply {
        val payload = JSONObject().put("landmark_id", visit.landmarkId)
            .put("user_lat", visit.lat).put("user_lon", visit.lon)
        return parseJob(
            request(
                "visit_landmark",
                payload.toString().toRequestBody("application/json".toMediaType())
            )
        )
    }

    fun poll(job: Long) = parseJob(request("get_job_status", job = job))
    private fun parseJob(text: String): JobReply {
        val row = JSONObject(text)
        return JobReply(
            row.getLong("job_id"), row.getString("status"),
            row.optDouble("distance").takeIf { it.isFinite() },
            row.optString("error").takeIf { it.isNotBlank() && it != "null" })
    }

    fun create(title: String, lat: Double, lon: Double, image: ByteArray?, mime: String?): Long {
        require(title.isNotBlank() && TrailRules.validCoordinates(lat, lon))
        val form = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("title", title).addFormDataPart("lat", lat.toString())
            .addFormDataPart("lon", lon.toString())
        if (image != null) {
            require(
                TrailRules.allowedImage(
                    mime,
                    image.size
                )
            ) { "Choose a JPEG, PNG or WebP under 2 MB" }
            val extension = when (mime) {
                "image/png" -> "png"; "image/webp" -> "webp"; else -> "jpg"
            }
            form.addFormDataPart(
                "image",
                "landmark.$extension",
                image.toRequestBody(mime!!.toMediaType())
            )
        }
        return JSONObject(request("create_landmark", form.build())).getLong("id")
    }

    fun setDeleted(id: Long, deleted: Boolean) {
        val reply = JSONObject(
            request(
                if (deleted) "delete_landmark" else "restore_landmark",
                FormBody.Builder().add("id", id.toString()).build()
            )
        )
        check(reply.optString("status") == if (deleted) "deleted" else "restored") { "Unexpected server response" }
    }

    fun imageUrl(path: String): String? {
        if (path.isBlank()) return null
        val resolved = ROOT.toHttpUrl().resolve(path) ?: return null
        return resolved.takeIf { it.isHttps && it.host == ROOT.toHttpUrl().host }?.toString()
    }
}
