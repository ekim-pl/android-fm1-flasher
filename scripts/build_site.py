#!/usr/bin/env python3
"""Build the public documentation without copying application or signing files."""

import argparse
import os
import re
from pathlib import Path
import posixpath
import shutil
from html import escape
from urllib.parse import quote, urlsplit

import markdown
from markdown.treeprocessors import Treeprocessor
from markdown.extensions import Extension

from pages_template.scripts.pages_theme import THEME, document, translation
from site_sections import historical_sections


# Keep adjacent spaces inside protected spans. GTranslate trims translated text nodes.
PROTECTED_NAMES = r" ?\b(?:SMK-37(?: Pro| Elite)?|(?:M-VAVE |Awesome )?FM-1(?: Flasher)?|DX7|V016|OPEN V01|SOL-1)\b ?"
ROOT = Path(__file__).resolve().parent.parent
OUT = ROOT / 'build/site'
# One source for every public page, including previously localized URLs.
PAGES = {
    'index.html': ('website/index.md', 'Firmware updates over USB MIDI'),
    'documentation.html': ('docs/user-guide.md', 'User guide'),
    'faq.html': ('docs/faq.md', 'USB and installation FAQ'),
    'iphone.html': ('docs/ios/iphone.md', 'iPhone installation'),
    'dx7.html': ('docs/dx7-banks.md', 'DX7 banks'),
    'verification.html': ('docs/verification.md', 'Verification and limits'),
    'developers.html': ('website/developers.md', 'For firmware developers'),
    'about.html': ('about/README.md', 'About the app'),
    'privacy.html': ('PRIVACY_POLICY.md', 'Privacy policy'),
    'license.html': ('LICENSE.md', 'MIT License'),
    'publication.html': ('website/distribution.md', 'Release channels'),
    'github-actions.html': ('website/workflows.md', 'GitHub Actions and distribution'),
    'pages.html': ('website/pages.md', 'Website deployment'),
    'commonmark-license.html': ('third_party/commonmark-LICENSE.txt', 'CommonMark — BSD-2-Clause license'),
}
SOURCE_PAGES = {source: page for page, (source, _) in PAGES.items()}
SOURCE_PAGES['README.md'] = 'index.html'
LEGACY_LANGUAGES = ('en', 'pl', 'zh-CN', 'ja')
ALIASES = {f'{lang}/{page}': (lang, page) for lang in LEGACY_LANGUAGES for page in PAGES}
ALIASES.update({
    'about/en.html': ('en', 'about.html'),
    'about/pl.html': ('pl', 'about.html'),
    'about/zh-Hans.html': ('zh-CN', 'about.html'),
    'privacy-policy.html': ('en', 'privacy.html'),
    'privacy-pl.html': ('pl', 'privacy.html'),
    'privacy-zh-CN.html': ('zh-CN', 'privacy.html'),
    'privacy/index.html': ('en', 'privacy.html'),
    **{f'privacy/{lang}/index.html': (lang, 'privacy.html') for lang in LEGACY_LANGUAGES},
})
FDROID_PAGES = {'fdroid/repo/index.html': 'Stable', 'fdroid-nightly/repo/index.html': 'Nightly'}
ASSETS = {
    **{str(path.relative_to(ROOT)): 'assets/screenshots/' + str(path.relative_to(ROOT / 'fastlane/metadata/android'))
       for path in sorted((ROOT / 'fastlane/metadata/android').glob('*/images/phoneScreenshots/*.png'))},
    'assets/xy/controller.png': 'assets/xy/controller.png',
    'assets/xy/settings.png': 'assets/xy/settings.png',
    'assets/icon.svg': 'assets/icon.svg',
    'assets/readme-cover.png': 'assets/readme-cover.png',
    'assets/github-social-preview.png': 'assets/github-social-preview.png',
    'composeApp/src/commonMain/composeResources/font/inter.ttf': 'assets/inter.ttf',
    'third_party/Inter-OFL.txt': 'licenses/inter.txt',
    'website/style.css': 'assets/style.css',
    **{f'website/icons/{name}': f'assets/icons/{name}' for name in ('ekim.webp', 'awesome-fm1.svg')},
    'third_party/commonmark-LICENSE.txt': 'licenses/commonmark.txt',
}
repository = os.environ.get('GITHUB_REPOSITORY', 'ekim-pl/android-fm1-flasher')
server = os.environ.get('GITHUB_SERVER_URL', 'https://github.com').rstrip('/')
ref = os.environ.get('GITHUB_REF_NAME', 'main')
repository_url = f'{server}/{repository}'


