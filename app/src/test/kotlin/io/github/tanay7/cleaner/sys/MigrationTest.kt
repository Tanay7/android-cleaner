package io.github.tanay7.cleaner.sys

import android.app.Activity
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import io.github.tanay7.cleaner.core.TestTree
import io.github.tanay7.cleaner.ui.AppearanceActivity
import io.github.tanay7.cleaner.ui.Look
import io.github.tanay7.cleaner.ui.MainActivity
import io.github.tanay7.cleaner.ui.SettingsActivity
import io.github.tanay7.photocleaner.core.ImageFeatures
import io.github.tanay7.photocleaner.media.FeatureCache
import io.github.tanay7.photocleaner.media.FeatureRow
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File

/** What an older version (or a damaged file) left in the app's own storage: carried over, or started again. */
@RunWith(RobolectricTestRunner::class)
class MigrationTest {
    private val ctx: Context get() = RuntimeEnvironment.getApplication()
    private val saved get() = ctx.getSharedPreferences("cleaner", Context.MODE_PRIVATE)
    private val fingerprints: File get() = ctx.getDatabasePath("photo_cleaner_features.db")
    private lateinit var t: TestTree

    @Before
    fun setUp() {
        t = TestTree()
        Storage.forceFiles = false
        Storage.forceUsage = false
        Storage.forceVolumes = listOf(t.volume())
        Storage.forceSpace = longArrayOf(256_000_000_000, 97_400_000_000)
        saved.edit().clear().commit()
    }

    @After
    fun tearDown() {
        Storage.forceFiles = null
        Storage.forceUsage = null
        Storage.forceVolumes = null
        Storage.forceSpace = null
        t.close()
    }

    // ------------------------------------------------------------------ settings

    @Test
    fun theFirstVersionsThemeCarriesOver() {
        // It offered three: Kraft paper, Walnut, and like the phone.
        for ((old, now) in listOf(0 to Look.KRAFT, 1 to Look.WALNUT, 2 to Look.SYSTEM)) {
            saved.edit().clear().putInt("theme", old).commit()
            assertEquals(now, Prefs(ctx).look)
            assertEquals("the accent it had", Look.TEAL, Prefs(ctx).accent)
        }
        // A background picked since replaces it for good.
        Prefs(ctx).look = 17
        assertEquals(17, Prefs(ctx).look)
        assertFalse(saved.contains("theme"))
    }

    @Test
    fun nothingSavedGivesTheDefaults() {
        val p = Prefs(ctx)
        assertEquals(listOf(Look.KRAFT, Look.TEAL, 90, 7, 0), listOf(p.look, p.accent, p.oldDownloadDays, p.binDays, p.autoDays))
        assertFalse(p.riskyLeftovers)
        assertTrue(p.exclusions.isEmpty())
    }

    @Test
    fun numbersThisVersionDoesntKnowStopNoScreen() {
        saved.edit().putInt("look", 999).putInt("accent", -5).putInt("tab", 99).putInt("dupeMin", 99).putInt("appSort", 99)
            .putInt("binDays", 3).putInt("autoDays", 5).putInt("oldDownloadDays", 45).putStringSet("exclusions", setOf("/gone/folder")).commit()
        assertEquals(Look.KRAFT, Prefs(ctx).look)
        assertEquals(Look.TEAL, Prefs(ctx).accent)
        assertEquals(Prefs.DUPE_SIZES.size - 1, Prefs(ctx).dupeMin)
        for (screen in listOf(MainActivity::class.java, SettingsActivity::class.java, AppearanceActivity::class.java)) {
            val a: Activity = Robolectric.buildActivity(screen).setup().get()
            assertFalse(screen.simpleName, a.isFinishing)
        }
        assertEquals("a protected folder stays protected", setOf("/gone/folder"), Prefs(ctx).exclusions)
    }

    // ------------------------------------------------------------------ Photo Cleaner's fingerprints

