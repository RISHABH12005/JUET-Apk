import json
import tempfile
import unittest
from pathlib import Path
from scripts.sync_juet_public_info import PAGES, collect, extract, official_url, save_snapshot

ANNOUNCEMENTS = '''<nav><a href="/faculty/finance">Fee Structure</a></nav>
<!-- <div class="announcement-item"><span class="text">Retired notice</span><a class="action" href="/old.pdf">View File</a></div> -->
<div class="announcement-item"><span class="arrow">›</span><span class="text">Fee Intimation &amp; Registration</span><a class="action" href="/uploads/Fee Notice.pdf">View File</a></div>
<div class="announcement-item"><span class="text">Hostile fake link</span><a class="action" href="https://evil.example/file.pdf">View File</a></div>
<div class="announcement-item"><span class="text">Fake script link</span><a class="action" href="javascript:alert(1)">View File</a></div>'''
CALENDAR = '''<section id="simplecontent"><table><tbody><tr><td>1.</td><td>Academic Calendar - Even Semester 2027</td><td><a href="../images/AC%20Even.pdf">Click Here</a></td></tr></tbody></table></section>'''
HOME = '''<section class="acdemic-news"><div class="tab-pane fade show"><div class="heading"><h3>News</h3><h2>National Workshop on Vedic Mathematics</h2></div></div><a href="/jaypee/AcademicNews.php">View All News &amp; Views</a></section><a href="/jaypee/Career.php">Faculty Recruitment Rolling Advertisement 2026</a>'''


class FeedTests(unittest.TestCase):
    def test_only_content_rows_with_real_titles(self):
        rows = extract('announcements', PAGES['announcements'], ANNOUNCEMENTS)
        self.assertEqual(len(rows), 1)
        self.assertEqual(rows[0]['title'], 'Fee Intimation & Registration')
        self.assertEqual(rows[0]['url'], 'https://www.juet.ac.in/uploads/Fee%20Notice.pdf')
        self.assertEqual(rows[0]['category'], 'Important')

    def test_calendar_resolves_relative_path_and_title(self):
        rows = extract('calendar', PAGES['calendar'], CALENDAR)
        self.assertEqual(len(rows), 1)
        self.assertEqual(rows[0]['url'], 'https://www.juet.ac.in/images/AC%20Even.pdf')
        self.assertEqual(rows[0]['section'], 'calendar')

    def test_news_and_recruitment_links(self):
        rows = extract('home', PAGES['home'], HOME)
        self.assertEqual([r['category'] for r in rows], ['Events', 'Important'])
        self.assertTrue(rows[0]['url'].endswith('/jaypee/AcademicNews.php'))

    def test_strict_official_link_boundary(self):
        for value in ('javascript:void(0)', 'http://www.juet.ac.in/', 'https://www.juet.ac.in.evil.test/',
                      'https://www.juet.ac.in@evil.test/', 'https://x@www.juet.ac.in/',
                      'https://www.juet.ac.in:1234/', '//evil.test/', '#anchor', 'https://www.juet.ac.in\\@evil.test'):
            self.assertIsNone(official_url(value, PAGES['announcements']), value)
        self.assertEqual(official_url('/uploads/A%20B.pdf', PAGES['announcements']), 'https://www.juet.ac.in/uploads/A%20B.pdf')

    def test_full_source_failure_is_not_partial_publish(self):
        def loader(url):
            return url, {PAGES['announcements']: ANNOUNCEMENTS, PAGES['calendar']: '', PAGES['home']: HOME}[url]
        with self.assertRaisesRegex(ValueError, 'calendar'):
            collect(loader)

    def test_no_churn_for_unchanged_snapshot(self):
        def loader(url):
            return url, {PAGES['announcements']: ANNOUNCEMENTS, PAGES['calendar']: CALENDAR, PAGES['home']: HOME}[url]
        rows = collect(loader)
        self.assertEqual(len(rows), 4)
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory, 'feed.json')
            self.assertTrue(save_snapshot(rows, path))
            before = path.read_bytes()
            self.assertFalse(save_snapshot(rows, path))
            self.assertEqual(path.read_bytes(), before)
            self.assertEqual(json.loads(before)['schemaVersion'], 2)
            with self.assertRaises(ValueError):
                save_snapshot([], path)
            self.assertEqual(path.read_bytes(), before)
