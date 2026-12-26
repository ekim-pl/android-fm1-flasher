"""Historical section IDs for incoming links to the former translations."""

# English target, Polish fragment, Simplified Chinese fragment
SECTIONS = {
    'documentation.html': [
        ('fm-1-flasher-user-guide', 'fm-1-flasher-instrukcja', 'fm-1-flasher'),
        ('platform-support', 'obsugiwane-platformy', '_1'),
        ('instrument-colors', 'kolory-instrumentow', '_2'),
        ('getting-started', 'pierwsza-instalacja-i-plan-aktualizacji', '_3'),
        ('library-and-sources', 'biblioteka-i-zroda', '_4'),
        ('multiple-instruments-on-a-hub', 'wiele-fm-1-na-hubie-otg', 'otg-fm-1'),
        ('tasks-stopping-and-failures', 'zadania-zatrzymywanie-i-bedy', '_5'),
        ('settings-and-experimental-tools', 'ustawienia-i-funkcje-eksperymentalne', '_6'),
        ('experimental-smk-37-pro-and-elite', 'eksperymentalna-obsuga-smk-37-pro-i-elite', 'smk-37-pro-elite'),
        ('building-and-testing', 'budowanie-i-testy', '_7'),
        ('ios-development', 'ios', 'ios'),
        ('verification-status', 'zakres-weryfikacji', '_8'),
        ('privacy-and-attribution', 'prywatnosc-i-autorstwo', '_9'),
        ('diagnostics-and-storage-cleanup', 'diagnostyka-i-czyszczenie-pamieci', '_10'),
        ('full-screen-settings', 'penoekranowe-ustawienia', '_11'),
        ('catalog-providers-and-authentication', 'providery-katalogow-i-uwierzytelnianie', '_12'),
        ('forced-installation-when-compatibility-is-unknown', 'wymuszenie-przy-nieznanej-zgodnosci', '_13'),
        ('screenshots', 'zrzuty-ekranu', '_14'),
        ('full-flash-backups', 'kopie-i-plan-zapisu-w-0101', '0101'),
        ('finding-your-way-around', 'nawigacja-i-wyglad', None),
    ],
    'developers.html': [
        ('for-firmware-developers', 'dla-tworcow-firmware', '_1'),
        ('join-awesome-fm-1', 'doacz-do-awesome-fm-1', 'awesome-fm-1'),
        ('prepare-a-source', 'przygotuj-zrodo', '_2'),
        ('private-github-repository', 'prywatne-repozytorium-github', 'github'),
        ('authentication-and-licensed-access', 'autoryzacja-i-dostep-licencjonowany', '_3'),
        ('integration-checklist', 'lista-kontrolna', '_4'),
    ],
    'index.html': [
        ('fm-1-flasher-for-android', 'fm-1-flasher-na-androida', 'android-fm-1-flasher'),
        ('getting-started', 'pierwsze-kroki', '_1'),
        ('devices-library-tasks', 'urzadzenia-biblioteka-zadania', '_2'),
        ('returning-after-a-restart', 'powrot-po-restarcie', '_3'),
        ('for-developers', 'dla-deweloperow', '_4'),
        ('documentation', 'dokumentacja', '_5'),
        ('privacy-and-open-source', 'prywatnosc-i-otwarty-kod', '_6'),
        ('latest-video', 'najnowszy-film', '_7'),
    ],
    'about.html': [
        ('your-instruments', 'twoje-instrumenty', '_1'),
        ('one-installation-plan', 'jeden-plan-instalacji', '_2'),
        ('returning-through-a-hub', 'powrot-przez-hub', '_3'),
        ('shared-firmware-library', 'wspolna-biblioteka-firmware', '_4'),
        ('tools-and-platforms', 'narzedzia-i-platformy', '_5'),
        ('privacy-and-licenses', 'prywatnosc-i-licencje', '_6'),
        ('diagnostics-and-storage-cleanup', 'diagnostyka-i-czyszczenie-pamieci', '_7'),
        ('full-screen-settings', 'penoekranowe-ustawienia', '_8'),
        ('acknowledgements', 'podziekowania', '_9'),
        ('experimental-smk-37-pro-and-elite', 'eksperymentalna-obsuga-smk-37-pro-i-elite', 'smk-37-pro-elite'),
        ('dx7-banks', 'banki-dx7', 'dx7'),
    ],
    'pages.html': [
        ('project-website-on-github-pages', 'strona-projektu-na-github-pages', 'github-pages'),
        ('first-deployment', 'pierwsza-publikacja', '_1'),
        ('languages-and-stable-addresses', 'jezyki-i-stae-adresy', '_2'),
        ('local-build', 'budowanie-lokalne', '_3'),
        ('editing-content', 'edycja-tresci', '_4'),
        ('sharing-deployment-with-an-f-droid-repository', 'wspolna-publikacja-z-repozytorium-f-droid', 'f-droid'),
    ],
    'privacy.html': [
        ('privacy-policy-fm1-flasher', 'polityka-prywatnosci-fm-1-flasher', 'fm-1-flasher'),
        ('publisher-and-contact', 'wydawca-i-kontakt', '_1'),
        ('local-information', 'dane-lokalne', '_2'),
        ('network-connections', 'poaczenia-sieciowe', '_3'),
        ('information-visible-to-external-services', 'dane-widoczne-dla-serwisow-zewnetrznych', '_4'),
        ('storage-deletion-and-offline-use', 'przechowywanie-usuwanie-i-offline', '_5'),
        ('changes-and-questions', 'zmiany-i-pytania', '_6'),
        ('experimental-backups-and-rom-tools', 'eksperymentalne-kopie-i-narzedzia-rom', 'rom'),
    ],
    'license.html': [
        ('content', 'licencja-mit', 'mit'),
    ],
    'commonmark-license.html': [
        ('content', 'commonmark-licencja-bsd-2-clause', 'commonmark-bsd-2-clause'),
    ],
}

# Most automatic Japanese IDs matched the Chinese IDs. The guide and
# developer page also used explicit IDs and a different section order.
JAPANESE = {
    'documentation.html': {
        'fm-1-flasher-user-guide': 'fm-1-flasher',
        'finding-your-way-around': 'navigation',
        'tasks-stopping-and-failures': 'tasks',
        'diagnostics-and-storage-cleanup': 'diagnostics',
        'ios-development': 'ios',
        'privacy-and-attribution': 'privacy',
        'forced-installation-when-compatibility-is-unknown': 'force-installation',
        'select-and-install-firmware': 'smk-install',
        'choose-a-backup-and-recovery-path': 'smk-backup',
        'verification-status': 'smk-verification',
    },
    'developers.html': {
        'for-firmware-developers': '_1',
        'join-awesome-fm-1': 'awesome-fm-1',
        'private-github-repository': 'github',
        'authentication-and-licensed-access': '_2',
        'integration-checklist': '_3',
    },
}


def historical_sections(page, language):
    if language == 'ja' and page in JAPANESE:
        yield from JAPANESE[page].items()
    elif language != 'en':
        for target, pl, zh in SECTIONS.get(page, []):
            fragment = pl if language == 'pl' else zh
            if language == 'ja' and target == 'privacy-policy-fm1-flasher':
                fragment = 'fm1-flasher'
            if fragment and fragment != target:
                yield target, fragment
