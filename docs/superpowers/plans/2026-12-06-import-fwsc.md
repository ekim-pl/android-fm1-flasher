# Plan implementacji importu lokalnego FWSC na Androidzie

> Do wykonania w repozytorium android-fm1-flasher. Agent może użyć umiejętności executing-plans i odznaczać kroki po weryfikacji. Punktem odniesienia jest commit `c6e7593`. Przy nowszym HEAD najpierw sprawdź, które kroki są już zrealizowane.

**Cel użytkownika.** Pobieram firmware w przeglądarce. Otwieram **Biblioteka → Importuj plik FWSC… → Pobrane**, wybieram plik, widzę wykryty produkt i mogę przypisać paczkę do instrumentu w **Urządzeniach**. Sam uruchamiam instalację w **Zadaniach**. Cała ścieżka działa offline.

**Zakres.** Android, Kotlin, Compose, systemowy wybór dokumentu, istniejąca biblioteka i kolejka USB MIDI. Obsługujemy poprawne FWSC dla FM-1 spoza katalogu oraz cztery rozpoznane oficjalne wydania SMK-37 Pro/Elite (V016 i OPEN V01). Inne paczki SMK otrzymują komunikat o nieobsługiwanym wydaniu. Pierwsza wersja obejmuje wybór pliku wewnątrz aplikacji. Integracja z androidowym „Otwórz za pomocą” może być osobną zmianą.

**Główne przypadki regresji.** Ta sama nazwa dla różnych plików, ten sam plik pod dwiema nazwami, ograniczenie sprzętowe znane z katalogu, zmiana paczki między wyborem a zapisem oraz utrata dostępu do dokumentu Androida. Kroki poniżej przypisują te przypadki do konkretnych testów.

## 1. Rozpoznanie zawartości i trwały zapis

Pliki w pakiecie `pl/ekim/fm1_flasher`: `app/src/main/java/…/LocalLibrary.kt`, `shared/src/commonMain/kotlin/…/FirmwarePackage.kt` (istniejący parser), `CatalogModels.kt` i `CatalogSource.kt` (reguły tożsamości). Testy w `app/src/test/java/…/LocalLibraryTest.kt` i `app/src/androidTest/java/…/CatalogDatabaseTest.kt`.

- [ ] Zacznij od testu importu z istniejącą próbką `testPackage()`. Poprawne FM-1 spoza katalogu dostaje lokalne pochodzenie, wykryty produkt, pełny SHA-256 i `chip="unknown"`. Dwa importy tych samych bajtów dają jeden klucz. Dwa różne poprawne obrazy o tej samej nazwie dają dwa klucze. Po ponownym otwarciu biblioteki oba obrazy można odczytać offline. Sprawdź również ścieżkę z rzeczywistym `CatalogDatabase`, której używa aplikacja.
- [ ] Uruchom `./gradlew :app:testDebugUnitTest --tests '*LocalLibraryTest'` i potwierdź, że nowy przypadek ujawnia brak ogólnego importu.
- [ ] W `LocalLibrary` dodaj `importFirmware(raw: ByteArray, catalog: Catalog?): LocalPackage`. Użyj `FirmwarePackage.inspect(raw)` i istniejącego zapisu paczek. Dla oficjalnego SMK dopasuj produkt i hash do `officialSmkCatalogEntries()`. Dla własnego FM-1 przyjmij zarezerwowany identyfikator źródła lokalnego, pełny hash jako ID i produkt z paczki jako domyślną nazwę. Nazwa pliku nie decyduje o modelu ani kluczu. Wyświetlany opis pochodzenia lokalizuj w UI. Źródło lokalne nie wymaga subskrypcji ani adresu pobierania.
- [ ] Przy dopasowaniu produktu i SHA-256 do znanego wpisu użyj jego metadanych i istniejących reguł zgodności. Sprawdź wszystkie znane deklaracje dla tych bajtów, zanim utworzysz wpis lokalny. Przetestuj sprzeczne deklaracje old/new, wpis oznaczony jako unsupported oraz znane wycofanie identyfikowalne dla tych bajtów. Import nie może zamienić znanego ograniczenia na unknown. Przy kilku równoważnych wpisach wybór musi być deterministyczny. Ponowne zaimportowanie historycznej wersji nie powinno nadpisać nowszego obrazu zapisanego pod kluczem wydania katalogowego.
- [ ] Przetestuj uszkodzony CRC, nierozpoznany produkt i nieoficjalny SMK. Po błędzie lista i wcześniejszy wybór pozostają spójne. Zachowaj testy dla wszystkich czterech znanych paczek SMK i dotychczasowe zasady stock. Użyj istniejących fixture’ów zgodnie z konfiguracją CI.
- [ ] Powtórz testy biblioteki. Sprawdź wariant z `catalog=null`, pustym katalogiem i katalogiem zawierającym inne paczki. `Catalog.removed` ma specjalną regułę dla pustej listy źródeł. Zapewnij poprawną obsługę własnego wpisu również w `localFlashEntry` i widoku szczegółów, zachowując dotychczasowe reguły dla wpisów katalogowych.

