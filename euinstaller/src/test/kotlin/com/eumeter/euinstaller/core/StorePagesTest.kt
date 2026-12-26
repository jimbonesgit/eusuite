package com.eumeter.euinstaller.core

import com.eumeter.euinstaller.shared.pageAsked
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StorePagesTest {
    private val pic = "picture".toByteArray()
    private fun book(sum: String = Family.sha256(pic), file: String = "eumusic-home.webp") = """{"format":1,
        "sections":[{"title":"Music","apps":["eumusic","eunothere"]}],
        "apps":[{"app":"eumusic","line":"A line","about":["One"],"platforms":["phone"],
          "groups":[{"title":"G","items":[{"title":"T","text":"X"}]}],"custom":[{"title":"C","text":"D"}],"together":[{"app":"eumeter","text":"E"}],
          "needs":{"internet":"None","account":"None","system":"Android 8","permissions":[{"name":"P","why":"W"}]},
          "notyet":["N"],"source":"eumusic","builton":"",
          "shots":[{"file":"$file","where":"phone","caption":"Cap","width":10,"height":20,"size":${pic.size},"sha256":"$sum"}],
          "new":[{"date":"2026-12-20","items":["I"]}]},
          {"app":"broken"}]}""".toByteArray()
    private fun named(b: ByteArray) = ListedFile("eu-store.json", b.size.toLong(), Family.sha256(b))
    private fun index(b: ByteArray) = FamilyIndex("2026-12-20T00:00:00Z", "r", "https://example.invalid/r/", "", emptyList(), store = named(b))

    /** eumeter's tile of an app that is not here asks for its page by a family link; nothing else opens one. */
    @Test fun aLinkAsksForAnAppsPage() {
        val asked = ::pageAsked
        for (app in com.eumeter.common.EuApps.ALL) assertEquals(app.name, asked("eu://euinstaller/app/${app.name}"))
        assertEquals("eusafe", asked("eu://euinstaller/app/eulock"))
        for (o in listOf(null, "", "eu://euinstaller/app/", "eu://euinstaller/app/thing", "eu://euinstaller/get/eubooks", "eu://eumeter/app/eubooks", "https://example.com/app/eubooks")) assertNull(o, asked(o))
    }

    @Test fun aPageIsReadWhole() {
        val b = book(); val k = StoreReader.read(b, named(b))!!
        assertEquals(listOf("Music" to listOf("eumusic")), k.sections)
        val p = k.pages.getValue("eumusic")
        assertEquals("T", p.groups[0].second[0].title); assertEquals("P", p.permissions[0].title); assertEquals("eumeter", p.together[0].title)
        assertEquals(1, p.shots.size); assertEquals("2026-12-20", p.news[0].date); assertNull(p.icon)
        assertNull("a page that is not whole is left out", k.pages["broken"])
    }

    @Test fun anotherFileThanTheListNamesIsNotRead() { val b = book(); assertNull(StoreReader.read(b + 32, named(b))) }

    @Test fun aPictureWithAPathForANameIsLeftOut() = assertEquals(0, StoreReader.parse(book(file = "../eumusic-home.webp"))!!.pages.getValue("eumusic").shots.size)

    @Test fun picturesAreCheckedAndKept() {
        val dir = Files.createTempDirectory("shelf").toFile()
        try {
            val b = book(); var asked = 0; var serve = pic
            val shelf = StoreShelf(File(dir, "s")) { url, _ -> asked++; if (url.endsWith("eu-store.json")) b else serve }
            File(dir, "s").mkdirs(); File(dir, "s/old").writeText("a picture no page names")
            val k = shelf.book(index(b))!!; assertEquals(1, asked)
            assertTrue(!File(dir, "s/old").exists())
            val p = k.pages.getValue("eumusic").shots[0]
            serve = "pictur3".toByteArray(); assertNull("another picture than the page names", shelf.picture("https://x/", p))
            serve = pic; assertArrayEquals(pic, shelf.picture("https://x/", p)); val before = asked
            assertArrayEquals(pic, shelf.picture("https://x/", p)); assertEquals("kept: not asked for again", before, asked)
            assertNotNull(shelf.book(index(b))); assertEquals(before, asked)
        } finally { dir.deleteRecursively() }
    }
}