def relative(target, output):
    return posixpath.relpath(target, posixpath.dirname(output) or '.')


class Links(Treeprocessor):
    def run(self, tree):
        for element in tree.iter('img'):
            source = posixpath.normpath(posixpath.join(posixpath.dirname(self.source), element.get('src', '')))
            if source in ASSETS:
                element.set('src', relative(ASSETS[source], self.output))
                element.set('loading', 'lazy')
                if source.startswith('assets/xy/'):
                    element.set('width', '2400')
                    element.set('height', '1080')
                elif source.startswith('fastlane/metadata/android/'):
                    element.set('width', '1080')
                    element.set('height', '2400')
        for element in tree.iter('a'):
            href = element.get('href', '')
            url = urlsplit(href)
            if url.scheme or url.netloc or not url.path:
                continue
            source = posixpath.normpath(posixpath.join(posixpath.dirname(self.source), url.path))
            page = SOURCE_PAGES.get(source)
            if source == 'about':
                page = 'about.html'
            elif source == 'publication':
                page = 'publication.html'
            elif source.startswith('publication/privacy/'):
                page = 'privacy.html'
            target = page or ASSETS.get(source)
            if target:
                element.set('href', relative(target, self.output)
                            + (f'?{url.query}' if url.query else '')
                            + (f'#{url.fragment}' if url.fragment else ''))
            else:
                kind = 'tree' if (ROOT / source).is_dir() else 'blob'
                element.set('href', f'{repository_url}/{kind}/{quote(ref, safe="")}/{quote(source)}'
                            + (f'#{url.fragment}' if url.fragment else ''))


class SiteLinks(Extension):
    def __init__(self, source, output):
        super().__init__()
        self.source, self.output = source, output

    def extendMarkdown(self, md):
        links = Links(md)
        links.source, links.output = self.source, self.output
        md.treeprocessors.register(links, 'site_links', 5)


def write_page(page, output, legacy='en'):
    source, title = PAGES[page]
    content = (ROOT / source).read_text(encoding='utf-8')
    if page == 'license.html':
        content = '# ' + content
    elif page == 'commonmark-license.html':
        content = f'# {title}\n\n{content}'
    md = markdown.Markdown(extensions=[
        'fenced_code', 'tables', 'toc', 'attr_list', 'md_in_html', SiteLinks(source, output),
    ])
    body = md.convert(content)
    body = body.replace('<code>', '<code translate="no">').replace('<code class=', '<code translate="no" class=')
    for target, fragment in historical_sections(page, legacy):
        alias = f'<span id="{fragment}"></span>'
        if target == 'content':
            body = alias + body
        else:
            heading = f'id="{target}">'
            assert heading in body, f'Missing section {target} in {page}'
            body = body.replace(heading, heading + alias, 1)

    if page == 'index.html':
        intro, marker, rest = body.partition('<!-- end-hero -->')
        assert marker, f'Missing end of hero in {source}'
        body = (f'<section class="hero"><div>{intro}</div>'
                f'<div class="instrument"><img src="{relative("assets/github-social-preview.png", output)}" '
                f'alt="An FM-1 connected to an Android phone over USB" width="1280" height="640"></div>'
                f'</section>{rest}')
    else:
        sections = md.toc_tokens[0]['children']
        if len(sections) >= 3:
            links = ''.join(f'<a href="#{entry["id"]}">{escape(entry["name"])}</a>' for entry in sections)
            body = (f'<details class="contents"><summary>On this page</summary>'
                    f'<nav aria-label="On this page">{links}</nav></details>{body}')
        body = f'<article>{body}</article>'
    render(page, output, title, body)


