#!/usr/bin/env python3
"""Check generated HTML links, assets and fragment identifiers, without a server."""

from html.parser import HTMLParser
from pathlib import Path
import re
from urllib.parse import unquote, urlsplit

from build_site import ALIASES, LANGUAGES, PAGES, POLICY_PATHS, public_path
from site_sections import SECTIONS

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
        elif tag == 'main':
            self.in_main = True
        elif tag == 'a' and 'data-language' in attrs:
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
    expected = {ROOT / language / page: (language, page)
                for language in LANGUAGES for page in PAGES}
    expected.update({ROOT / path: value for path, value in ALIASES.items()})
    assert documents.keys() == expected.keys(), 'Missing or unexpected generated pages'
    errors = []
    if (documents[ROOT / 'index.html'].html_language, documents[ROOT / 'index.html'].language) != ('en', 'en'):
        errors.append('index.html: default language must be English')
    for path, document in documents.items():
        requested, page = expected[path]
        policy = page == 'privacy.html'
        language = requested if requested in PAGES[page] else 'en'
        prefix = str(path.relative_to(ROOT))
        if re.search(r'pl\.ekim\.[a-z0-9.-]*multiplatform', path.read_text(encoding='utf-8'), re.IGNORECASE):
            errors.append(f'{prefix}: outdated application identifier')
        if (document.html_language != LANGUAGES[language]['html']
                or document.language != language or document.page != page):
            errors.append(f'{prefix}: wrong page language or identity')
        if document.duplicate_ids:
            errors.append(f'{prefix}: duplicate anchors: {document.duplicate_ids}')
        if not ''.join(document.main_text).strip():
            errors.append(f'{prefix}: empty translated content')
        if len(document.canonical) != 1 or (path.parent / document.canonical[0]).resolve() != ROOT / public_path(page, language):
            errors.append(f'{prefix}: wrong canonical page')
        scripts = [script for script in document.scripts if 'gtranslate' in script['src']
                   or script['src'].endswith('/translate.js')]
        if document.unprotected_code:
            errors.append(f'{prefix}: code exposed to translation')
        if policy:
            if scripts or document.widgets or document.alternates != [ui['html'] for ui in LANGUAGES.values()]:
                errors.append(f'{prefix}: privacy pages require static translations only')
            if [link.get('aria-label') for link in document.language_links] != [LANGUAGES[code]['name'] for code in LANGUAGES]:
                errors.append(f'{prefix}: incorrect language menu labels')
            selected = [link['data-language'] for link in document.language_links
                        if link.get('aria-current') == 'true']
            if selected != [language]:
                errors.append(f'{prefix}: wrong selected language')
            if len(document.language_links) != len(LANGUAGES):
                errors.append(f'{prefix}: missing language links')
            for link in document.language_links:
                code = link['data-language']
                target = (path.parent / unquote(urlsplit(link['href']).path)).resolve()
                if code not in LANGUAGES or target != ROOT / POLICY_PATHS[code]:
                    errors.append(f'{prefix}: language switch does not preserve page: {link["href"]}')
                elif link.get('hreflang') != LANGUAGES[code]['html']:
                    errors.append(f'{prefix}: wrong language hint')
        else:
            if document.language_links or document.alternates or document.widgets != [requested if requested != 'en' and language == 'en' else '']:
                errors.append(f'{prefix}: incorrect globe or language hints')
            if (len(scripts) != 2 or any('defer' not in script for script in scripts)
                    or (path.parent / scripts[0]['src']).resolve() != ROOT / 'assets/translate.js'
                    or scripts[1]['src'] != 'https://cdn.gtranslate.net/widgets/latest/globe.js'):
                errors.append(f'{prefix}: incorrect translation scripts or order')
            for target, pl, zh in SECTIONS.get(page, []):
                fragment = {'en': target, 'pl': pl, 'zh-CN': zh}.get(requested)
                if requested in ('en', 'pl', 'zh-CN') and fragment and fragment not in document.ids:
                    errors.append(f'{prefix}: missing historical section {fragment}')
        for link in document.links:
            url = urlsplit(link)
            if url.hostname == 'ekim-pl.github.io' and re.search(r'/android-fm1-flasher/(?:privacy/)?(?:en|pl|zh-CN)(?:/|$)', url.path):
                errors.append(f'{prefix}: legacy language URL {link}')
            if url.scheme or url.netloc:
                continue
            target = (path.parent / unquote(url.path)).resolve() if url.path else path
            if not target.is_relative_to(ROOT.resolve()):
                errors.append(f'{path.relative_to(ROOT)}: link escapes site: {link}')
                continue
            if target.is_dir():
                target /= 'index.html'
            if url.path and target in documents and set(target.relative_to(ROOT).parts[:-1]).intersection(('en', 'pl', 'zh-CN')):
                errors.append(f'{prefix}: link to legacy language directory: {link}')
            if not target.is_file():
                errors.append(f'{path.relative_to(ROOT)}: missing {link}')
            elif url.fragment and target in documents and unquote(url.fragment) not in documents[target].ids:
                errors.append(f'{path.relative_to(ROOT)}: missing anchor {link}')
    policies = {''.join(documents[ROOT / POLICY_PATHS[lang]].main_text).strip() for lang in LANGUAGES}
    if len(policies) != len(LANGUAGES):
        errors.append('Repeated privacy policy instead of a translation')
    assert not errors, '\n'.join(errors)
    print(f'Checked {len(documents)} HTML pages: links, anchors, translations and language switching')


if __name__ == '__main__':
    check()
