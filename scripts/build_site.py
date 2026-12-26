#!/usr/bin/env python3
"""Build the public documentation without copying application or signing files."""

import os
from pathlib import Path
import posixpath
import shutil
from html import escape
from urllib.parse import quote, urlsplit

import markdown
from markdown.treeprocessors import Treeprocessor
from markdown.extensions import Extension

from pages_template.scripts.pages_theme import THEME, document, translation
from site_sections import SECTIONS


PROTECTED_NAMES = r"\b(?:SMK-37(?: Pro| Elite)?|(?:M-VAVE )?FM-1(?: Flasher)?|DX7|V016|OPEN V01)\b"
ROOT = Path(__file__).resolve().parent.parent
OUT = ROOT / 'build/site'
LANGUAGES = {
    'en': {
        'html': 'en', 'name': 'English', 'skip': 'Skip to content',
        'languages': 'Choose language', 'navigation': 'Project navigation',
        'developers': 'Developers', 'guide': 'Guide', 'about': 'About', 'privacy': 'Privacy',
        'releases': 'Releases', 'license': 'License', 'independent': 'FM-1 Flasher supports Android and experimental iPhone builds for USB MIDI updates. Firmware and artwork belong to their respective authors.',
        'awesome_text': 'Discover community firmware, projects and resources for the M-VAVE FM-1.', 'awesome_cta': 'Explore Awesome FM-1',
        'description': 'Update M-VAVE FM-1 firmware over USB MIDI on Android or try the experimental iPhone build. Guides, documentation and privacy.',
        'titles': {
            'index.html': 'FM-1 Flasher — firmware over USB MIDI',
            'iphone.html': 'iPhone installation', 'dx7.html': 'DX7 banks', 'verification.html': 'Verification and limits',
            'documentation.html': 'Technical guide', 'about.html': 'About the app',
            'faq.html': 'USB and installation FAQ',
            'privacy.html': 'Privacy policy', 'license.html': 'MIT License',
            'publication.html': 'Publication materials',
            'github-actions.html': 'GitHub Actions and distribution',
            'pages.html': 'Website deployment', 'developers.html': 'For firmware developers',
            'commonmark-license.html': 'CommonMark — BSD-2-Clause license',
        },
    },
    'pl': {
        'html': 'pl', 'name': 'Polski', 'skip': 'Przejdź do treści',
        'languages': 'Wybierz język', 'navigation': 'Nawigacja projektu',
        'developers': 'Dla twórców', 'guide': 'Instrukcja', 'about': 'O aplikacji', 'privacy': 'Prywatność',
        'releases': 'Wydania', 'license': 'Licencja', 'independent': 'FM-1 Flasher obsługuje aktualizacje przez USB MIDI na Androidzie i eksperymentalnie na iPhonie. Firmware i grafiki należą do ich autorów.',
        'awesome_text': 'Odkryj firmware, projekty i zasoby społeczności dla M-VAVE FM-1.', 'awesome_cta': 'Poznaj Awesome FM-1',
        'description': 'Aktualizacje M-VAVE FM-1 przez USB MIDI na Androidzie i eksperymentalnie na iPhonie. Instrukcje, dokumentacja i prywatność.',
        'titles': {'privacy.html': 'Polityka prywatności'},
    },
    'zh-CN': {
        'html': 'zh-Hans', 'name': '简体中文', 'skip': '跳转到正文',
        'languages': '选择语言', 'navigation': '项目导航',
        'developers': '固件开发者', 'guide': '使用指南', 'about': '关于应用', 'privacy': '隐私',
        'releases': '发布版本', 'license': '许可证', 'independent': 'FM-1 Flasher 支持在 Android 和 iPhone 实验版上通过 USB MIDI 更新 M-VAVE FM-1。固件和图像的权利归各自作者所有。',
        'awesome_text': '探索 M-VAVE FM-1 的社区固件、项目和资源。', 'awesome_cta': '探索 Awesome FM-1',
        'description': 'FM-1 Flasher 安卓版和 iPhone 实验版可通过 USB MIDI 更新 M-VAVE FM-1 固件。使用指南、技术文档与隐私政策。',
        'titles': {'privacy.html': '隐私政策'},
    },
    'ja': {'html': 'ja', 'name': '日本語', 'skip': '本文へ移動', 'languages': '言語を選択', 'navigation': 'プロジェクト内の移動', 'social': '関連サイトとSNS', 'developers': '開発者向け', 'guide': '使い方', 'about': 'アプリについて', 'privacy': 'プライバシー', 'releases': 'リリース', 'license': 'ライセンス', 'independent': 'ファームウェアを探し、USB MIDI 経由で M-VAVE FM-1 を更新できる Android アプリです。ファームウェアと画像の権利は各作者に帰属します。', 'awesome_text': 'M-VAVE FM-1 のコミュニティが公開するファームウェア、プロジェクト、資料を探せます。', 'awesome_cta': 'Awesome FM-1 を見る', 'description': 'Android 版 FM-1 Flasher で USB MIDI 経由で M-VAVE FM-1 を更新する方法、技術資料とプライバシーポリシー。', 'titles': {'index.html': 'FM-1 Flasher — USB MIDI でファームウェアを更新', 'documentation.html': '技術ガイド', 'about.html': 'アプリについて', 'privacy.html': 'プライバシーポリシー', 'license.html': 'MIT ライセンス', 'publication.html': '公開用資料', 'github-actions.html': 'GitHub Actions と Google Play', 'pages.html': 'ウェブサイトの公開', 'developers.html': 'ファームウェア開発者向けガイド', 'commonmark-license.html': 'CommonMark — BSD-2-Clause ライセンス'}},
}
PAGES = {
    'developers.html': {'en': 'website/developers.md', 'ja': 'website/ja/developers.md'},
    'index.html': {'en': 'website/index.md', 'ja': 'website/ja/index.md'},
    'documentation.html': {'en': 'docs/user-guide.md', 'ja': 'website/ja/documentation.md'},
    'faq.html': {'en': 'docs/faq.md'},
    'iphone.html': {'en': 'docs/ios/iphone.md'},
    'dx7.html': {'en': 'docs/dx7-banks.md'},
    'verification.html': {'en': 'docs/verification.md'},
    'about.html': {'en': 'about/README.md', 'ja': 'about/README.ja.md'},
    'privacy.html': {'en': 'PRIVACY_POLICY.md', 'pl': 'website/pl/privacy.md', 'zh-CN': 'website/zh-CN/privacy.md', 'ja': 'website/ja/privacy.md'},
    'license.html': {'en': 'LICENSE.md', 'ja': 'website/ja/license.md'},
    'publication.html': {'en': 'publication/README.txt', 'ja': 'website/ja/publication.txt'},
    'github-actions.html': {'en': 'publication/github-actions.txt', 'ja': 'website/ja/github-actions.txt'},
    'pages.html': {'en': 'website/pages.md', 'ja': 'website/ja/pages.md'},
    'commonmark-license.html': {'en': 'third_party/commonmark-LICENSE.txt', 'ja': 'website/ja/commonmark-license.md'},
}
SOURCE_PAGES = {source: page for page, translations in PAGES.items() for source in translations.values()}
# The project overview is the website equivalent of the root README.
SOURCE_PAGES['README.md'] = 'index.html'
POLICY_PATHS = {'en': 'privacy.html', 'pl': 'privacy-pl.html', 'zh-CN': 'privacy-zh-CN.html', 'ja': 'ja/privacy.html'}


