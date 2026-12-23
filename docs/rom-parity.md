# Podmiana firmware’u przez ROM na Androidzie

Stan na 12 grudnia 2026 r. Punktem wyjścia jest Android v0.12.2, `2cde1eed726fd190b8e51d94958fd5040ded265d`. Przebieg operacji porównano z M-Flasherem v0.12.1, `8fbece7348d758ac284325eed455781675ac95ff`. Wyniki planowania pochodzą z [nowszej rewizji](https://github.com/jvitkauskas/m-flasher/tree/500cb94c390ab5b25d9b34151f4c15ae8d3dc5a0). Warianty bootloadera 3.1 i loadera RAM 1.5 pochodzą z [wydania v3.1](https://github.com/jvitkauskas/m-bootloader/releases/tag/v3.1), `f71b87f2ff37ac857344f54b6c887e8ac5827985`. [Pochodzenie, licencje i SHA-256](../third_party/m-flasher-NOTICE.md).

## Obsługa jednego instrumentu

W ustawieniach włącz funkcje eksperymentalne. Wybierz **Urządzenia → Narzędzia instrumentu**. Podłącz jeden instrument w ROM lub wskaż jego port MIDI, również wtedy, gdy nazwa jest nierozpoznana. Zezwól Androidowi na dostęp do USB. Po przełączeniu wybrany port ma zniknąć, a nowy port ROM musi być jednoznaczny.

* **Wgraj firmware** otwiera plik z telefonu lub bibliotekę bez dodawania zadania do kolejki. Przy niepewnym rozpoznaniu sprawdź przesłanki, wybierz fizyczną płytę i ponów wybór pliku. Zmiana oznaczenia w obrębie rodziny może zmienić model wymagany przy następnej aktualizacji MIDI.
* **Zrób kopię** pozwala odczytać pełną pamięć lub dane użytkownika. Przy odpowiednim połączeniu MIDI dostępne są też MBOOT i archiwum OPEN. Pełną kopię można wyeksportować jako ZIP albo parę Linux BIN+JSON. Przechowuj oba pliki pod wspólną nazwą bazową.
* **Przywróć kopię** domyślnie obejmuje bootloader. Zaznacz **Zachowaj bieżący bootloader**, aby pominąć ten zakres. Zgodne UID pozwalają odtworzyć dane fabryczne. Obce UID chronią lokalne zakresy fabryczne. Przy braku UID każdy taki zakres musi być zgodny lub pusty na instrumencie, aby można było odtworzyć również dane fabryczne. Przy imporcie wybierz pliki BIN i JSON razem. Sam BIN służy do oglądania. Dla wcześniejszego importu bez JEDEC wybierz oryginalny JSON z pasującą sumą. Powstanie oddzielny poprawiony wpis. Przywracanie danych użytkownika wymaga zgodności urządzenia i układu danych. Pliki OPEN obsługuje osobny protokół MIDI.
* **Bootloader** obsługuje wbudowany obraz dla płyty, własny plik `.boot` oraz boot z prawidłowej paczki. Błędny zapis może wymagać naprawy sprzętowej. Zwykła podmiana firmware’u pozostawia bootloader bez zmian.

Przed zatwierdzeniem przeczytaj zakresy i ostrzeżenia o danych. Aplikacja porównuje dwa odczyty, zapisuje pełną kopię w pamięci prywatnej i odczytuje ją ponownie. Wyeksportuj kopię przed odinstalowaniem aplikacji. Zatwierdzenie dotyczy jednego planu. Przed kasowaniem następuje ponowne sprawdzenie urządzenia, źródła i stanu początkowego. Identyczny obraz kończy operację bez kasowania. Rozbieżność zawartości sektora dopuszcza jedno ponowienie. Po zapisie aplikacja porównuje całą pamięć i oddzielnie obserwuje powrót MIDI. Nowy port po restarcie wymaga potwierdzenia działania instrumentu przez operatora.

## Odtworzenie testów

Uruchom w katalogu głównym z Android SDK, JDK 17 i emulatorem lub telefonem testowym. Weryfikacja niezależnych wzorców wymaga repozytorium Git M-Flashera zawierającego wskazany commit oraz Rust z obsługą edycji 2024. Użyto rustc 1.89. Zmienna `M_FLASHER` wskazuje lokalny katalog tego repozytorium.

```sh
python3 scripts/rom_parity.py
./gradlew :shared:jvmTest :app:testDebugUnitTest :app:firmwareIntegrationTest :app:romParityTest
python3 scripts/rom_parity.py --reference "$M_FLASHER" --check-export
cmp build/rom-fixtures/vectors.json scripts/rom-vectors.json
python3 scripts/release_fixtures.py verify
python3 scripts/release_fixtures.py verify-integration
python3 tools/sync-resources.py --check
FM1_BUNDLE_INTEGRATION=1 python3 -m unittest discover -s scripts -p 'test_*.py'
./gradlew :app:lintDebug :app:lintRelease :app:assembleDebug :app:assembleRelease :app:connectedDebugAndroidTest
```

[Dotychczasowe sześć paczek](../scripts/firmware-fixtures.json) i [dwanaście dodatkowych](../scripts/rom-fixtures.json) mają przypięte sumy i adresy. Ponowne pobranie wszystkich 18 dało zgodne SHA-256. W przypadku rozbieżności zachowaj poprzednie oczekiwania, sprawdź wydanie autora i uzgodnij zmianę z wynikami planisty. Paczki i obrazy testowe pozostają w ignorowanym katalogu `build`.

[Adapter](../scripts/rom_parity.py) pobiera źródła przez `git show`, kompiluje oryginalne funkcje planujące w Rust z zastępczym urządzeniem i zapisuje osobny plik do porównania. Bazą jest `flash.bin` z fabrycznej paczki dopełniony do 1 MiB bajtami `0xFF`. [104 wzorce](../scripts/rom-vectors.json) obejmują 72 kombinacje firmware’u, w tym 36 odmów między rodzinami, 8 operacji bootloadera i 24 odtworzenia z różnymi UID oraz obiema opcjami boot. Test porównuje sumy wejść i całego wyniku, zakresy, adresy sektorów, odmowy oraz ostrzeżenia o modelu, układzie i braku adresu. Ponowne zastosowanie przyjętej paczki daje zero zmian. Test Android JVM wyeksportował BIN i JSON z publicznego obrazu. Linuksowy `backup_unit_id` odczytał UID z tego JSON, a `plan_restore` odtworzył także celowo zmieniony obszar fabryczny. W drugą stronę sprawdzono odczyt linuksowych metadanych i plan przywracania na Androidzie.

## Aktualizacja wzorców SHRUB z 23 grudnia 2026 r.

W trzech paczkach z serwera autora dla FM-1, SMK-37 Pro i SMK-37 Elite odczytano z `app.bin` oznaczenie `SHRUB V2.71`. [Lista wersji autora](https://shrub.audio/editor/notes) i [przypięte sumy SHA-256](../scripts/rom-fixtures.json). Ponowne wygenerowanie [wzorców w Rust](../scripts/rom-vectors.json) zmieniło tylko 12 przypadków SHRUB na czterech obrazach bazowych.

Dla FM-1 V016 pełny plan obejmuje 161 sektorów, a po zapisaniu samego obrazu aplikacji pozostaje 18 sektorów zasobu. Test porównuje wynik wznowionego planu z pełnym obrazem docelowym o SHA-256 `703051fd6095573c5309d880f19dc2a5dd21a6d6a618f7754d4f1329e7de15ab`. Dla obu wariantów SMK-37 V016 plan obejmuje 171 sektorów. Poniższe wyniki sprzętowe dotyczą wcześniejszej wersji 2.17.

## Wyniki automatyczne z 12 grudnia 2026 r.

Przed poprawką odtworzono obie odmowy w testach `offlineUnknownPackageReopensForNewRom` i `linuxSidecarSurvivesReopenAndPlansRestore`. Po zmianie oba testy przechodzą. Symulator przeprowadził cykl SLOOP → SHRUB → V016 → odtworzenie pierwszej kopii SLOOP z porównaniem całej pamięci. Osobno sprawdzono 2.4 → 3.0 → 3.1 → boot fabryczny. Przy nieczytelnej tabeli aplikacji ograniczone Recovery z V15 zmieniło wyłącznie uszkodzony sektor `0x4000` i odmówiło paczki V016. Symulacje obejmują zmianę pliku i pamięci, brak miejsca, przerwanie przed kasowaniem, zmianę portu, krótkie odczyty i ponowienie zapisu.

| Zestaw | Wynik |
| --- | --- |
| Shared JVM | 118 zaliczonych |
| Android JVM | 216 zaliczonych |
| Skrypty lokalnego testu FM-1 | 4 zaliczone |
| Integracja z oficjalnymi paczkami | 33 zaliczone |
| ROM | 5 zaliczonych, w tym 104 porównania z Rustem |
| Android 16, emulator FM1_Parity_API36 | 59 zaliczonych |
| Narzędzia wydania, w tym podpisane testowe AAB | 35 zaliczonych |

Obie lokalne bramki `release_fixtures.py` i kontrola synchronizacji tłumaczeń przeszły. Zbudowano APK debug i niepodpisany release. Lint debug oraz release zgłosiły po 47 ostrzeżeń i zero błędów. W obu scalonych manifestach wejściem jest `ComposeActivity`. Testy uruchomiono na utworzonym do tego celu emulatorze API 36. Lokalnie nie było obrazu API 34. Nie uruchamiano zdalnego procesu publikacji ani jego kontroli platform dla nowego commitu.

Bazowy FM-1 V016 z JEDEC `0xB36014` i kluczem `0x980F` ma sumę `e8f6f999122c479b840a746f39fdb9f82ac2f54862895998bdbb4f58415bdcd3`. SHRUB 2.17 zmienia 161 sektorów w zakresach `0x04000–0x92FFF` i `0xEA000–0xFBFFF`. Po zapisaniu wyłącznie głównego obrazu pozostaje 18 sektorów zasobu. Pełny wynik ma sumę `2b6d6d1971f5c560891c5a6b0909cf84367698f7fedd9475bab11b9e6e1eea87`.

Na tej samej bazie LOOM-8 0.31 zmienia 169 sektorów, wariant Card 172, Polly 0.6.5 zmienia 154 z zasobem pod `0xAB000`, a Melodee 1.6.1 zmienia 143 i zgłasza brak adresu zasobu. Z obu fabrycznych obrazów SMK V016 odpowiednie SHRUB 2.17 zmieniają po 171 sektorów. Dodatkowe 64 lokalne porównania liczby sektorów i skrótu wyniku lub odmowy zgodziły się z audytem. Na każdej z czterech lokalnych kopii FM-1 plan SHRUB obejmował 160 sektorów. Prywatne dane i ich identyfikatory pozostają poza repozytorium.

## Odbiór sprzętowy

Po podłączeniu instrumentu do komputera Linux wykrył urządzenie USB `4d4a:4155` i dwukierunkowy port `M-VAVE FM-1 MIDI 1`. Wysłano przez ALSA pojedyncze zapytanie `Protocol.identityQuery`. Parser `Protocol.identity` ze wspólnego modułu JVM odczytał odpowiedź `FM-1_901`. Ten identyfikator nie rozstrzyga, który obraz jest zainstalowany ani jaki jest wariant pamięci.

W osobnym emulatorze `FM1_USB_API36` (Android 16, Android Emulator 37.2.13) przekazano fizyczny FM-1 przez `-usb-passthrough` z filtrem VID/PID oraz portu hosta. Obraz Google APIs wymagał deklaracji `android.hardware.usb.host` w pliku dodatkowych funkcji testowego Androida. Po ponownym uruchomieniu usług Androida menedżer MIDI zgłosił jedno wejście i jedno wyjście. W lokalnym APK debug na ekranie **Devices → Read instrument** po zatwierdzeniu dostępu USB pojawiły się jeden podłączony instrument i identyfikator `FM-1_901`, zgodny z odczytem z Linuksa.

W oddzielnej sesji na tym samym porcie fizycznym wykryto urządzenie już pracujące w ROM (`4c4a:8057`, `WL80UBOOT1.00`). Po przekierowaniu tego interfejsu do emulatora oraz przyznaniu dostępu USB w Androidzie wykonano **Instrument tools → Back up → Read and back up ROM flash**. Loader RAM 1.5 odczytał JEDEC `0xB36014` i UID. Dwa odczyty po 1 MiB były identyczne. Aplikacja potwierdziła poprawność aplikacji instrumentu i obszaru boot. Na komputerze zweryfikowano rozmiar, sumę całego obrazu i sumę obszaru boot, a następnie kodem aplikacji wyeksportowano ZIP i parę Linux BIN+JSON. Oba obrazy były identyczne z kopią z emulatora. Plan pełnego odtworzenia na tym samym obrazie ze zgodnym UID wskazał zero zmian. Pliki, UID i sumy prywatnej kopii pozostają poza repozytorium.

W tej samej sesji ROM wybrano z Pobranych emulatora przypięty plik SHRUB 2.17. Aplikacja zaakceptowała deklarację `unknown` i pokazała 143 zmieniane sektory mimo identycznego oznaczenia `FM-1_901`. Nowa kopia z podglądu była bajtowo zgodna z pierwszym odczytem. Dla tej bazy planiści Androida i M-Flashera wygenerowali identyczne zakresy, adresy sektorów i cały obraz wynikowy. Zmian wymagały 142 sektory aplikacji i jeden sektor dźwięków `USR` pod `0xFB000–0xFBFFF`. Pozostałe 17 sektorów zasobu było zgodnych. Ponowne planowanie na obrazie wynikowym na komputerze dało zero zmian.

Po zatwierdzeniu tego planu przez operatora aplikacja zapisała SHRUB 2.17 na fizycznym FM-1.

* **Pamięć.** Aplikacja zweryfikowała zapisane sektory i porównała cały odczyt 1 MiB z planowanym obrazem. Ekran pokazał `Memory verified by full read-back`. Wynik `verified` zawierał SHA-256 paczki `640103ba9c023d90fb52a765263f73f0aeaa510bde6f242c2685c99913b7c5f3`. Fabryczny bootloader i dane fabryczne pozostały zgodne z kopią sprzed zapisu.
* **Restart.** Emulator przechwytywał wyłącznie interfejs ROM, więc aplikacja pokazała `Restart — MIDI return unconfirmed`. Na tym samym porcie fizycznym Linux ponownie wykrył `4d4a:4155` i dwukierunkowy port MIDI. Po restarcie FM-1 odpowiedział na zapytanie o identyfikację jako `FM-1_901`. Odpowiedź potwierdza komunikację MIDI. Wersję instalowanej paczki ustalono na podstawie jej sumy i porównania pamięci z planem.

### Seria katalogowa na fizycznym FM-1

12 grudnia 2026 r. na tej samej płycie z JEDEC `0xB36014` wykonano poniższą serię po wykonaniu świeżej kopii SHRUB. Przy każdym podglądzie sprawdzono UID i zabezpieczono kopię poza emulatorem. Dla każdej z ośmiu operacji aplikacja zweryfikowała zapisane sektory, porównała cały 1 MiB z planem przed restartem i zapisała `verified` z SHA-256 źródła. Na każdym etapie Linux potwierdził powrót na tym samym porcie i odebrał odpowiedź MIDI. Android widział tylko ROM.

| Operacja w kolejności wykonania | Zapisane sektory | Identyfikacja MIDI po restarcie |
| --- | ---: | --- |
| OberVave 3.9 | 142 | `FM-1_9539` |
| InfeKt 1.26.0 Multi BLE | 140 | `FM-1_49012600` |
| SLOOP 2.8.5 | 140 | `FM-1_900` |
| Felucca 1.8.5 | 140 | `FM-1_918` |
| Sillage 3.9.1 | 143 | `FM-1_946391` |
| Fabryczny V016 | 165 | `FM-1_016` |
| m-bootloader 3.1 dla FM-1 | 4 | `FM-1_016` |
| Pełne odtworzenie własnej kopii V016 z oryginalnym bootloaderem | 4 | `FM-1_016` |

Android i M-Flasher odmówiły instalacji Baud Girl FM-1+VA 102. PRCT sięgał do `0xD8FFF`, a obraz kończył się na `0xB9FFF`. Odmowę sprawdzono na kopii bez kasowania sprzętu. [Sumy publicznych paczek](../automations/packages.json) i [procedura lokalna](../automations/README.md) są oddzielone od pierwotnej macierzy 18 paczek.

Późniejsze odczyty po uruchomieniu porównano z planami dla rzeczywistych kopii sprzed poszczególnych operacji. Po OberVave różnił się sektor `0xE4000`, po InfeKt `0xDE000–0xDFFFF`, po SLOOP `0x9F000`, po Felucca brak zmian, po Sillage `0xFC000–0xFDFFF`, po V016 `0xBA000`, `0xDA000–0xE2FFF` i `0xEC000–0xEFFFF`. Wszystkie te różnice leżały poza zakresem instalacji. Bootloader i obszar fabryczny pozostały zgodne. Instalacja V016 zmieniła układ danych. Nie wykonywano resetu ustawień fabrycznych.

Po pierwszym uruchomieniu V016 wykonano kopię, którą następnie potwierdził kolejny odczyt. Po zmianie bootloadera i restarcie ponowny odczyt całego obrazu był identyczny z planowanym wynikiem obu planistów. Aplikacja wykryła `m-bootloader 3.1-f71b87f (fm1)`. Pełne odtworzenie własnej kopii V016 przywróciło oryginalne cztery sektory `0x00000–0x03FFF`. Pozostałe bajty już się zgadzały. Ostatni pełny odczyt wykonano przed końcowym restartem. Stan końcowy potwierdzono przez MIDI. Pierwsza kopia sprzed SHRUB pozostała w archiwum.

Podczas serii poprawiono skracanie identyfikatorów ROM do trzech cyfr. Poprawkę sprawdzono testem JVM i na obrazach z serii. Działający w emulatorze APK pozostał bez zmian do końca próby. Podczas testu użyto skryptów do przejścia MIDI → ROM, przygotowywania podglądów, zabezpieczania kopii i sprawdzania wyników. Ostateczne funkcje wyboru bootloadera i kopii w skrypcie sprawdzono na symulowanych ekranach. Na sprzęcie te pozycje wybrano bezpośrednio w aplikacji.

Do sprawdzenia pozostają przejście MIDI → ROM → MIDI w jednej sesji Androida, odtworzenie pierwszej kopii sprzed SHRUB, odsłuch i sterowanie. Nie uruchomiono dodatkowego instalatora brzmień i tablic fal InfeKt. Dostęp do węzłów ROM na hoście zakończono. Ścieżka ROM pozostaje eksperymentalna dla wszystkich modeli.

| Instrument | Co pozostaje do sprawdzenia na urządzeniu |
| --- | --- |
| FM-1 Puya i UCUN, każdy osobno | Pełny cykl podmian, zachowanie boot i key/MAC, dźwięk i zasoby, MIDI, MBOOT, presety i sekwencje, Recovery V15 w kontrolowanej próbie |
| Fame MiniFM | Rozpoznanie, zmiana zgłaszanego modelu i powrót, uruchomienie, dźwięk i dane |
| SMK-37 Pro | Port Private, numer seryjny po zmianie trybu, V016 i OPEN w obie strony, kalibracja, VM i USRFLASH, archiwum OPEN i trwałość projektu |
| SMK-37 Elite | Te same próby niezależnie, w tym współdzielony JEDEC, markery kalibracji oraz ich kopia |

Na każdej dopuszczonej do testów płycie zapisać pierwszą kopię poza telefonem. Przejść kolejno przez dwa różne firmware’y społecznościowe, fabryczny i odtworzenie pierwszej kopii. Po każdym kroku porównać zakresy, pełny odczyt, obszary chronione i bootloader, sprawdzić restart, sterowanie, dźwięk i zasoby. Osobno sprawdzić obie wersje loadera RAM dla różnych adresów, postęp na wyświetlaczu, 3.1 i powrót do fabrycznego bootloadera. Zebrać dowody dla każdego modelu przed zmianą ustawienia domyślnego.

## Osobny zakres deweloperski

`run-ram` pozostaje do osobnej implementacji i odbioru zgodnie z planem. W narzędziach zaawansowanych porównać z [CLI referencyjnym](https://github.com/jvitkauskas/m-flasher/blob/500cb94c390ab5b25d9b34151f4c15ae8d3dc5a0/src/cli.rs) wybór urządzenia, obraz, adres, kolejność wywołań, odmowy i zawartość pliku wynikowego. Sprawdzić granice RAM od `0x01C20000` do `0x01C7FD80` bez górnego końca, kolizję z aktywnym slotem 32 KiB, listę `NOT_CALLABLE`, odczyt od jednego bajtu do 16 MiB, przepełnienie adresu, fragmenty do 4096 bajtów i utratę połączenia. Wymagany osobny odbiór sprzętowy.
