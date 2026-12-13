# Kandydat iOS do TestFlight i App Store

Na razie brakuje potwierdzonego archiwum, danych zespołu, zgód i odbioru sprzętowego. Do [pierwszej instalacji](iphone.md) nie potrzeba tej procedury. Poniższe czynności wymagają decyzji właściciela. Workflow nie zgłasza aplikacji do recenzji ani jej nie publikuje.

## Przygotowanie

1. Po przystąpieniu do Apple Developer Program sprawdź dostępność dokładnego `pl.ekim.fm1-flasher`, zarejestruj explicit App ID i utwórz rekord iOS w App Store Connect. Konflikt rozstrzyga właściciel przed podpisaniem. Zmiana ID wymaga ponownego sprawdzenia kodu, profilu i danych.
2. Uzgodnij umowy, terytoria, status wydawcy oraz [wymagania Apple](https://developer.apple.com/support/upcoming-requirements/). Sprawdzone minimum dla wysyłki to Xcode 26 i iOS SDK 26. Minimum projektu dla urządzenia to osobno iOS 15.0. Rodzina 1 oznacza interfejs iPhone. Sprawdź również tryb zgodności na iPadzie. Natywne wsparcie iPada wymaga dodatkowych testów i materiałów.
3. Na Linuksie w nowym prywatnym katalogu **poza repozytorium** wykonaj poniższe polecenia. Wprowadź hasła lokalnie. Przekaż Apple wyłącznie CSR przy tworzeniu certyfikatu Apple Distribution, pobierz certyfikat jako `distribution.cer` i dopiero wtedy wykonaj ostatnie dwa polecenia.

```bash
umask 077
openssl genrsa -aes256 -out distribution.key 2048
openssl req -new -key distribution.key -out distribution.certSigningRequest
openssl x509 -inform DER -in distribution.cer -out distribution.pem
openssl pkcs12 -export -inkey distribution.key -in distribution.pem -out distribution.p12
```

4. Wybierz ten certyfikat w profilu App Store Connect dla konkretnego ID. Utwórz zespołowy klucz API App Store Connect z najniższą rolą pozwalającą czytać rekord i wysyłać kompilacje. Chroń kopie poza Git. Za odnowienie odpowiada właściciel wydania. Daty wygaśnięcia certyfikatu i profilu oraz termin rotacji API są nieustalone. Wpisz je w prywatny rejestr przed pierwszym użyciem. Profil iloader nie służy do wydania.

## Izolacja i uruchomienie

Workflow `FM-1 iOS Release` celowo odrzuca publiczne repozytoria. Bez zaufanego prywatnego repozytorium i kontrolowanego przekazania plików zatrzymaj się tutaj. Nie zmieniaj widoczności źródłowego projektu. Po osobnej zgodzie można użyć prywatnej kopii z identycznym SHA i ściśle ograniczonym dostępem do Actions. Każdy czytelnik tej kopii może mieć dostęp do artefaktów. Zachowaj prywatność także po zakończeniu przebiegu.

- Chroń `main`, wymagaj przeglądu zmian i zablokuj oba środowiska dla wszystkich pozostałych gałęzi i tagów. Wymagaj ręcznej autoryzacji każdego etapu z sekretami przez właściciela. Jeśli plan GitHub nie zapewnia tych zabezpieczeń, nie konfiguruj sekretów. Ustaw zmienne repozytorium `IOS_TEAM_ID` i numeryczne `ASC_APP_ID`.
- Wyłącznie w `ios-sign` ustaw sekrety `IOS_P12_BASE64`, `IOS_P12_PASSWORD`, `IOS_PROFILE_BASE64`. Wyłącznie w `ios-upload` ustaw `ASC_KEY_P8_BASE64`, `ASC_KEY_ID`, `ASC_ISSUER_ID`. Base64 to kodowanie. Nie umieszczaj wartości w poleceniach, zgłoszeniach ani logach.
- Uruchom w tej samej kopii `FM-1 iOS` na `main` i sprawdź zielony wynik dla zatwierdzonego SHA. Przejrzyj testy i artefakt urządzenia. Następnie dla `FM-1 iOS Release` wpisz pełny `source_sha` i wolny dodatni `build_number`. Wersja marketingowa pochodzi z XcodeGen. Android zachowuje własną numerację. Dla próby pozostaw `upload` wyłączone. Do rzeczywistej wysyłki wybierz nowy numer i odrębnie zatwierdź opcję wysyłki przed uruchomieniem.
- Pierwsze zatwierdzenie `ios-upload` pozwala sprawdzić w [App Store Connect](https://developer.apple.com/documentation/appstoreconnectapi/get-v1-builds) zgodność rekordu i dostępność numeru jeszcze przed podpisaniem. Każdy zajęty numer blokuje próbę, również przy innym SHA. W `ios-sign` skrypt importuje tożsamość do tymczasowego pęku kluczy jednorazowego runnera, kontroluje profil i podpis, wykonuje `archive` oraz `export`. Zweryfikuj opcje z `xcodebuild -help` przy zmianach Xcode. Pobierz prywatny pakiet przed upływem dwóch dni, zabezpiecz IPA, manifest i dSYM w szyfrowanym archiwum, sprawdź SHA-256 IPA. Zachowaj powiązanie z przebiegiem i numerem.
- Przed drugim zatwierdzeniem `ios-upload` porównaj SHA źródeł, wersję, numer i SHA-256 z podsumowaniem podpisu. Skrypt powtórzy kontrolę sumy i dostępności numeru, wykona walidację altool i jedną [wysyłkę Transporter](https://developer.apple.com/help/app-store-connect/manage-builds/upload-builds/). Przy błędzie lub utracie odpowiedzi najpierw sprawdź status tej wersji i numeru w App Store Connect, również historię wysyłek. Brak wyniku zaraz po wysyłce niczego nie dowodzi. Przy Processing poczekaj. Nie ponawiaj przyjętej wysyłki ani całego przebiegu. Przy koniecznej zmianie binarki użyj nowego numeru i powtórz odbiór.

## Odbiór i recenzja

Po przetworzeniu odpowiedz zgodnie z rzeczywistym użyciem szyfrowania. W [wewnętrznym TestFlight](https://developer.apple.com/help/app-store-connect/test-a-beta-version/add-internal-testers/) dodaj właściciela i przypisz właściwy build do grupy. Dla kandydata sklepowego pomiń opcję TestFlight Internal Only. Nie zakładaj przeniesienia prywatnej biblioteki. Powtórz na tym samym telefonie pełny [odbiór](acceptance.md), także z FM-1. Przy braku potwierdzonego zapisu wstrzymaj publikację.

| Wersja/build | SHA źródła | SHA-256 IPA | TestFlight | FM-1 | Zgoda |
|---|---|---|---|---|---|
| nie ustalono | — | — | nie wykonano | nie sprawdzono | brak |

Sprawdź [wytyczne recenzji](https://developer.apple.com/app-store/review/guidelines/), licencje firmware, grafik, nazwy producenta i prawa do udostępniania materiałów. Niewyjaśnione prawa blokują dystrybucję. Przygotuj rzeczywiste zrzuty, opis ograniczony do iOS, kategorię, klasyfikację wiekową, URL wsparcia i publiczną politykę. Obecny opis Androida nie wystarcza do App Privacy. Porównaj raport prywatności archiwum i zależności z manifestem, ruchem HTTPS do katalogów, GitHub, serwerów plików i obrazów, metadanymi połączeń, przechowywaniem biblioteki, historii zadań i logów oraz importem i udostępnianiem pakietów, banków DX7 i kopii MBOOT. Rozstrzygnij retencję i cele przetwarzania ze stronami trzecimi. Brak Firebase sam nie uzasadnia deklaracji o braku zbierania danych.

Propozycja Review Notes do uzupełnienia sprawdzonymi nazwami ekranów i konfiguracją sprzętu po odbiorze.

> Browse public catalogs, import a local FWSC file and inspect the downloaded library without connecting hardware. To read identity, connect one M-VAVE FM-1 over USB MIDI with a data cable and adequate power. Refresh ports, select the instrument and read its model and version. Firmware is data for the external instrument and never runs on iPhone. Only after verifying compatibility, backup and recovery, select the matching package, review the FM-1 queue in Tasks, confirm the update and keep the app foregrounded. Confirm the new port when prompted and independently read back the final version.

Dołącz film z działającej konfiguracji i przygotuj sprzęt dla recenzenta na żądanie. Film nie gwarantuje akceptacji. Właściciel porównuje build z raportem, wybiera wydanie ręczne i osobno wysyła do recenzji. Zmiana binarki oznacza nowy cykl. Po akceptacji i ręcznej publikacji sprawdź instalację sklepową, zimny start, bibliotekę i odczyt przed dodaniem linków. Przy ryzyku błędnego zapisu wstrzymaj dystrybucję, ostrzeż użytkowników i przygotuj poprawkę. Wycofanie ze sprzedaży nie usuwa instalacji.

## Kontrola zasobów i prywatności

Ikony iPhone i 1024 px RGB pochodzą z repozytoryjnego `assets/icon.svg`. Zweryfikuj wygląd na urządzeniu i prawa przed zgłoszeniem. W `Platform.ios.kt` zegar monotoniczny korzysta z `NSProcessInfo.systemUptime` dla limitów czasu i pomiarów odstępów. Manifest zawiera [powód 35F9.1](https://developer.apple.com/documentation/bundleresources/app-privacy-configuration/nsprivacyaccessedapitypes/nsprivacyaccessedapitype). Eksportuj wyłącznie dozwolone różnice czasu. Przed wydaniem sprawdź także znaczniki czasu CoreMIDI w eksporcie oraz raport końcowego archiwum, w tym statyczny Kotlin/Native i Compose. W źródłach hosta i iosMain nie znaleziono bezpośredniego użycia UserDefaults, dat modyfikacji plików ani pomiarów wolnej przestrzeni. NativeStorage czyta rozmiar pojedynczego pliku. Deklaracje zależności, dane pobierane przez serwery i pełna ankieta App Privacy wymagają weryfikacji. Nie przyjęto z góry odpowiedzi o braku zbierania danych.