def public_path(page, language):
    if page == 'privacy.html':
        return POLICY_PATHS[language]
    return f'ja/{page}' if language == 'ja' and 'ja' in PAGES[page] else page


ALIASES = {page: ('en', page) for page in PAGES}
ALIASES.update({path: (lang, 'privacy.html') for lang, path in POLICY_PATHS.items()})
ALIASES.update({
    'about/en.html': ('en', 'about.html'),
    'about/pl.html': ('pl', 'about.html'),
    'about/zh-Hans.html': ('zh-CN', 'about.html'),
    'privacy-policy.html': ('en', 'privacy.html'),
    'privacy/index.html': ('en', 'privacy.html'),
    **{f'privacy/{language}/index.html': (language, 'privacy.html') for language in LANGUAGES},
})
ASSETS = {
    **{str(path.relative_to(ROOT)): 'assets/screenshots/' + str(path.relative_to(ROOT / 'fastlane/metadata/android'))
       for path in sorted((ROOT / 'fastlane/metadata/android').glob('*/images/phoneScreenshots/*.png'))},
    'assets/xy/controller.png': 'assets/xy/controller.png',
    'assets/xy/settings.png': 'assets/xy/settings.png',
    'assets/icon.svg': 'assets/icon.svg',
    'assets/readme-cover.png': 'assets/readme-cover.png',
    'assets/github-social-preview.png': 'assets/github-social-preview.png',
    'website/style.css': 'assets/style.css',
    **{f'website/icons/{name}': f'assets/icons/{name}' for name in ('ekim.webp', 'awesome-fm1.svg')},
    'third_party/commonmark-LICENSE.txt': 'licenses/commonmark.txt',
}
repository = os.environ.get('GITHUB_REPOSITORY', '')
server = os.environ.get('GITHUB_SERVER_URL', 'https://github.com').rstrip('/')
ref = os.environ.get('GITHUB_REF_NAME', 'main')
repository_url = f'{server}/{repository}' if repository else ''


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
            language = next((code for code, path in PAGES.get(page, {}).items() if path == source), 'en')
            if source == 'PRIVACY_POLICY.md':
                language = self.language
            if source == 'about':
                page = 'about.html'
            elif source == 'publication':
                page = 'publication.html'
            elif source.startswith('publication/privacy/'):
                page = 'privacy.html'
                parts = source.split('/')
                if parts[2] in LANGUAGES:
                    language = parts[2]
            target = public_path(page, language) if page else ASSETS.get(source)
            if target:
                element.set('href', relative(target, self.output)
                            + (f'?{url.query}' if url.query else '')
                            + (f'#{url.fragment}' if url.fragment else ''))
            elif repository_url:
                kind = 'tree' if (ROOT / source).is_dir() else 'blob'
                element.set('href', f'{repository_url}/{kind}/{quote(ref, safe="")}/{quote(source)}'
                            + (f'#{url.fragment}' if url.fragment else ''))
            else:
                # Local builds without a remote keep source-only references readable.
                element.tag = 'span'
                element.attrib.clear()


