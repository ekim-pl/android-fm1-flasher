# Raport DX7 z 12 grudnia 2026

## Wyniki końcowe

Zbudowano i zainstalowano na odizolowanym emulatorze API 36 [APK debug](../app/build/outputs/apk/debug/app-debug.apk). Zweryfikowano podpis APK v2. SHA-256 wynosi `0392b6e2d965fc26e9a0ed39db3d56160ca25afc4b7e6124e87973d675c7478a`. Plik powstaje lokalnie podczas kompilacji. Nie opublikowano wydania.

| Zestaw | Zaliczone | Błędy | Pominięte |
| --- | ---: | ---: | ---: |
| Shared JVM | 130 | 0 | 0 |
| Android JVM | 230 | 0 | 0 |
| Integracja firmware’u | 33 | 0 | 0 |
| Parytet ROM | 5 | 0 | 0 |
| Android API 36 | 63 | 0 | 0 |
| Automatyzacja Python | 6 | 0 | 0 |
| Łącznie | 467 | 0 | 0 |

Ponownego wywołania testu w dwóch procesach nie doliczono do liczby testów. Obie fazy przeszły. Lint debug zgłosił 0 błędów i 47 ostrzeżeń. Obie bramki wydania, zgodność tłumaczeń PL, EN i zh-Hans, weryfikacja 18 paczek, 104 wektorów ROM, 5 wejść DX7 i kontrola diffu przeszły. Emulację zakończono po próbach. [Lista kontrolna](superpowers/plans/2026-12-12-banki-dx7.md) ma 32 potwierdzone pola i 2 otwarte próby fizyczne, poza powyższą tabelą.

## Granice weryfikacji

Próby wykonano na wejściach publicznych i syntetycznych. Nie wykonywano zapisu na fizycznym instrumencie. Brak sprzętowego potwierdzenia wysyłki, kanału, wyboru litery, ponownego eksportu, trwałości po restarcie i odsłuchu. [Procedura odbioru](dx7-banks.md) wymaga osobnej zgody. Eksperymentalny profil dotyczy jednego FM-1 V016. FM-1 V015, MiniFM, SMK Pro, SMK Elite oraz firmware społecznościowe pozostają poza profilem transferu. Biblioteka offline nie wymaga sprzętu.

## Sprawdzone funkcje

1. **Kodek**. Odtworzono odrzucenie na bajcie 1025 w starym profilu. Sprawdzono cztery SYX z przypiętej rewizji KingParamount, jeden BIN, pięć SHA-256, cztery sumy Yamaha i odtworzenie ramek z BIN. W APK znajduje się manifest. Nie dołączono banków.
2. **Biblioteka**. Sprawdzono ponowne otwarcie prywatnej kopii, deduplikację zawartości bez utraty przypisań, konflikt rewizji, brak miejsca, zachowanie po wycofaniu źródła i uszkodzenie indeksu źródeł.
3. **Ekran Androida**. Test uruchamia ComposeActivity i przechodzi przez przełącznik i filtr. Wywołuje wynik systemowego wyboru dokumentu z URI testowym. Obejmuje plik usunięty po imporcie, niedostępny dokument, odczyt i eksport po ponownym uruchomieniu ekranu oraz packed BIN i ZIP z A=B. Nie automatyzowano interfejsu dostawcy plików. Testy archiwum sprawdzają też rozbieżność katalogu centralnego, nieprawidłowe ścieżki, sumy oraz przekroczenie limitu.
4. **Odbiór**. Profil DX7 z limitem 4104 bajtów sprawdzono na fragmentach, z F8, brakującym końcem, przekroczeniem limitu i kilkoma ramkami. W symulacji sprawdzono pojedynczą literę i kopię A–D oraz odmowy dla innych profili.
5. **Transfer**. Test na ekranie zatwierdzenia korzysta z podstawionego backendu i produkcyjnego przebiegu MIDI z symulatorem. Sprawdzono dwukrotne kliknięcie, przerwanie po B bez C i D, błędną literę, podmianę danych, zmianę generacji portu, brak miejsca, wczesne i opóźnione echo. Zgodny zestaw daje zero wysyłek banków. W symulowanym pełnym przebiegu eksport był rozróżnialny dzięki innemu kanałowi. Identyczna ramka pozostaje niezweryfikowana i zatrzymuje serię. Powtórzenie prób w dwóch osobnych procesach Androida potwierdziło trwałość kopii przy przerwaniu podglądu i odmowę starego tokenu.
6. **Odbiór**. Automat porównuje pliki bez dostępu do MIDI. Pozostawiono dwa otwarte punkty sprzętowe. Sam dokument planu zawiera 34 pola wyboru mimo opisu mówiącego o 35.
7. **Edycja i źródła**. Sprawdzono jeden zmieniony rekord, 31 zachowanych, cofanie, kanał i sumę. Testy źródeł korzystają z kontrolowanych odpowiedzi HTTP i sprawdzają zakres adresów, brak przekazywania uwierzytelnienia, kolizje rewizji, podmianę bajtów i dostęp offline.

Weryfikacja obejmuje bieżący checkout z zastanymi zmianami ROM. Wydzielono commity DX7 bez publikacji. Część przewodników była już lokalnie zmieniona. Uzupełnienia w tych plikach wydzielono osobno, a w istniejącym nieśledzonym przewodniku automatyzacji pozostawiono dopisek w katalogu roboczym.

## Odtworzenie

Użyj JDK 17, Android SDK 36 i osobnego emulatora API 36 bez przekazywania fizycznych urządzeń. Polecenia wykonaj w katalogu repozytorium. Do pierwszego pobrania paczek i zależności potrzebna jest sieć. Testy kompilacji w tej sesji korzystały z pamięci podręcznej Gradle i flagi `--offline`.

```bash
python3 scripts/dx7_fixtures.py
python3 scripts/rom_parity.py
./gradlew :shared:jvmTest :app:testDebugUnitTest :app:firmwareIntegrationTest :app:romParityTest
./gradlew :app:lintDebug :app:assembleDebug :app:connectedDebugAndroidTest
python3 -m unittest discover -s automations
python3 tools/sync-resources.py --check
python3 scripts/release_fixtures.py verify
python3 scripts/release_fixtures.py verify-integration
git diff --check
```

Dodatkowa próba przerwania procesu korzysta z dwóch oddzielnych uruchomień tego samego testu. Ustaw `ANDROID_SERIAL` na numer odizolowanego emulatora. Faza `prepare` kończy proces z oczekującym podglądem. Faza `check` wymaga innego PID, odczytuje wszystkie głosy z kopii i sprawdza odmowę wcześniejszej zgody. Używa wyłącznie danych syntetycznych.

```bash
./gradlew :app:assembleDebug :app:assembleDebugAndroidTest
adb -s "${ANDROID_SERIAL:?}" install -r -t app/build/outputs/apk/debug/app-debug.apk
adb -s "$ANDROID_SERIAL" install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
for phase in prepare check; do
  adb -s "$ANDROID_SERIAL" shell am instrument -w -e dx7Phase "$phase" \
    -e class 'pl.ekim.fm1_flasher.BankTransferUiTest#testRestartDuringPreview' \
    pl.ekim.fm1_flasher.test/android.test.InstrumentationTestRunner
done
```

Sześć oficjalnych paczek i dwanaście dodatkowych zweryfikowano według istniejących sum. Test parytetu wykorzystuje zapisane wektory referencyjne. W tej sesji nie generowano ponownie wzorców z Rust. Instrukcje znajdują się w [procedurze ROM](rom-parity.md).
