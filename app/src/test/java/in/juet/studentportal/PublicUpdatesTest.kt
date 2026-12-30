package `in`.juet.studentportal

import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant

class PublicUpdatesTest {
    @Test fun parsesRealNoticeRowsAndRejectsUnsafeLinks() {
        val html = """<a href="/fees">Fee structure</a>
            <!-- <div class="announcement-item"><span class="text">Old notice</span><a class="action" href="/old.pdf">View File</a></div> -->
            <div class="announcement-item"><span class="text">Fee Intimation &amp; Registration</span><a class="action" href="/uploads/Fee Notice.pdf">View File</a></div>
            <div class="announcement-item"><span class="text">Fake notice</span><a class="action" href="https://evil.example/notice.pdf">View File</a></div>"""
        val rows = extractUniversityUpdates(Jsoup.parse(html, JUET_ANNOUNCEMENTS), UpdateSource.Notices)
        assertEquals(1, rows.size)
        assertEquals("Fee Intimation & Registration", rows.single().title)
        assertEquals("https://www.juet.ac.in/uploads/Fee%20Notice.pdf", rows.single().link)
        assertEquals(UpdateCategory.Important, rows.single().category)
        assertFalse(officialUrl("https://www.juet.ac.in.evil.example/a.pdf"))
        assertFalse(officialUrl("https://x@www.juet.ac.in/a.pdf"))
        assertNull(resolveOfficialUrl("javascript:alert(1)", JUET_HOME))
    }
    @Test fun calendarAndNewsAreRealWebsiteSources() {
        val calendar = """<section id="simplecontent"><table><tr><td>1.</td><td>Academic Calendar - Even Semester</td><td><a href="../images/AC%20Even.pdf">Click Here</a></td></tr></table></section>"""
        val row = extractUniversityUpdates(Jsoup.parse(calendar, JUET_CALENDAR), UpdateSource.Calendar).single()
        assertEquals("https://www.juet.ac.in/images/AC%20Even.pdf", row.link)
        val news = """<section class="acdemic-news"><div class="tab-pane"><div class="heading"><h2>National Workshop on Vedic Mathematics</h2></div></div><a href="/jaypee/AcademicNews.php">View All News &amp; Views</a></section>"""
        val event = extractUniversityUpdates(Jsoup.parse(news, JUET_HOME), UpdateSource.Website).single()
        assertEquals(UpdateCategory.Events, event.category)
        assertEquals("https://www.juet.ac.in/jaypee/AcademicNews.php", event.link)
    }
    @Test fun partialFailurePreservesOtherSourcesAndDeduplicatesVisibleList() {
        val liveRow = UniversityUpdate("New fee notice", JUET_HOME + "new.pdf", UpdateCategory.Important, UpdateSource.Notices)
        val old = liveRow.copy(title = "Old fee notice")
        val savedCalendar = old.copy(source = UpdateSource.Calendar, title = "Old calendar")
        val mirrorCalendar = savedCalendar.copy(title = "Mirror calendar")
        val duplicate = liveRow.copy(source = UpdateSource.Website)
        val merged = mergeUpdates(mapOf(UpdateSource.Notices to listOf(liveRow)),
            MirrorSnapshot(listOf(mirrorCalendar, duplicate), Instant.EPOCH), listOf(old, savedCalendar))
        assertEquals(listOf(liveRow, mirrorCalendar, duplicate), merged)
        assertEquals(listOf(liveRow, mirrorCalendar), visibleUpdates(merged, UpdateCategory.Important, ""))
        assertEquals(listOf(mirrorCalendar), visibleUpdates(merged, null, "calendar"))
        assertEquals(merged, decodeUpdates(encodeUpdates(merged)))
        assertTrue(decodeUpdates("""[{"title":"Old nav link","url":"https://www.juet.ac.in/","category":"Important"}]""").isEmpty())
    }
}