class SiteLinks(Extension):
    def __init__(self, source, output, language):
        super().__init__()
        self.source, self.output, self.language = source, output, language

    def extendMarkdown(self, md):
        links = Links(md)
        links.source, links.output = self.source, self.output
        links.language = self.language
        md.treeprocessors.register(links, 'site_links', 5)


def write_page(language, page, output):
    # Old language URLs serve the English original even when scripts are blocked.
    requested = language
    if requested not in PAGES[page]:
        language = 'en'
    ui = LANGUAGES[language]
    source = PAGES[page][language]
    title = ui['titles'][page]
    content = (ROOT / source).read_text(encoding='utf-8')
    if source.endswith('.txt'):
        body = f'<h1>{escape(title)}</h1><pre>{escape(content)}</pre>'
    else:
        body = markdown.markdown(content, extensions=[
            'fenced_code', 'tables', 'toc', *(['attr_list'] if language == 'ja' else []), SiteLinks(source, output, language),
        ])
    body = body.replace('<code>', '<code translate="no">').replace('<code class=', '<code translate="no" class=')
    if requested in ('pl', 'zh-CN'):
        for target, pl, zh in SECTIONS.get(page, []):
            fragment = pl if requested == 'pl' else zh
            if fragment and fragment != target:
                alias = f'<span id="{fragment}"></span>'
                if target == 'content':
                    body = alias + body
                else:
                    heading = f'id="{target}">'
                    assert heading in body, f'Missing section {target} in {page}'
                    body = body.replace(heading, heading + alias, 1)
    languages = ''
    alternates = ''
    if page != 'privacy.html':
        preferred = requested if requested != 'en' and language == 'en' else ''
        languages = translation(
            relative('assets/translate.js', output), preferred=preferred, protected_pattern=PROTECTED_NAMES,
        )
        if 'ja' in PAGES[page]:
            other = 'en' if language == 'ja' else 'ja'
            target = relative(public_path(page, other), output)
            label = LANGUAGES[other]['name']
            languages += f'<a href="{target}" lang="{other}" hreflang="{other}">{label}</a>'
    else:
        flags = {'en': '🇬🇧', 'pl': '🇵🇱', 'zh-CN': '🇨🇳', 'ja': '🇯🇵'}
        for code in LANGUAGES:
            target = relative(POLICY_PATHS[code], output)
            html_language = LANGUAGES[code]['html']
            current = ' aria-current="true"' if code == language else ''
            languages += (f'<a data-language="{code}" href="{target}" lang="{html_language}" '
                          f'hreflang="{html_language}" aria-label="{LANGUAGES[code]["name"]}" title="{LANGUAGES[code]["name"]}"{current}><span aria-hidden="true">{flags[code]}</span></a>')
            alternates += f'<link rel="alternate" hreflang="{html_language}" href="{target}">\n'
    nav = ''.join(f'<a href="{relative(public_path(target, language), output)}">{ui[label]}</a>'
                  for target, label in [('documentation.html', 'guide'), ('developers.html', 'developers'), ('about.html', 'about'),
                                        ('privacy.html', 'privacy')])
    if repository_url:
        nav += f'<a href="{escape(repository_url, quote=True)}/releases">{ui["releases"]}</a>'
    nav += f'<a href="{relative(public_path('license.html', language), output)}">{ui["license"]}</a>'

    if page == 'index.html' and language == 'en':
        intro, separator, rest = body.partition('<h2')
        quick_start, marker, remaining = rest.partition('<!-- end-quick-start -->')
        assert marker, f'Missing end of quick start in {source}'
        body = (f'<section class="home-row home-hero"><div>{intro}</div>'
                f'<img class="home-cover" src="{relative("assets/github-social-preview.png", output)}" '
                f'alt="" width="1280" height="640"></section>'
                f'<section class="home-row home-quick-start">'
                f'<img class="home-cover" src="{relative("assets/readme-cover.png", output)}" '
                f'alt="" width="1536" height="1024" loading="lazy">'
                f'<div>{separator}{quick_start}</div></section>{remaining}')
    head = f'''
<script async src="https://www.googletagmanager.com/gtm.js?id=GTM-5MFG5M5W"></script>
<script>
  window.dataLayer = window.dataLayer || [];
  function gtag(){{dataLayer.push(arguments);}}
  gtag('js', new Date());
</script>
<title>{escape(title)} | FM-1 Flasher</title>
<meta name="description" content="{escape(ui['description'], quote=True)}">
{alternates}<link rel="canonical" href="{relative(public_path(page, language), output)}">
<link rel="icon" href="{relative('assets/icon.svg', output)}" type="image/svg+xml">
<link rel="stylesheet" href="{relative('assets/style.css', output)}">
<link rel="stylesheet" href="{relative('assets/translate.css', output)}">'''
    content_html = f'''<a class="skip" href="#content">{ui['skip']}</a>
<header><a class="brand" translate="no" href="{relative(public_path('index.html', language), output)}"><img src="{relative('assets/icon.svg', output)}" alt="" width="48" height="48"><span class="brand-name">FM-1 <span>Flasher</span></span></a>
<nav class="languages" aria-label="{ui['languages']}">{languages}</nav>
<nav class="project-nav" aria-label="{ui['navigation']}">{nav}</nav>
<a class="header-github" href="{escape(repository_url or 'https://github.com/ekim-pl/android-fm1-flasher', quote=True)}" aria-label="GitHub" title="GitHub"><svg viewBox="0 0 24 24" aria-hidden="true"><path d="M9 19c-4 1-4-2-6-2m12 4v-3c0-1 .1-1.5-.5-2 3-.3 6-1.5 6-6a4.5 4.5 0 0 0-1.2-3.1A4 4 0 0 0 19.2 3S18 2.6 15 4.5a14 14 0 0 0-6 0C6 2.6 4.8 3 4.8 3a4 4 0 0 0-.1 3.9A4.5 4.5 0 0 0 3.5 10c0 4.5 3 5.7 6 6-.5.5-.6 1-.5 2v3"/></svg></a></header>
<main id="content">{body}</main>
<section class="awesome-promo" aria-labelledby="awesome-title"><img src="{relative('assets/icons/awesome-fm1.svg', output)}" alt="" width="160" height="160"><div><h2 id="awesome-title">Awesome FM-1</h2><p>{ui['awesome_text']}</p><a class="awesome-cta" href="https://ekim-pl.github.io/awesome-fm1/">{ui['awesome_cta']} <span aria-hidden="true">→</span></a></div></section>
<footer><span class="footer-brand" translate="no"><img src="{relative('assets/icon.svg', output)}" alt="" width="28" height="28">FM-1 Flasher</span><p>{ui['independent']}</p>
<nav class="footer-links" aria-label="Social links"><a class="personal-site" href="https://ekim-pl.github.io/" aria-label="Ekim"><img class="ekim-logo" src="{relative('assets/icons/ekim.webp', output)}" alt="" width="70" height="28"></a> <a href="https://github.com/ekim-pl" aria-label="GitHub"><svg viewBox="0 0 24 24" aria-hidden="true"><path d="M9 19c-4 1-4-2-6-2m12 4v-3c0-1 .1-1.5-.5-2 3-.3 6-1.5 6-6a4.5 4.5 0 0 0-1.2-3.1A4 4 0 0 0 19.2 3S18 2.6 15 4.5a14 14 0 0 0-6 0C6 2.6 4.8 3 4.8 3a4 4 0 0 0-.1 3.9A4.5 4.5 0 0 0 3.5 10c0 4.5 3 5.7 6 6-.5.5-.6 1-.5 2v3"/></svg></a> <a href="https://www.youtube.com/@ekim-pl" aria-label="YouTube"><svg viewBox="0 0 24 24" aria-hidden="true"><rect x="2" y="5" width="20" height="14" rx="4"/><path d="m10 9 5 3-5 3Z"/></svg></a> <a href="https://www.instagram.com/ekimpl/" aria-label="Instagram"><svg viewBox="0 0 24 24" aria-hidden="true"><rect x="3" y="3" width="18" height="18" rx="5"/><circle cx="12" cy="12" r="4"/><circle cx="17.5" cy="6.5" r=".8" fill="currentColor"/></svg></a> <a href="https://www.tiktok.com/@ekim_pl" aria-label="TikTok"><svg viewBox="0 0 24 24" aria-hidden="true"><path d="M14 3h3a5 5 0 0 0 5 5v3a8 8 0 0 1-5-1.7V16a6 6 0 1 1-6-6v3a3 3 0 1 0 3 3Z"/></svg></a> <a href="https://discord.com/users/1422549758785880215" aria-label="Discord"><svg viewBox="0 0 24 24" aria-hidden="true"><path d="M7 5a19 19 0 0 1 10 0l1-2m-11 2L6 3M7 5C4 6 2 11 2 17l5 3 2-3m8-12c3 1 5 6 5 12l-5 3-2-3M6 16a15 15 0 0 0 12 0"/><circle cx="8" cy="12" r="1"/><circle cx="16" cy="12" r="1"/></svg></a></nav></footer>
'''
    html = document(ui['html'], head, content_html, body_attributes={'data-language': language, 'data-page': page})
    destination = OUT / output
    destination.parent.mkdir(parents=True, exist_ok=True)
    destination.write_text(html, encoding='utf-8')


def build():
    for page, translations in PAGES.items():
        assert 'en' in translations and set(translations) <= set(LANGUAGES)
        if page == 'privacy.html':
            assert set(translations) == set(LANGUAGES)
        for source in translations.values():
            assert (ROOT / source).is_file(), f'Missing translation source: {source}'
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
        for language in LANGUAGES:
            write_page(language, page, f'{language}/{page}')
    for output, (language, page) in ALIASES.items():
        write_page(language, page, output)
    (OUT / '.nojekyll').touch()
    print(f'Built {len(PAGES)} English pages with legacy URLs, localized privacy policies and {len(ALIASES)} compatibility pages in {OUT}')


if __name__ == '__main__':
    build()