def render(page, output, title, body):
    languages = translation(relative('assets/translate.js', output), protected_pattern=PROTECTED_NAMES)
    nav = ''
    for target, label in [('documentation.html', 'Guide'), ('iphone.html', 'iPhone'),
                          ('dx7.html', 'DX7 banks'), ('faq.html', 'FAQ'),
                          ('developers.html', 'Developers'), ('about.html', 'About')]:
        current = ' aria-current="page"' if page == target else ''
        nav += f'<a href="{relative(target, output)}"{current}>{label}</a>'
    footer_nav = ''.join(f'<a href="{relative(target, output)}">{label}</a>' for target, label in [
        ('publication.html', 'Downloads'), ('verification.html', 'Test results'),
        ('privacy.html', 'Privacy'), ('license.html', 'License'), ('pages.html', 'Website'),
    ])
    description = ('Update M-VAVE FM-1 firmware over USB MIDI, manage DX7 banks and connect multiple instruments. '
                   'Get the Android app or try the experimental iPhone build.')
    head = f'''
<script async src="https://www.googletagmanager.com/gtm.js?id=GTM-5MFG5M5W"></script>
<script>
  window.dataLayer = window.dataLayer || [];
  function gtag(){{dataLayer.push(arguments);}}
  gtag('js', new Date());
</script>
<title>{escape(title)} | FM-1 Flasher</title>
<meta name="description" content="{escape(description, quote=True)}">
<link rel="canonical" href="{relative(page, output)}">
<link rel="icon" href="{relative('assets/icon.svg', output)}" type="image/svg+xml">
<link rel="stylesheet" href="{relative('assets/style.css', output)}">
<link rel="stylesheet" href="{relative('assets/translate.css', output)}">'''
    content_html = f'''<a class="skip" href="#content">Skip to content</a>
<header><a class="brand" translate="no" href="{relative('index.html', output)}"><img src="{relative('assets/icon.svg', output)}" alt="" width="48" height="48"><span class="brand-name">FM-1 <span>Flasher</span></span></a>
<nav class="languages" aria-label="Choose language">{languages}</nav>
<nav class="project-nav" aria-label="Project navigation">{nav}</nav>
<a class="header-github" href="{escape(repository_url, quote=True)}" aria-label="GitHub" title="GitHub"><svg viewBox="0 0 24 24" aria-hidden="true"><path d="M9 19c-4 1-4-2-6-2m12 4v-3c0-1 .1-1.5-.5-2 3-.3 6-1.5 6-6a4.5 4.5 0 0 0-1.2-3.1A4 4 0 0 0 19.2 3S18 2.6 15 4.5a14 14 0 0 0-6 0C6 2.6 4.8 3 4.8 3a4 4 0 0 0-.1 3.9A4.5 4.5 0 0 0 3.5 10c0 4.5 3 5.7 6 6-.5.5-.6 1-.5 2v3"/></svg></a></header>
<main id="content">{body}</main>
<section class="awesome-promo" aria-labelledby="awesome-title"><img src="{relative('assets/icons/awesome-fm1.svg', output)}" alt="" width="160" height="160"><div><h2 id="awesome-title">Awesome FM-1</h2><p>Browse community firmware, tools and projects for the M-VAVE FM-1.</p><a class="awesome-cta" href="https://ekim-pl.github.io/awesome-fm1/">Explore the catalog <span aria-hidden="true">→</span></a></div></section>
<footer><span class="footer-brand" translate="no"><img src="{relative('assets/icon.svg', output)}" alt="" width="28" height="28">FM-1 Flasher</span><p>An independent project by Ekim. Firmware and artwork belong to their authors.</p>
<nav class="resources" aria-label="Resources">{footer_nav}<a href="{escape(repository_url)}/releases">Releases</a></nav>
<nav class="footer-links" aria-label="Social links"><a class="personal-site" href="https://ekim-pl.github.io/" aria-label="Ekim"><img class="ekim-logo" src="{relative('assets/icons/ekim.webp', output)}" alt="" width="70" height="28"></a> <a href="https://github.com/ekim-pl" aria-label="GitHub"><svg viewBox="0 0 24 24" aria-hidden="true"><path d="M9 19c-4 1-4-2-6-2m12 4v-3c0-1 .1-1.5-.5-2 3-.3 6-1.5 6-6a4.5 4.5 0 0 0-1.2-3.1A4 4 0 0 0 19.2 3S18 2.6 15 4.5a14 14 0 0 0-6 0C6 2.6 4.8 3 4.8 3a4 4 0 0 0-.1 3.9A4.5 4.5 0 0 0 3.5 10c0 4.5 3 5.7 6 6-.5.5-.6 1-.5 2v3"/></svg></a> <a href="https://www.youtube.com/@ekim-pl" aria-label="YouTube"><svg viewBox="0 0 24 24" aria-hidden="true"><rect x="2" y="5" width="20" height="14" rx="4"/><path d="m10 9 5 3-5 3Z"/></svg></a> <a href="https://www.instagram.com/ekimpl/" aria-label="Instagram"><svg viewBox="0 0 24 24" aria-hidden="true"><rect x="3" y="3" width="18" height="18" rx="5"/><circle cx="12" cy="12" r="4"/><circle cx="17.5" cy="6.5" r=".8" fill="currentColor"/></svg></a> <a href="https://www.tiktok.com/@ekim_pl" aria-label="TikTok"><svg viewBox="0 0 24 24" aria-hidden="true"><path d="M14 3h3a5 5 0 0 0 5 5v3a8 8 0 0 1-5-1.7V16a6 6 0 1 1-6-6v3a3 3 0 1 0 3 3Z"/></svg></a> <a href="https://discord.com/users/1422549758785880215" aria-label="Discord"><svg viewBox="0 0 24 24" aria-hidden="true"><path d="M7 5a19 19 0 0 1 10 0l1-2m-11 2L6 3M7 5C4 6 2 11 2 17l5 3 2-3m8-12c3 1 5 6 5 12l-5 3-2-3M6 16a15 15 0 0 0 12 0"/><circle cx="8" cy="12" r="1"/><circle cx="16" cy="12" r="1"/></svg></a></nav></footer>
'''
    html = document('en', head, content_html, body_attributes={'data-language': 'en', 'data-page': page})
    destination = OUT / output
    destination.parent.mkdir(parents=True, exist_ok=True)
    destination.write_text(html, encoding='utf-8')


