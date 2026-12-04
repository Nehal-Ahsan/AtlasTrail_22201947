package bd.atlastrail.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import bd.atlastrail.domain.*

class TrailStore private constructor(context: Context) : SQLiteOpenHelper(context, "atlas_trail.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE landmarks(id INTEGER PRIMARY KEY,title TEXT NOT NULL,lat REAL,lon REAL,image TEXT,score REAL,visits INTEGER,average REAL)")
        db.execSQL("CREATE TABLE visits(id TEXT PRIMARY KEY, landmark_id INTEGER,title TEXT,lat REAL,lon REAL,time INTEGER,job_id INTEGER,status TEXT,distance REAL,error TEXT)")
        db.execSQL("CREATE TABLE deleted(id INTEGER PRIMARY KEY,title TEXT NOT NULL)")
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
    @Synchronized fun refreshLandmarks() = replaceLandmarks(LandmarkApi.landmarks())
    @Synchronized fun changeDeletion(id: Long, remove: Boolean, row: Landmark?) {
        LandmarkApi.setDeleted(id, remove)
        if (remove && row != null) recordDeleted(row) else forgetDeleted(id)
    }
    private fun replaceLandmarks(rows: List<Landmark>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("landmarks", null, null)
            rows.forEach { row ->
                db.insertOrThrow("landmarks", null, ContentValues().apply {
                    put("id",row.id); put("title",row.title); put("lat",row.lat); put("lon",row.lon)
                    put("image",row.image); put("score",row.score); put("visits",row.visits); put("average",row.averageDistance)
                })
                db.delete("deleted", "id=?", arrayOf(row.id.toString()))
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }
    fun landmarks(): List<Landmark> = readableDatabase.rawQuery("SELECT * FROM landmarks ORDER BY title", null).use { c ->
        buildList { while(c.moveToNext()) add(Landmark(c.long("id"), c.str("title"), c.double("lat"), c.double("lon"), c.str("image"), c.double("score"), c.getInt(c.getColumnIndexOrThrow("visits")), c.maybeDouble("average"))) }
    }
    fun insertVisit(row: Visit) {
        writableDatabase.insertOrThrow("visits", null, ContentValues().apply {
            put("id",row.id); put("landmark_id",row.landmarkId); put("title",row.title); put("lat",row.lat); put("lon",row.lon); put("time",row.time); put("status",row.status)
        })
    }
    fun visits(): List<Visit> = readableDatabase.rawQuery("SELECT * FROM visits ORDER BY time DESC", null).use { c ->
        buildList { while(c.moveToNext()) add(c.visit()) }
    }
    fun visit(id: String): Visit? = readableDatabase.rawQuery("SELECT * FROM visits WHERE id=?", arrayOf(id)).use { if(it.moveToFirst()) it.visit() else null }
    fun outstanding(): List<String> = readableDatabase.rawQuery("SELECT id FROM visits WHERE status IN ('queued','pending')",null).use { c -> buildList { while(c.moveToNext()) add(c.getString(0)) } }
    fun updateVisit(id: String, job: Long?, status: String, distance: Double? = null, error: String? = null) {
        writableDatabase.update("visits", ContentValues().apply { put("job_id",job); put("status",status); put("distance",distance); put("error",error) }, "id=?",arrayOf(id))
    }
    fun recordDeleted(row: Landmark) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.insertWithOnConflict("deleted",null,ContentValues().apply { put("id",row.id); put("title",row.title) }, SQLiteDatabase.CONFLICT_REPLACE)
            db.delete("landmarks","id=?",arrayOf(row.id.toString()))
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }
    fun forgetDeleted(id: Long) { writableDatabase.delete("deleted","id=?",arrayOf(id.toString())) }
    fun deleted(): List<Pair<Long,String>> = readableDatabase.rawQuery("SELECT * FROM deleted ORDER BY title",null).use { c -> buildList { while(c.moveToNext()) add(c.long("id") to c.str("title")) } }
    private fun Cursor.visit() = Visit(str("id"),long("landmark_id"),str("title"),double("lat"),double("lon"),long("time"),maybeLong("job_id"),str("status"),maybeDouble("distance"),maybeString("error"))
    private fun Cursor.str(name: String) = getString(getColumnIndexOrThrow(name)) ?: ""
    private fun Cursor.long(name: String) = getLong(getColumnIndexOrThrow(name))
    private fun Cursor.double(name: String) = getDouble(getColumnIndexOrThrow(name))
    private fun Cursor.maybeLong(name: String) = getColumnIndexOrThrow(name).let { if(isNull(it)) null else getLong(it) }
    private fun Cursor.maybeDouble(name: String) = getColumnIndexOrThrow(name).let { if(isNull(it)) null else getDouble(it) }
    private fun Cursor.maybeString(name: String) = getColumnIndexOrThrow(name).let { if(isNull(it)) null else getString(it) }
    companion object {
        @Volatile private var instance: TrailStore? = null
        fun open(context: Context): TrailStore = instance ?: synchronized(this) { instance ?: TrailStore(context.applicationContext).also { instance = it } }
    }
}
