#!/usr/bin/env python3
"""Mirror real public JUET content, never navigation links or private records."""
from __future__ import annotations

import argparse
import json
import os
import re
import tempfile
from dataclasses import dataclass, field
from datetime import datetime, timezone
from html.parser import HTMLParser
from pathlib import Path
from urllib.parse import quote, urljoin, urlsplit, urlunsplit
from urllib.request import HTTPRedirectHandler, Request, build_opener

BASE = "https://www.juet.ac.in"
PAGES = {
    "announcements": BASE + "/jaypee/Announcement",
    "calendar": BASE + "/jaypee/Acalendar",
    "home": BASE + "/",
}
OUT = Path(__file__).resolve().parents[1] / "juet_public_info.json"
MAX_HTML = 4 * 1024 * 1024
HOSTS = {"www.juet.ac.in", "juet.ac.in"}
VOID = set("area base br col embed hr img input link meta param source track wbr".split())
IMPORTANT = re.compile(r"fee|registration|semester|exam|result|calendar|deadline|allotment|recruitment|placement", re.I)
EVENT = re.compile(r"workshop|training program|seminar|hackathon|conference|fest|event|competition|challenge|mission", re.I)


def official_url(value: str, page: str) -> str | None:
    if not value or value.startswith("#") or "\\" in value or any(ord(c) < 32 for c in value):
        return None
    try:
        parts = urlsplit(urljoin(page, value))
        if (parts.scheme != "https" or parts.hostname not in HOSTS or
                parts.username is not None or parts.password is not None or parts.port not in (None, 443)):
            return None
    except ValueError:
        return None
    # JUET sometimes publishes literal spaces in PDF names. Preserve existing % escapes.
    return urlunsplit(("https", parts.hostname, quote(parts.path, safe="/%:@!$&'()*+,;=-._~"),
                       quote(parts.query, safe="%=&?/:+,-._~"), ""))


@dataclass
class Node:
    tag: str
    attrs: dict[str, str] = field(default_factory=dict)
    children: list[Node | str] = field(default_factory=list)

    def has_class(self, cls: str) -> bool:
        return cls in self.attrs.get("class", "").split()

    def text(self) -> str:
        # Keep actual text boundaries, including text split by markup.
        return re.sub(r"\s+", " ", " ".join(c.text() if isinstance(c, Node) else c for c in self.children)).strip()

    def select(self, predicate):
        stack = list(reversed(self.children))
        while stack:
            child = stack.pop()
            if isinstance(child, Node):
                if predicate(child):
                    yield child
                stack.extend(reversed(child.children))


class PageParser(HTMLParser):
    def __init__(self):
        super().__init__(convert_charrefs=True)
        self.root = Node("document")
        self.stack = [self.root]

    def handle_starttag(self, tag, attrs):
        node = Node(tag, {key: val or "" for key, val in attrs})
        self.stack[-1].children.append(node)
        if tag not in VOID:
            self.stack.append(node)

    def handle_startendtag(self, tag, attrs):
        self.handle_starttag(tag, attrs)
        if tag not in VOID:
            self.handle_endtag(tag)

    def handle_endtag(self, tag):
        for index in range(len(self.stack) - 1, 0, -1):
            if self.stack[index].tag == tag:
                del self.stack[index:]
                break

    def handle_data(self, data):
        if self.stack[-1].tag not in {"script", "style"}:
            self.stack[-1].children.append(data)


def category(title: str) -> str:
    if IMPORTANT.search(title):
        return "Important"
    if EVENT.search(title):
        return "Events"
    return "Announcements"


