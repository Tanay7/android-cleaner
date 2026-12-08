package io.github.tanay7.cleaner.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ScannerTest {
    private fun scan(t: TestTree, installed: Set<String> = setOf("com.installed.app"), exclusions: List<String> = emptyList(),
                     apk: (String) -> ApkInfo? = { null }, clutter: Clutter? = null): Snapshot =
        Scanner(listOf(t.volume()), Guard(listOf(t.root), exclusions), clutter, null, installed, apk,
            Scanner.Options(largeMin = 1000, now = t.now)).run()

    private fun Snapshot.paths(cat: Cat) = of(cat)?.items?.map { it.path }?.toSet().orEmpty()

    @Test
    fun findsEachKind() = TestTree().use { t ->
        t.file("DCIM/.thumbnails/1.jpg", 500)
        t.file("Download/old.pdf", 100, daysAgo = 200)
        t.file("Download/new.pdf", 100, daysAgo = 2)
        t.file("Something/partial.tmp", 30, daysAgo = 3)
        t.file("Something/fresh.tmp", 30, daysAgo = 0)
        t.file("Something/debug.log", 40)
        t.file("Documents/mine.log", 40)
        t.file(".DS_Store", 6)
        t.file("Music/__MACOSX/x", 6)
        t.file("LOST.DIR/1234", 70)
        t.file("Pictures/.trashed-4102444800-pic.jpg", 80)
        t.file("Notes/empty.txt", 0, daysAgo = 5)
        t.file("Big/movie.mkv", 5000)
        t.folder("EmptyA/EmptyB/EmptyC")
        t.folder("Movies")
        val s = scan(t)

        assertEquals(setOf(t.path("DCIM/.thumbnails/1.jpg")), s.paths(Cat.THUMBS))
        assertEquals(setOf(t.path("Download/old.pdf")), s.paths(Cat.OLD_DOWNLOADS))
        assertEquals(setOf(t.path("Something/partial.tmp")), s.paths(Cat.TEMP))
        assertEquals("logs in your own folders stay", setOf(t.path("Something/debug.log")), s.paths(Cat.LOGS))
        assertEquals(setOf(t.path(".DS_Store"), t.path("Music/__MACOSX/x")), s.paths(Cat.COMPUTER))
        assertEquals(setOf(t.path("LOST.DIR/1234")), s.paths(Cat.LOST))
        assertEquals(setOf(t.path("Pictures/.trashed-4102444800-pic.jpg")), s.paths(Cat.TRASH))
        assertEquals(setOf(t.path("Notes/empty.txt")), s.paths(Cat.EMPTY_FILES))
        assertEquals("outermost empty folder; standard folders stay", setOf(t.path("EmptyA")), s.paths(Cat.EMPTY))
        assertEquals(t.path("Big/movie.mkv"), s.large.first().path)
        // Sizes add up folder by folder.
        val total = 500 + 100 + 100 + 30 + 30 + 40 + 40 + 6 + 6 + 70 + 80 + 0 + 5000L
        assertEquals(total, s.dirs[t.root]!!.total)
        assertEquals(5000L, s.dirs[t.path("Big")]!!.total)
        assertEquals(total, s.bytes)
    }

    @Test
    fun downloadsInProgressStay() = TestTree().use { t ->
        // SD Maid SE's app junk database lists every Download/*.crdownload: one changed today may still be downloading.
        t.file("Download/old.zip.crdownload", 50, daysAgo = 3)
        t.file("Download/now.zip.crdownload", 50)
        val junk = File("src/main/assets/appjunk.tsv").bufferedReader().useLines { AppJunk.parse(it) }
        val s = Scanner(listOf(t.volume()), Guard(listOf(t.root)), null, junk, emptySet(), { null }, Scanner.Options(now = t.now)).run()
        assertEquals(setOf(t.path("Download/old.zip.crdownload")), s.paths(Cat.TEMP))
        assertTrue(s.found.none { f -> f.items.any { it.path == t.path("Download/now.zip.crdownload") } })
    }

    @Test
    fun chatMediaSaysWhoseAndWhat() = TestTree().use { t ->
        t.file("Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Video/VID-1.mp4", 900)
        t.file("Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images/Sent/IMG-1.jpg", 80)
        t.file("Android/media/com.whatsapp/WhatsApp/Media/.Statuses/s.jpg", 80)
        t.file("Android/media/com.whatsapp/WhatsApp/Media/.nomedia", 0)
        t.file("Android/media/com.whatsapp/WhatsApp/Databases/msgstore.db.crypt14", 500)
        t.file("WhatsApp Business/Media/WhatsApp Business Voice Notes/PTT-1.opus", 50)
        t.file("Android/media/org.telegram.messenger/Telegram/Telegram Documents/Report.pdf", 70)
        val s = scan(t, installed = setOf("com.whatsapp", "org.telegram.messenger"))
        val notes = s.of(Cat.CHAT_MEDIA)!!.items.associate { it.name to it.note }
        assertEquals(mapOf(
            "VID-1.mp4" to "WhatsApp · Videos", "IMG-1.jpg" to "WhatsApp · Images", "s.jpg" to "WhatsApp · Statuses",
            "PTT-1.opus" to "WhatsApp Business · Voice notes", "Report.pdf" to "Telegram · Documents",
        ), notes)
        // Chat backups are never offered.
        assertTrue(s.found.none { f -> f.items.any { it.name.startsWith("msgstore") } })
    }

    @Test
    fun leftoversOfRemovedAppsOnly() = TestTree().use { t ->
        t.file("com.removed.app/data.bin", 300)
        t.file("com.installed.app/data.bin", 300)
        t.file("Android/media/com.gone.app/a.jpg", 200)
        t.file("Android/media/com.installed.app/a.jpg", 200)
        t.file("Holiday.2024/photo.jpg", 100)
        val s = scan(t)
        assertEquals(setOf(t.path("com.removed.app"), t.path("Android/media/com.gone.app")), s.paths(Cat.LEFTOVERS))
        assertEquals(300L, s.of(Cat.LEFTOVERS)!!.items.first { it.path.endsWith("com.removed.app") }.size)
        assertTrue(s.of(Cat.LEFTOVERS)!!.items.all { it.kind == Item.TREE })
    }

    @Test
    fun anInstalledAppsFolderIsNeverALeftoverWhateverAMarkerSays() = TestTree().use { t ->
        // The database names an old owner for the folder of an installed app, and an installed owner for the folder
        // of a removed one: either way, a folder an installed app has stays.
        val clutter = Clutter.parse(sequenceOf("Android/media/com.installed.app\t\tcom.installed.app.old", "Android/media/com.gone.app\t\tcom.installed.app"))
        t.file("Android/media/com.installed.app/a.jpg", 200)
        t.file("Android/media/com.gone.app/a.jpg", 200)
        assertNull(scan(t, clutter = clutter).of(Cat.LEFTOVERS))
    }

    @Test
    fun onlyTheOutermostLeftoverAndNeverOneHoldingAnInstalledAppsFolder() = TestTree().use { t ->
        val clutter = Clutter.parse(sequenceOf(
            "OldApp\t\tcom.gone.one", "OldApp/Sub\t\tcom.gone.two",
            "Mixed\t\tcom.gone.three", "Mixed/Keep\t\tcom.installed.app", "Mixed/Other\t\tcom.gone.four",
        ))
        t.file("OldApp/Sub/a.bin", 10)
        t.file("OldApp/b.bin", 10)
        t.file("Mixed/Keep/c.bin", 10)
        t.file("Mixed/Other/d.bin", 10)
        // OldApp/Sub goes with OldApp; Mixed holds an installed app's folder, so only its other removed app's goes.
        assertEquals(setOf(t.path("OldApp"), t.path("Mixed/Other")), scan(t, clutter = clutter).paths(Cat.LEFTOVERS))
    }

    @Test
    fun noLeftoversWhenAppsCantBeRead() = TestTree().use { t ->
        t.file("com.removed.app/data.bin", 300)
        assertNull(scan(t, installed = emptySet()).of(Cat.LEFTOVERS))
    }

    @Test
    fun clutterMarkersAndKeepers() = TestTree().use { t ->
        val clutter = Clutter.parse(sequenceOf("Tachiyomi\t\teu.kanade.tachiyomi", "WhatsApp\tk\tcom.whatsapp", "Telegram\t\torg.telegram.messenger"))
        t.file("Tachiyomi/x.cbz", 100)
        t.file("WhatsApp/Media/x.jpg", 100)
        t.file("Telegram/x.mp4", 100)
        val s = scan(t, installed = setOf("org.telegram.messenger"), clutter = clutter)
        // WhatsApp's folder may hold your files: only offered when you ask for it.
        assertEquals(setOf(t.path("Tachiyomi")), s.paths(Cat.LEFTOVERS))
    }

    @Test
    fun installersJudgedByWhatsInstalled() = TestTree().use { t ->
        t.file("Download/same.apk", 100)
        t.file("Download/other.apk", 100)
        t.file("Download/bundle.xapk", 100)
        val s = scan(t, apk = { p -> if (p.endsWith("same.apk")) ApkInfo("a.b", "A", true, true) else ApkInfo("c.d", null, false, false) })
        assertEquals(setOf(t.path("Download/same.apk")), s.paths(Cat.APKS))
        assertEquals(setOf(t.path("Download/other.apk"), t.path("Download/bundle.xapk")), s.paths(Cat.OTHER_APKS))
    }

    @Test
    fun asSdMaidSeLeavesThem() = TestTree().use { t ->
        // Syncthing's marker keeps a synced folder syncing; Camera, Photos and Video are standard folders.
        t.folder("Sync/Phone/.stfolder")
        t.folder("Camera")
        t.folder("Photos")
        t.folder("Video")
        t.folder("Other/Empty")
        // Installers in backup and recovery folders were put there on purpose.
        t.file("Backups/apps/bank.apk", 100)
        t.file("TWRP/tool.apk", 100)
        t.file("Download/same.apk", 100)
        val s = scan(t, apk = { ApkInfo("a.b", "A", true, true) })
        assertEquals(setOf(t.path("Other")), s.paths(Cat.EMPTY))
        assertEquals(setOf(t.path("Download/same.apk")), s.paths(Cat.APKS))
        assertTrue(s.paths(Cat.OTHER_APKS).isEmpty())
    }

    @Test
    fun protectedFoldersAreLeftOut() = TestTree().use { t ->
        t.file("Keep/debug.log", 40)
        t.file("Keep/Empty/.nomedia", 0)
        t.folder("Keep/Nothing")
        t.file("com.removed.app/x", 10)
        val s = scan(t, exclusions = listOf(t.path("Keep"), t.path("com.removed.app")))
        assertTrue(s.paths(Cat.LOGS).isEmpty())
        assertTrue(s.paths(Cat.EMPTY).isEmpty())
        assertTrue(s.paths(Cat.LEFTOVERS).isEmpty())
    }

    @Test
    fun whatsInALeftoverIsListedOnce() = TestTree().use { t ->
        t.file("com.removed.app/logs/a.log", 40)
        t.folder("com.removed.app/empty")
        val s = scan(t)
        assertEquals(setOf(t.path("com.removed.app")), s.paths(Cat.LEFTOVERS))
        assertTrue(s.paths(Cat.LOGS).isEmpty())
        assertFalse(s.paths(Cat.EMPTY).any { it.startsWith(t.path("com.removed.app")) })
    }
}
