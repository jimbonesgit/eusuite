package com.eumeter.ui.files.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogTest {
    private fun src(uid: String, dev: String, cloud: Boolean = false, at: Long = 1000L) =
        InvSource(uid, uid.replaceFirstChar { it.uppercase() }, dev, "$dev-name", if (cloud) "Dropbox" else "This device", cloud, indexedAt = at)
    private fun f(p: String, s: Long) = InvEntry(p, false, s, 5L)
    private fun d(p: String) = InvEntry(p, true)

    private val phoneCamera = Inventory(src("camera", "phone"), listOf(d("2026"), f("2026/a.jpg", 100), f("2026/b.jpg", 200), f("c.mp4", 5000)))
    private val phoneDropbox = Inventory(src("work", "phone", cloud = true), listOf(f("plan.pdf", 70)))
    private val laptopPics = Inventory(src("pics", "laptop"), listOf(f("old/a.jpg", 100), f("x.png", 1)))

    @Test fun codecRoundTripsAndIsDeterministic() {
        val text = InventoryCodec.encode(phoneCamera)
        val back = InventoryCodec.decode(text)!!
        assertEquals(phoneCamera.source, back.source)
        assertEquals(phoneCamera.entries, back.entries)
        // the same content in a different order encodes identically
        val shuffled = Inventory(phoneCamera.source, phoneCamera.entries.reversed())
        assertEquals(text, InventoryCodec.encode(shuffled))
        // the body ignores only the time it was taken
        val later = Inventory(phoneCamera.source.copy(indexedAt = 9999), phoneCamera.entries)
        assertEquals(InventoryCodec.body(phoneCamera), InventoryCodec.body(later))
        assertFalse(InventoryCodec.encode(phoneCamera) == InventoryCodec.encode(later))
    }

    @Test fun decodeRejectsForeignAndFutureFiles() {
        assertNull(InventoryCodec.decode(""))
        assertNull(InventoryCodec.decode("{\"hello\":1}"))
        assertNull(InventoryCodec.decode("{\"eufilesInventory\":99,\"uid\":\"u\",\"deviceId\":\"d\"}"))
        assertNull(InventoryCodec.decode("not json"))
    }

    @Test fun elsewhereFindsTheSameFileOnOtherDevices() {
        val cat = Catalog(listOf(phoneCamera, phoneDropbox, laptopPics))
        val a = phoneCamera.entries.first { it.path == "2026/a.jpg" }
        val places = cat.elsewhere(phoneCamera, a)
        assertEquals(listOf("old/a.jpg"), places.map { it.entry.path })
        assertTrue(cat.elsewhere(phoneCamera, phoneCamera.entries.first { it.path == "c.mp4" }).isEmpty())
    }

    @Test fun differingHashesAreNotTheSameFile() {
        val one = Inventory(src("a", "phone"), listOf(InvEntry("x.txt", false, 3, hash = "aaa")))
        val two = Inventory(src("b", "laptop"), listOf(InvEntry("x.txt", false, 3, hash = "bbb")))
        assertTrue(Catalog(listOf(one, two)).elsewhere(one, one.entries[0]).isEmpty())
    }

    @Test fun reportSortsFilesIntoCloudElsewhereAndOnlyHere() {
        val r = Catalog(listOf(phoneCamera, phoneDropbox, laptopPics)).report("phone")!!
        val cam = r.sources.first { it.inventory.source.uid == "camera" }
        assertEquals(1, cam.elsewhereFiles)                // a.jpg is on the laptop
        assertEquals(listOf("c.mp4", "2026/b.jpg"), cam.onlyHere.map { it.path })   // largest first
        val work = r.sources.first { it.inventory.source.uid == "work" }
        assertEquals(1, work.inCloudFiles)                 // Dropbox keeps it
        assertEquals(2, r.safeFiles)
        assertEquals(2, r.onlyHereFiles)
        assertEquals(5200L, r.onlyHereBytes)
        assertNull(Catalog(listOf(phoneCamera)).report("nobody"))
    }

    @Test fun aCopyInACloudFolderOnTheSameDeviceCountsAsSafe() {
        val cam = Inventory(src("camera", "phone"), listOf(f("p.jpg", 9)))
        val box = Inventory(src("box", "phone", cloud = true), listOf(f("backup/p.jpg", 9)))
        val r = Catalog(listOf(cam, box)).report("phone")!!
        assertEquals(0, r.onlyHereFiles)
    }

    @Test fun searchRanksExactThenPrefixThenContains() {
        val inv = Inventory(src("s", "phone"), listOf(f("my-plan.txt", 1), f("plan", 1), f("planning.md", 1), f("docs/plan/x.txt", 1), d("docs/plan")))
        val names = Catalog(listOf(inv)).search("plan").map { it.entry.path }
        assertEquals("plan", names[0])
        assertEquals("docs/plan", names[1])        // a folder named exactly that
        assertTrue(names.indexOf("planning.md") < names.indexOf("my-plan.txt"))
        assertTrue("docs/plan/x.txt" in names)      // path match
        assertTrue(Catalog(listOf(inv)).search("  ").isEmpty())
    }

    @Test fun treeListsDirectChildrenFoldersFirstWithTotals() {
        val kids = Tree.children(phoneCamera, "")
        assertEquals(listOf("2026", "c.mp4"), kids.map { it.entry.name })
        assertEquals(2, kids[0].fileCount); assertEquals(300L, kids[0].bytes)
        // a folder's row says what is straight in it; how much there is in all of it is another number
        val deep = Inventory(phoneCamera.source, listOf("A", "A/B", "A/B/C").map { InvEntry(it, true, 0, 0, null) } + listOf("A/1", "A/B/2", "A/B/C/3", "A/B/C/4").map { InvEntry(it, false, 1, 0, null) })
        Tree.children(deep, "").single().let { assertEquals(2, it.here); assertEquals(4, it.fileCount) }
        assertEquals(1, deep.hereCount)
        assertEquals(listOf("a.jpg", "b.jpg"), Tree.children(phoneCamera, "2026").map { it.entry.name })
        assertEquals(listOf("a" to "a", "b" to "a/b"), Tree.crumbs("a/b"))
    }

    @Test fun devicesGroupTheirSources() {
        val cat = Catalog(listOf(phoneCamera, laptopPics, phoneDropbox))
        assertEquals(listOf("laptop", "phone"), cat.devices.map { it.id })
        assertEquals(2, cat.devices.first { it.id == "phone" }.sources.size)
        assertNotNull(cat.devices.first().lastSeen)
    }

    @Test fun providersAreRecognised() {
        assertEquals(Providers.Guess("Dropbox", true), Providers.fromAuthority("com.dropbox.product.android.dbapp.document_provider.documents"))
        assertEquals(Providers.Guess("Google Drive", true), Providers.fromAuthority("com.google.android.apps.docs.storage"))
        assertEquals(Providers.Guess("This device", false), Providers.fromAuthority("com.android.externalstorage.documents"))
        assertTrue(Providers.fromPath("/home/me/Dropbox/Work").cloud)
        assertFalse(Providers.fromPath("/home/me/Pictures").cloud)
    }

    @Test fun clutterIsIgnored() {
        assertTrue(IgnoredNames.ignored(".git")); assertTrue(IgnoredNames.ignored(".DS_Store"))
        assertTrue(IgnoredNames.ignored(".trashed-1700000-x.jpg")); assertTrue(IgnoredNames.ignored("~\$report.docx"))
        assertFalse(IgnoredNames.ignored("report.docx")); assertFalse(IgnoredNames.ignored(".bashrc"))
    }
}