## 2. Import z normalnego ekranu Biblioteki

Pliki Androida: `ComposeActivity.kt` i `FlasherService.kt`. W `composeApp/src/commonMain/kotlin/pl/ekim/fm1_flasher/`: `FlasherApp.kt`, `CoreStrings.kt`, w razie potrzeby `AppBackend.kt` dla dostępności akcji. Testy: `FleetUiTest.kt` i `FirmwareSelectionTest.kt` w `app/src/androidTest/java/pl/ekim/fm1_flasher/`.

- [ ] Dodaj test Compose dla `fleetAvailable=true`, trybu offline i pustej biblioteki. Kliknięcie **Importuj plik FWSC…** z głównej Biblioteki wysyła dokładnie jedną akcję `IMPORT_FIRMWARE`. Test powinien najpierw wykazać brak przycisku na tym ekranie.
- [ ] Udostępnij akcję w nagłówku Biblioteki, także przy pustej liście. Wykorzystaj istniejący `ACTION_OPEN_DOCUMENT`, działający również u dostawców zwracających ogólny MIME. Dostępność powiąż z obsługą importu na Androidzie. Dodaj teksty PL, EN i zh-Hans zgodnie z istniejącymi zasobami.
- [ ] W `FlasherService.importFirmware(uri)` zachowaj ograniczony odczyt przez `BackupImport.bounded` i `FirmwarePackage.MAX_SIZE` (4 MiB), następnie wywołaj importer z aktualnym katalogiem. Ustaw wybór i odśwież bibliotekę po udanym zapisie. Po imporcie pokaż wykryty produkt i wynik, a dla własnego pliku także pochodzenie „Plik użytkownika”. Rozróżnij pobranie z sieci od użycia pliku już zapisanego.
- [ ] Przetestuj anulowanie wyboru dokumentu, niedostępny URI i plik większy niż limit. Anulowanie wraca do biblioteki, błąd odczytu daje komunikat, a wcześniejszy wybór pozostaje dostępny. Po sukcesie ponowne uruchomienie aplikacji i usunięcie pliku z Pobranych nie przeszkadzają w użyciu lokalnej kopii. Sam import nie dodaje zadania i nie rozpoczyna operacji USB.

## 3. Instalacja przez istniejącą kolejkę i odbiór

Punkty integracji: `FleetScreen.kt`, `FleetStore.kt`, `FlasherService.kt`, `InstallPolicy.kt` i `FlashSession.kt`. Testy: `app/src/test/java/pl/ekim/fm1_flasher/FleetStoreTest.kt`, `FleetUiTest.kt` oraz istniejące testy integracyjne firmware. Instrukcja użytkownika: `docs/user-guide.md`.

- [ ] Dodaj przypadek przechodzący przez wybór zaimportowanej paczki dla konkretnego urządzenia. Dla FM-1 z nieznaną zgodnością wykorzystaj istniejące potwierdzenie `forceUnknown` powiązane z SHA-256. Zweryfikuj, że zmiana hasha unieważnia potwierdzenie, znana niezgodność old/new blokuje zapis, a SMK odrzuca zły model lub nieobsługiwane przejście. Dla poprawnego SMK zachowaj weryfikację numeru seryjnego i ponownego połączenia.
- [ ] Przygotuj zadanie offline, następnie zmień bajty zapisanej paczki lub dostarcz nową konfliktową deklarację katalogową dla tego samego hasha. Sprawdź na symulowanym transporcie, że ponowna walidacja przed zapisem zatrzymuje instalację przed wysłaniem obrazu. Sprawdź również pozytywny przypadek poprawnego własnego FM-1 po wymaganym potwierdzeniu. Poprawiaj ścieżkę kolejki tylko tam, gdzie te testy wykażą brak obsługi lokalnego wpisu.
- [ ] Uzupełnij instrukcję o kroki **Biblioteka → Importuj plik FWSC… → Urządzenia → Zadania**, obsługiwane paczki SMK i znaczenie nieznanej zgodności pamięci FM-1.
- [ ] Uruchom zestaw z CI: `./gradlew --no-daemon :shared:jvmTest :app:testDebugUnitTest :app:lintDebug :app:assembleDebug`. Na emulatorze Androida uruchom `./gradlew :app:connectedDebugAndroidTest`. Oczekiwany wynik obu poleceń to `BUILD SUCCESSFUL`. Sprawdź raporty pominiętych testów wymagających fixture’ów.
- [ ] Na Androidzie sprawdź wybór paczki z Pobranych przy wyłączonej sieci, jej widoczność po restarcie i dodanie zadania dla odpowiedniego modelu. W podsumowaniu oddziel wynik testów z symulowanym transportem od ewentualnego zapisu na fizycznym instrumencie.
