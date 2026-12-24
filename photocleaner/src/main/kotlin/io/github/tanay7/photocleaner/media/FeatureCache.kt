package io.github.tanay7.photocleaner.media

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.util.Log
import io.github.tanay7.photocleaner.core.ImageFeatures

/** What was learnt about one file: its fingerprint, and for photos what its pixels look like. */
class FeatureRow(
    val key: String,
    val size: Long,
    val modified: Long,
    /** SHA-256 of the whole file (hex), or null when it couldn't be read. */
    val sha: String?,
    /** Full-size pixels after rotation, 0 when unknown. */
    val width: Int,
    val height: Int,
    /** Capture time from EXIF (seconds, by the camera's own clock: see ExifTime) and camera make and model, when the photo has them. */
    val takenAt: Double?,
    val camera: String?,
    /** Null when only the fingerprint was needed, or the photo couldn't be decoded. */
    val features: ImageFeatures?,
    val error: String?,
    /**
     * Read from the file's own bytes (true), or from the copy Android hands out with the place a
     * photo was taken blanked out (false: the app lacked the media-location permission, or Android
     * didn't give the own bytes). The two give different fingerprints for the same file, so they are
     * never compared with each other.
     */
    val original: Boolean = true,
) {
    /**
     * Still describes the file: same size, not changed since, read the same way. (A file that stops
     * the app stays left out however it would be read.)
     */
    fun matches(m: MediaItem, original: Boolean) =
        size == m.size && modified == m.modified && m.size > 0 && (this.original == original || error == Analyzer.QUARANTINED)
}

/**
 * Remembers fingerprints between scans (a SQLite database in the app's private storage), so a second
 * scan only reads new and changed files. Rows are found by MediaStore id and checked against the
 * file's size and modification time.
 *
 * A cache must never stop a scan: a damaged database is deleted and started again, and when the
 * storage is full the rows just aren't kept this time.
 */