    private fun row(key: String, grid: ByteArray?) = FeatureRow(
        key = key, size = 1234, modified = 5678, sha = "ab12", width = 4000, height = 3000, takenAt = 1.7e9 + 0.25, camera = "Make Model",
        features = ImageFeatures(
            phash = -11, variants = longArrayOf(21, 22, 23, 24), cropHash = 31, fine = longArrayOf(41, 42, 43, 44), cropFine = longArrayOf(51, 52, 53, 54),
            flat = true, cb = 1.5f, cr = 2.5f, saturation = 3.5f, mean = 4.5f, contrast = 5.5f, sharpness = Float.NaN, detail = 6.5f,
            median = 7.5f, black = 0.125f, white = 0.25f, grid = grid,
        ),
        error = null, original = false,
    )

    /** Saves a photo and a file only its content is known of, and reads both back, in [cache] and in one opened later. */
    private fun savesAndReads(cache: FeatureCache) {
        val grid = ByteArray(300) { it.toByte() }
        val bare = FeatureRow("external_primary/v/2", 9, 8, null, 0, 0, null, null, null, "Can't read: gone")
        assertTrue(cache.save(listOf(row("external_primary/i/1", grid), bare)))
        cache.close()
        val later = FeatureCache(ctx)
        val back = later.load()
        assertEquals(setOf("external_primary/i/1", "external_primary/v/2"), back.keys)
        val r = back.getValue("external_primary/i/1")
        assertEquals(listOf(1234L, 5678L, "ab12", 4000, 3000, 1.7e9 + 0.25, "Make Model", null, false),
            listOf(r.size, r.modified, r.sha, r.width, r.height, r.takenAt, r.camera, r.error, r.original))
        val f = r.features!!
        assertEquals(listOf(-11L, 31L), listOf(f.phash, f.cropHash))
        assertArrayEquals(longArrayOf(21, 22, 23, 24), f.variants)
        assertArrayEquals(longArrayOf(41, 42, 43, 44), f.fine)
        assertArrayEquals(longArrayOf(51, 52, 53, 54), f.cropFine)
        assertEquals(listOf(1.5f, 2.5f, 3.5f, 4.5f, 5.5f, 6.5f, 7.5f, 0.125f, 0.25f),
            listOf(f.cb, f.cr, f.saturation, f.mean, f.contrast, f.detail, f.median, f.black, f.white))
        assertTrue(f.flat)
        assertTrue("too small to measure", f.sharpness.isNaN())
        assertNull("read back only when needed", f.grid)
        assertArrayEquals(grid, later.grid("external_primary/i/1"))
        val b = back.getValue("external_primary/v/2")
        assertEquals(listOf(9L, 8L, null, null, null, null, "Can't read: gone", true),
            listOf(b.size, b.modified, b.sha, b.takenAt, b.camera, b.features, b.error, b.original))
        assertNull(later.grid("external_primary/v/2"))
        later.close()
    }

    @Test
    fun fingerprintsComeBackAsTheyWereSaved() = savesAndReads(FeatureCache(ctx))

    @Test
    fun anOlderVersionsFingerprintsAreMadeAgain() {
        // They can't be compared with this version's, and its table had other columns.
        fingerprints.parentFile!!.mkdirs()
        SQLiteDatabase.openOrCreateDatabase(fingerprints, null).use { db ->
            db.execSQL("CREATE TABLE features (key TEXT PRIMARY KEY, sha TEXT)")
            db.execSQL("INSERT INTO features VALUES ('external_primary/i/7', 'old')")
            db.version = FeatureCache.ALGO - 1
        }
        val cache = FeatureCache(ctx)
        assertTrue(cache.load().isEmpty())
        savesAndReads(cache)
    }

    @Test
    fun aDamagedFingerprintFileIsStartedAgain() {
        fingerprints.parentFile!!.mkdirs()
        fingerprints.writeBytes(ByteArray(8192) { (it * 31).toByte() })
        val cache = FeatureCache(ctx)
        assertTrue(cache.load().isEmpty())
        savesAndReads(cache)
    }
}