def extract(section: str, page: str, content: str) -> list[dict[str, str]]:
    parser = PageParser()
    parser.feed(content)
    root = parser.root
    items = []

    def add(title: str, link: str, kind: str | None = None):
        title = re.sub(r"\s+", " ", title).strip()
        url = official_url(link, page)
        if url and 6 <= len(title) <= 350:
            items.append({"title": title, "url": url, "category": kind or category(title),
                          "section": section, "date": "Official JUET public website"})

    if section in {"announcements", "home"}:
        for row in root.select(lambda n: n.has_class("announcement-item")):
            title = next(row.select(lambda n: n.has_class("text")), None)
            anchor = next(row.select(lambda n: n.tag == "a" and n.has_class("action")), None)
            if title and anchor:
                add(title.text(), anchor.attrs.get("href", ""))

    if section == "calendar":
        for main in root.select(lambda n: n.attrs.get("id") == "simplecontent"):
            for row in main.select(lambda n: n.tag == "tr"):
                cells = [c for c in row.children if isinstance(c, Node) and c.tag == "td"]
                if len(cells) < 3 or "academic calendar" not in cells[1].text().lower():
                    continue
                anchor = next(cells[2].select(lambda n: n.tag == "a"), None)
                if anchor:
                    add(cells[1].text(), anchor.attrs.get("href", ""), "Important")

    if section == "home":
        for news in root.select(lambda n: n.has_class("acdemic-news")):
            index = next(news.select(lambda n: n.tag == "a" and "view all news" in n.text().lower()), None)
            for pane in news.select(lambda n: n.has_class("tab-pane")):
                for heading in pane.select(lambda n: n.tag == "h2"):
                    add(heading.text(), index.attrs.get("href", page) if index else page)
        for anchor in root.select(lambda n: n.tag == "a"):
            title = anchor.text()
            if re.search(r"\brecruitment\b", title, re.I) and "career.php" in anchor.attrs.get("href", "").lower():
                add(title, anchor.attrs.get("href", ""), "Important")

    return items


class OfficialRedirect(HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        safe = official_url(newurl, req.full_url)
        if safe is None:
            raise ValueError("Non-official JUET redirect")
        return super().redirect_request(req, fp, code, msg, headers, safe)


def fetch(url: str) -> tuple[str, str]:
    request = Request(url, headers={"User-Agent": "JUET-App-public-info-sync/2.0", "Accept": "text/html"})
    with build_opener(OfficialRedirect()).open(request, timeout=25) as response:
        if response.status != 200 or response.headers.get_content_type() != "text/html":
            raise ValueError("Expected a successful HTML page")
        page = official_url(response.url, url)
        data = response.read(MAX_HTML + 1)
        if not page or len(data) > MAX_HTML:
            raise ValueError("Invalid source page")
        return page, data.decode(response.headers.get_content_charset() or "utf-8", "replace")


def collect(loader=fetch) -> list[dict[str, str]]:
    rows = []
    for section, url in PAGES.items():
        page, content = loader(url)
        entries = extract(section, page, content)
        if not entries:
            # A layout change or partial failure must not silently replace a full feed.
            raise ValueError(f"No valid {section} entries; keeping previous snapshot")
        rows.extend(entries)
    # Preserve separate source entries for independently unavailable source pages.
    unique = { (item['section'], item['title'].casefold(), item['url']): item for item in rows }
    return list(unique.values())[:120]


def save_snapshot(entries: list[dict[str, str]], output: Path) -> bool:
    if not entries:
        raise ValueError("Refusing to save an empty feed")
    payload = {"schemaVersion": 2, "source": PAGES["announcements"], "announcements": entries}
    try:
        old = json.loads(output.read_text(encoding="utf-8"))
        if all(old.get(key) == value for key, value in payload.items()):
            return False
    except (OSError, ValueError, TypeError, AttributeError):
        pass
    payload["updatedAt"] = datetime.now(timezone.utc).isoformat(timespec="seconds").replace("+00:00", "Z")
    # Atomic replacement of the tracked feed after all sources succeed.
    fd, temp = tempfile.mkstemp(prefix=output.name, suffix=".tmp", dir=output.parent)
    try:
        with os.fdopen(fd, "w", encoding="utf-8") as handle:
            json.dump(payload, handle, indent=2, ensure_ascii=False)
            handle.write("\n")
        os.replace(temp, output)
    finally:
        if os.path.exists(temp):
            os.unlink(temp)
    return True


def main():
    cli = argparse.ArgumentParser()
    cli.add_argument("--output", type=Path, default=OUT)
    args = cli.parse_args()
    rows = collect()
    changed = save_snapshot(rows, args.output)
    print(f"Validated {len(rows)} official entries from all 3 sources; "
          + (f"published {args.output}" if changed else "unchanged; no commit needed"))


if __name__ == "__main__":
    main()