class FeatureCache(private val ctx: Context) : SQLiteOpenHelper(ctx, NAME, null, ALGO) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE features (
                key TEXT PRIMARY KEY, size INTEGER, modified INTEGER, sha TEXT, w INTEGER, h INTEGER,
                taken REAL, camera TEXT, analysed INTEGER, phash INTEGER, v0 INTEGER, v1 INTEGER, v2 INTEGER,
                v3 INTEGER, crop INTEGER, f0 INTEGER, f1 INTEGER, f2 INTEGER, f3 INTEGER, c0 INTEGER,
                c1 INTEGER, c2 INTEGER, c3 INTEGER, flat INTEGER, cb REAL, cr REAL, sat REAL, mean REAL,
                contrast REAL, sharp REAL, detail REAL, med REAL, black REAL, white REAL, error TEXT,
                orig INTEGER)""",
        )
        // The grids are most of what is known about a photo, and are needed for few photos: in a
        // table of their own, loading the fingerprints reads none of them.
        db.execSQL("CREATE TABLE grids (key TEXT PRIMARY KEY, grid BLOB)")
    }

    /** A new algorithm version recomputes everything: the old fingerprints aren't comparable. */
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        db.execSQL("DROP TABLE IF EXISTS features")
        db.execSQL("DROP TABLE IF EXISTS grids")
        onCreate(db)
    }

    override fun onDowngrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = onUpgrade(db, oldVersion, newVersion)

    fun load(): HashMap<String, FeatureRow> = try {
        read()
    } catch (e: Exception) {
        Log.w(TAG, "Fingerprint cache unreadable, starting a new one", e)
        reset()
        HashMap()
    }

    private fun read(): HashMap<String, FeatureRow> {
        val out = HashMap<String, FeatureRow>()
        readableDatabase.rawQuery("SELECT * FROM features", null).use { c ->
            // Each column's place is looked up once, not for every row.
            fun at(name: String) = c.getColumnIndexOrThrow(name)
            fun four(name: String) = IntArray(4) { at("$name$it") }
            val key = at("key"); val size = at("size"); val modified = at("modified"); val sha = at("sha")
            val w = at("w"); val h = at("h"); val taken = at("taken"); val camera = at("camera")
            val error = at("error"); val orig = at("orig"); val analysed = at("analysed")
            val phash = at("phash"); val variants = four("v"); val crop = at("crop"); val fine = four("f"); val cropFine = four("c")
            val flat = at("flat"); val cb = at("cb"); val cr = at("cr"); val sat = at("sat"); val mean = at("mean")
            val contrast = at("contrast"); val sharp = at("sharp"); val detail = at("detail"); val med = at("med")
            val black = at("black"); val white = at("white")
            fun longs(columns: IntArray) = LongArray(4) { c.getLong(columns[it]) }
            fun flt(column: Int): Float = if (c.isNull(column)) Float.NaN else c.getFloat(column)
            while (c.moveToNext()) {
                val features = if (c.getInt(analysed) == 0) null else ImageFeatures(
                    phash = c.getLong(phash),
                    variants = longs(variants),
                    cropHash = c.getLong(crop),
                    fine = longs(fine),
                    cropFine = longs(cropFine),
                    flat = c.getInt(flat) != 0,
                    cb = flt(cb),
                    cr = flt(cr),
                    saturation = flt(sat),
                    mean = flt(mean),
                    contrast = flt(contrast),
                    sharpness = flt(sharp),
                    detail = flt(detail),
                    median = flt(med),
                    black = flt(black),
                    white = flt(white),
                )
                val row = FeatureRow(
                    key = c.getString(key),
                    size = c.getLong(size),
                    modified = c.getLong(modified),
                    sha = c.getString(sha),
                    width = c.getInt(w),
                    height = c.getInt(h),
                    takenAt = if (c.isNull(taken)) null else c.getDouble(taken),
                    camera = c.getString(camera),
                    features = features,
                    error = c.getString(error),
                    original = c.getInt(orig) != 0,
                )
                out[row.key] = row
            }
        }
        return out
    }

    /** Keeps [rows]; false if they couldn't be written (they are then only known for this scan). */
    fun save(rows: Collection<FeatureRow>): Boolean {
        if (rows.isEmpty()) return true
        return try {
            write(rows)
            true
        } catch (e: Exception) {
            Log.w(TAG, "Fingerprints not kept (${rows.size})", e)
            false
        }
    }

    /**
     * The grid ([ImageFeatures.grid]) saved for the file of [key], or null. May be called from
     * several threads at once.
     */
    fun grid(key: String): ByteArray? = try {
        readableDatabase.rawQuery("SELECT grid FROM grids WHERE key = ?", arrayOf(key)).use { c ->
            if (c.moveToFirst() && !c.isNull(0)) c.getBlob(0) else null
        }
    } catch (e: Exception) {
        Log.w(TAG, "Couldn't read a grid", e)
        null
    }

    private fun write(rows: Collection<FeatureRow>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            for (r in rows) {
                val v = ContentValues()
                v.put("key", r.key)
                v.put("size", r.size)
                v.put("modified", r.modified)
                v.put("sha", r.sha)
                v.put("w", r.width)
                v.put("h", r.height)
                v.put("taken", r.takenAt)
                v.put("camera", r.camera)
                v.put("error", r.error)
                v.put("orig", if (r.original) 1 else 0)
                val f = r.features
                v.put("analysed", if (f != null) 1 else 0)
                if (f != null) {
                    v.put("phash", f.phash)
                    v.put("v0", f.variants[0])
                    v.put("v1", f.variants[1])
                    v.put("v2", f.variants[2])
                    v.put("v3", f.variants[3])
                    v.put("crop", f.cropHash)
                    for (k in 0 until 4) {
                        v.put("f$k", f.fine[k])
                        v.put("c$k", f.cropFine[k])
                    }
                    v.put("flat", if (f.flat) 1 else 0)
                    v.put("cb", f.cb)
                    v.put("cr", f.cr)
                    v.put("sat", f.saturation)
                    v.put("mean", f.mean)
                    v.put("contrast", f.contrast)
                    if (f.sharpness.isNaN()) v.putNull("sharp") else v.put("sharp", f.sharpness)
                    v.put("detail", f.detail)
                    v.put("med", f.median)
                    v.put("black", f.black)
                    v.put("white", f.white)
                }
                db.insertWithOnConflict("features", null, v, SQLiteDatabase.CONFLICT_REPLACE)
                // The grid of what the file looks like now, or none: never one left from before it changed.
                val grid = f?.grid
                if (grid != null) {
                    val g = ContentValues()
                    g.put("key", r.key)
                    g.put("grid", grid)
                    db.insertWithOnConflict("grids", null, g, SQLiteDatabase.CONFLICT_REPLACE)
                } else {
                    db.delete("grids", "key = ?", arrayOf(r.key))
                }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /**
     * Forgets files that no longer exist, so the cache doesn't grow forever. Only on the [volumes]
     * that are in the phone: what is known about an SD card stays while the card is out.
     */
    fun prune(liveKeys: Set<String>, known: Collection<String>, volumes: Set<String>) {
        val gone = known.filter { it !in liveKeys && it.substringBefore('/') in volumes }
        if (gone.isEmpty()) return
        try {
            val db = writableDatabase
            db.beginTransaction()
            try {
                for (k in gone) {
                    db.delete("features", "key = ?", arrayOf(k))
                    db.delete("grids", "key = ?", arrayOf(k))
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Couldn't forget deleted files", e)
        }
    }

    /** Deletes the database file; the next use creates a new, empty one. */
    private fun reset() {
        try {
            close()
            ctx.deleteDatabase(NAME)
        } catch (e: Exception) {
            Log.w(TAG, "Couldn't delete the fingerprint cache", e)
        }
    }

    companion object {
        /**
         * Raising this recomputes every cached fingerprint (the database version). 4: photos are
         * decoded at a power-of-two reduction, capture times are the camera's own clock, and every
         * photo has a grid that tells an edit of part of it from a re-save, in a table of its own.
         */
        const val ALGO = 4
        private const val NAME = "photo_cleaner_features.db"
        private const val TAG = "PhotoCleaner"
    }
}
