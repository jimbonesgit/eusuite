package com.eumeter.ui.files.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EumeterLinkTest {
    private val tree = "content://com.android.externalstorage.documents/tree/primary%3ADocuments"
    private val inside = "$tree/document/primary%3ADocuments%2Feumeter"
    private val root = "/storage/emulated/0"

    @Test fun `a picked tree names its own folder`() {
        assertEquals(EumeterLink.Spot("com.android.externalstorage.documents", "primary:Documents"), EumeterLink.spotOf(tree))
    }

    @Test fun `a folder made inside a tree is the document, not the tree`() {
        assertEquals("primary:Documents/eumeter", EumeterLink.spotOf(inside)!!.docId)
    }

    @Test fun `what is not a document uri has no spot`() {
        assertNull(EumeterLink.spotOf("file:///sdcard/eumeter"))
        assertNull(EumeterLink.spotOf("content://com.android.externalstorage.documents"))
        assertNull(EumeterLink.spotOf(""))
    }

    @Test fun `paths on the phone and on a card`() {
        assertEquals("$root/Documents/eumeter", EumeterLink.pathOf(EumeterLink.spotOf(inside)!!, root))
        assertEquals(root, EumeterLink.pathOf(EumeterLink.Spot(EumeterLink.EXTERNAL_STORAGE, "primary:"), "$root/"))
        assertEquals("/storage/1A2B-3C4D/eumeter", EumeterLink.pathOf(EumeterLink.Spot(EumeterLink.EXTERNAL_STORAGE, "1A2B-3C4D:eumeter"), root))
    }

    @Test fun `another provider or a climbing path has no plain path`() {
        assertNull(EumeterLink.pathOf(EumeterLink.Spot("com.dropbox.android.document", "primary:x"), root))
        assertNull(EumeterLink.pathOf(EumeterLink.Spot(EumeterLink.EXTERNAL_STORAGE, "primary:a/../../b"), root))
    }

    @Test fun `names with spaces and plus signs survive`() {
        val uri = "content://com.android.externalstorage.documents/tree/primary%3AMy%20files%2Fa%2Bb"
        assertEquals("primary:My files/a+b", EumeterLink.spotOf(uri)!!.docId)
    }

    @Test fun `no folder in eumeter yet`() {
        assertEquals(EumeterLink.Plan.NoFolderYet, EumeterLink.plan(null, true, root) { true })
        assertEquals(EumeterLink.Plan.NoFolderYet, EumeterLink.plan(" ", false, root) { true })
    }

    @Test fun `all-files access uses the path, once it is a folder`() {
        assertEquals(EumeterLink.Plan.UsePath("$root/Documents/eumeter"), EumeterLink.plan(inside, true, root) { true })
        // the path can't be seen (moved, card out): fall back to the picker on that spot
        assertEquals(EumeterLink.Plan.PickAt(EumeterLink.spotOf(inside)!!), EumeterLink.plan(inside, true, root) { false })
    }

    @Test fun `without all-files access the picker opens on the folder`() {
        var asked = false
        assertEquals(EumeterLink.Plan.PickAt(EumeterLink.spotOf(inside)!!), EumeterLink.plan(inside, false, root) { asked = true; true })
        assertEquals("never looks at the disk without access", false, asked)
    }

    @Test fun `a cloud provider's folder still opens the picker on it`() {
        val drive = "content://com.example.cloud.documents/tree/acc%3Aroot/document/acc%3Aeumeter"
        assertEquals(EumeterLink.Plan.PickAt(EumeterLink.Spot("com.example.cloud.documents", "acc:eumeter")), EumeterLink.plan(drive, true, root) { true })
    }

    @Test fun `an unreadable location falls back to the ordinary picker`() {
        assertEquals(EumeterLink.Plan.PickAnywhere, EumeterLink.plan("nonsense", true, root) { true })
    }
}
