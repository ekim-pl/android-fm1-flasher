#!/usr/bin/env python3
"""Check generated HTML links, assets and fragment identifiers, without a server."""

from html.parser import HTMLParser
from pathlib import Path
import re
from urllib.parse import unquote, urlsplit

from build_site import ALIASES, FDROID_PAGES, PAGES
from site_sections import historical_sections

ROOT = Path(__file__).resolve().parent.parent / 'build/site'


class Document(HTMLParser):
    def __init__(self, path):
        super().__init__()
        self.ids = set()
        self.duplicate_ids = set()
        self.links = []
        self.html_language = None
        self.language = None
        self.page = None
        self.language_links = []
        self.widgets = []
        self.styles = []
        self.headings = 0
        self.scripts = []
        self.canonical = []
        self.alternates = []
        self.unprotected_code = False
        self.in_main = False
        self.main_text = []
        self.feed(path.read_text(encoding='utf-8'))

    def handle_starttag(self, tag, attrs):
        attrs = dict(attrs)
        if 'id' in attrs:
            if attrs['id'] in self.ids:
                self.duplicate_ids.add(attrs['id'])
            self.ids.add(attrs['id'])
        if tag == 'html':
            self.html_language = attrs.get('lang')
        elif tag == 'body':
            self.language, self.page = attrs.get('data-language'), attrs.get('data-page')
        elif tag == 'h1':
            self.headings += 1
        elif tag == 'link' and attrs.get('rel') == 'stylesheet':
            self.styles.append(attrs['href'])
        elif tag == 'main':
            self.in_main = True
        elif tag == 'a' and ('data-language' in attrs or 'hreflang' in attrs):
            self.language_links.append(attrs)
        elif tag == 'script' and 'src' in attrs:
            self.scripts.append(attrs)
        elif tag == 'link' and attrs.get('rel') == 'canonical':
            self.canonical.append(attrs['href'])
        elif tag == 'link' and attrs.get('rel') == 'alternate':
            self.alternates.append(attrs.get('hreflang'))
        elif 'gtranslate_wrapper' in attrs.get('class', '').split():
            self.widgets.append(attrs.get('data-preferred'))
        elif tag == 'code' and attrs.get('translate') != 'no':
            self.unprotected_code = True
        for attribute in ('href', 'src'):
            if attribute in attrs:
                self.links.append(attrs[attribute])

    def handle_data(self, data):
        if self.in_main:
            self.main_text.append(data)

    def handle_endtag(self, tag):
        if tag == 'main':
            self.in_main = False


def check():
    documents = {path: Document(path) for path in ROOT.rglob('*.html')}
    expected = {ROOT / page: ('en', page) for page in PAGES}
    expected.update({ROOT / page: ('en', page) for page in FDROID_PAGES if (ROOT / page).parent.exists()})
    expected.update({ROOT / path: value for path, value in ALIASES.items()})
    assert documents.keys() == expected.keys(), 'Missing or unexpected generated pages'
    errors = []
    for path, document in documents.items():
        requested, page = expected[path]
        prefix = str(path.relative_to(ROOT))
        if re.search(r'pl\.ekim\.[a-z0-9.-]*multiplatform', path.read_text(encoding='utf-8'), re.IGNORECASE):
            errors.append(f'{prefix}: outdated application identifier')
        if (document.html_language, document.language, document.page) != ('en', 'en', page):
            errors.append(f'{prefix}: wrong page language or identity')
        if document.duplicate_ids:
            errors.append(f'{prefix}: duplicate anchors: {document.duplicate_ids}')
        content = ''.join(document.main_text).strip()
        if not content or document.headings != 1 or re.search(r'[ぁ-ヿ一-鿿]', content):
            errors.append(f'{prefix}: expected English content and one main heading')
        if content != ''.join(documents[ROOT / page].main_text).strip():
            errors.append(f'{prefix}: content differs from English original')
        if len(document.canonical) != 1 or (path.parent / document.canonical[0]).resolve() != ROOT / page:
            errors.append(f'{prefix}: wrong canonical page')
        scripts = [script for script in document.scripts if 'gtranslate' in script['src']
                   or script['src'].endswith('/translate.js')]
        if document.unprotected_code:
            errors.append(f'{prefix}: code exposed to translation')
        if document.language_links or document.alternates or document.widgets != ['']:
            errors.append(f'{prefix}: expected one translation widget without a forced language')
        styles = [(path.parent / style).resolve() for style in document.styles]
        if styles.count(ROOT / 'assets/translate.css') != 1:
            errors.append(f'{prefix}: missing shared widget styles')
        if (len(scripts) != 2 or any('defer' not in script for script in scripts)
                or (path.parent / scripts[0]['src']).resolve() != ROOT / 'assets/translate.js'
                or scripts[1]['src'] != 'https://cdn.gtranslate.net/widgets/latest/globe.js'):
            errors.append(f'{prefix}: incorrect translation scripts or order')
        for _, fragment in historical_sections(page, requested):
            if fragment not in document.ids:
                errors.append(f'{prefix}: missing historical section {fragment}')
        for link in document.links:
            url = urlsplit(link)
            if url.hostname == 'ekim-pl.github.io' and re.search(r'/android-fm1-flasher/(?:privacy/)?(?:en|pl|zh-CN|ja)(?:/|$)', url.path):
                errors.append(f'{prefix}: legacy language URL {link}')
            if url.scheme or url.netloc:
                continue
            target = (path.parent / unquote(url.path)).resolve() if url.path else path
            if not target.is_relative_to(ROOT.resolve()):
                errors.append(f'{path.relative_to(ROOT)}: link escapes site: {link}')
                continue
            if target.is_dir():
                target /= 'index.html'
            if url.path and target in documents and target.relative_to(ROOT).as_posix() in ALIASES:
                errors.append(f'{prefix}: link to legacy language directory: {link}')
            if not target.is_file():
                errors.append(f'{path.relative_to(ROOT)}: missing {link}')
            elif url.fragment and target in documents and unquote(url.fragment) not in documents[target].ids:
                errors.append(f'{path.relative_to(ROOT)}: missing anchor {link}')
    assert not errors, '\n'.join(errors)
    print(f'Checked {len(documents)} HTML pages: links, anchors, translations and language switching')


if __name__ == '__main__':
    check()