class BackupAndLocationsTest {
    private fun src(uid: String, dev: String, cloud: Boolean = false, backup: Boolean = false, backedUpAt: Long = 0L) =
        InvSource(uid, uid, dev, dev, if (cloud) "Dropbox" else "This device", cloud, backup = backup, backedUpAt = backedUpAt)

    @Test fun backedUpFilesCountAsSafeUnlessChangedSince() {
        val cam = Inventory(src("cam", "phone", backup = true, backedUpAt = 100), listOf(
            InvEntry("old.jpg", false, 10, modified = 50), InvEntry("new.jpg", false, 20, modified = 150)))
        val r = Catalog(listOf(cam)).report("phone")!!
        assertEquals(1, r.sources[0].inBackupFiles)
        assertEquals(listOf("new.jpg"), r.sources[0].onlyHere.map { it.path })
        // backup on but never finished: nothing counts yet
        val none = Inventory(src("cam", "phone", backup = true), cam.entries)
        assertEquals(2, Catalog(listOf(none)).report("phone")!!.onlyHereFiles)
    }

    @Test fun locationsListEveryPlaceAFileIsKept() {
        val a = InvEntry("p.jpg", false, 9, modified = 1)
        val phone = Inventory(src("cam", "phone", backup = true, backedUpAt = 10), listOf(a))
        val box = Inventory(src("box", "laptop", cloud = true), listOf(InvEntry("x/p.jpg", false, 9)))
        val locs = Catalog(listOf(phone, box)).locations(phone, a)
        assertTrue(locs.contains(Catalog.Location.Backup(10)))
        assertTrue(locs.contains(Catalog.Location.Cloud("Dropbox")))
        assertTrue(locs.contains(Catalog.Location.Device("laptop")))
        val lonely = Inventory(src("solo", "phone"), listOf(InvEntry("z.txt", false, 3)))
        assertTrue(Catalog(listOf(lonely)).locations(lonely, lonely.entries[0]).isEmpty())
    }

    @Test fun backupFlagsSurviveTheFileFormat() {
        val inv = Inventory(src("cam", "phone", backup = true, backedUpAt = 77), listOf(InvEntry("a", false, 1)))
        val back = InventoryCodec.decode(InventoryCodec.encode(inv))!!
        assertTrue(back.source.backup); assertEquals(77L, back.source.backedUpAt)
    }

    @Test fun hiddenTechnicalNamesAreRecognised() {
        assertTrue(IgnoredNames.hidden(".thumbnails", atTop = false))
        assertTrue(IgnoredNames.hidden("Android", atTop = true))
        assertFalse(IgnoredNames.hidden("Android", atTop = false))
        assertFalse(IgnoredNames.hidden("DCIM", atTop = true))
    }
}