def style_fdroid_pages():
    # Keep fdroidserver's QR code and fingerprinted link for this exact deployment.
    for output, channel in FDROID_PAGES.items():
        path = OUT / output
        if not path.parent.exists():
            continue
        link, = re.findall(r'href="(https://fdroid\.link/#(https://[^"?]+)\?fingerprint=([0-9a-fA-F]{64}))"',
                           path.read_text(encoding='utf-8'))
        href, address, fingerprint = map(escape, link)
        title = f'F-Droid · {channel}'
        info = ('Get stable Android releases without Firebase.' if channel == 'Stable' else
                'Nightly builds include test analytics. Back up your library before switching channels. '
                'Returning to Stable may require uninstalling the app.')
        body = f"""<article><h1>{title}</h1><p>{info}</p>
<p>Open the link on your Android device or scan the code with your F-Droid client.</p>
<p><a class="button" href="{href}">Add the {channel} repository</a></p>
<a href="index.png"><img src="index.png" width="224" height="224" alt="F-Droid {channel} repository QR code"></a>
<h2>Repository address</h2><p><code translate="no">{address}</code></p>
<h2>Signing key fingerprint (SHA-256)</h2><p><code translate="no">{fingerprint}</code></p></article>"""
        render(output, output, title, body)


def build():
    if OUT.exists():
        shutil.rmtree(OUT)
    OUT.mkdir(parents=True)
    for source, target in ASSETS.items():
        destination = OUT / target
        destination.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(ROOT / source, destination)
    for asset in ('translate.css', 'translate.js'):
        shutil.copyfile(THEME / 'assets' / asset, OUT / 'assets' / asset)
    for page in PAGES:
        write_page(page, page)
    for output, (legacy, page) in ALIASES.items():
        write_page(page, output, legacy)
    (OUT / '.nojekyll').touch()
    print(f'Built {len(PAGES)} English pages and {len(ALIASES)} legacy URLs in {OUT}')


if __name__ == '__main__':
    parser = argparse.ArgumentParser()
    parser.add_argument('--fdroid-pages', action='store_true', help='Style repository pages after signing')
    if parser.parse_args().fdroid_pages:
        style_fdroid_pages()
    else:
        build()
