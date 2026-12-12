# Zaimplementuj zarządzanie bankami DX7 w Android FM-1 Flasher

Pracujesz w repozytorium `ekim-pl/android-fm1-flasher`. Zrealizuj wszystkie siedem etapów poniższych dokumentów w istniejącej aplikacji. Dostarcz działający kod, testy, skrypty, tłumaczenia, dokumentację i raport. Zacznij od sprawdzenia checkoutu i pierwszego testu regresji. Kontynuuj przez kolejne etapy bez oczekiwania na akceptację rutynowych decyzji technicznych.

- [Plan wdrożenia i lista 35 kroków](2026-12-12-banki-dx7.md) — `docs/superpowers/plans/2026-12-12-banki-dx7.md`
- [Specyfikacja, źródła i pięć przypiętych SHA-256](../specs/2026-12-12-banki-dx7.md) — `docs/superpowers/specs/2026-12-12-banki-dx7.md`

Przeczytaj oba dokumenty w całości. Plan określa kolejność, interfejsy i testy. Specyfikacja opisuje zachowanie widoczne dla użytkownika. Jeśli checkout zawiera już część funkcji, sprawdź je testami i uzupełnij braki. Stan odniesienia to `2cde1eed726fd190b8e51d94958fd5040ded265d` z lokalnymi zmianami ROM. Sprawdź `git status`, diff i pliki nieśledzone. Zachowaj istniejące zmiany, także w plikach wspólnych. Nie cofaj repozytorium do wersji odniesienia. Oddzielaj zmiany DX7 od cudzej pracy. Nie publikuj wydania ani nie wysyłaj zmian do zdalnego repozytorium.

## Wynik dla użytkownika

Użytkownik bez instrumentu może pobrać lub zaimportować bank, znaleźć brzmienie, ułożyć zestaw A–D, zamknąć aplikację i ponownie otworzyć zestaw offline. Może wyeksportować go z telefonu i zaimportować na innej instalacji. Z jednym zgodnym FM-1 może wykonać kopię czterech banków, porównać zmiany, zatwierdzić konkretny plan w telefonie i sprawdzić wynik każdego transferu. Ma też bezpośrednią akcję **Przywróć fabryczne brzmienia** dla jednego banku lub całego odzyskanego zestawu.

Zachowaj istniejący styl Compose oraz ścieżki instalacji MIDI/OTA i ROM, Recovery V15, bootloadera, kolejki, kopii, restore i SMK OPEN. Obsługa banków nie może uruchamiać aktualizacji firmware’u, przełączać do ROM, zapisywać sektorów ani wymuszać restartu.

## Kolejność prac

1. **Kodek i dane odniesienia.** Najpierw odtwórz odrzucenie prawidłowej ramki przez `SysExAssembler` na bajcie 1025. Zachowaj tę regresję do etapu 4. Dodaj wspólny kodek 32 × 128 bajtów. Przyjmuj dokładnie jedną ramkę SYX o długości 4104 bajtów z poprawnym nagłówkiem, kanałem, danymi siedmiobitowymi, sumą Yamaha i F7. Zachowaj oryginalne bajty nazw. Import BIN wymaga jawnego wyboru DX7 packed i 16 384 bajtów. Rozdziel go od pełnych kopii ROM. W OPEN zachowaj kanał 0 i obecne reguły archiwum. Pobierz pięć wejść z [KingParamount](https://github.com/KingParamount/fm1-factory-presets/tree/04b34cabd69745cf3a549af588619108e2866c0d/banks). Potwierdź przypięte sumy i odtwórz z BIN cztery identyczne SYX. Przy rozbieżności pokaż obie sumy i zatrzymaj użycie danego artefaktu. Do APK i Git dodaj tylko manifest, pochodzenie, informacje licencyjne i testy syntetyczne. Pliki brzmień pobieraj na żądanie.
2. **Biblioteka i trwałość.** Wykorzystaj mechanizmy źródeł HTTPS, pracy offline i atomowego zapisu. Wydziel typy banków i zestawów. Rozróżniaj identyfikator wpisu, hash pliku i hash 4096 bajtów brzmień. Przypnij wersje w zestawie. Dwa identyczne banki mogą zajmować różne pozycje. Wycofanie źródła, aktualizacja lub czyszczenie pobrań mają zachować kopie, importy i używane wersje.
3. **Rzeczywisty ekran wejściowy.** W `ComposeActivity` i istniejącej Bibliotece dodaj przełącznik **Firmware | Banki DX7**, niezależne filtry, Katalog, Ulubione, Pobrane i Moje kopie. Pokaż 32 pozycje, wyszukiwanie również po nazwie presetu, źródło, wersję i zgodność. Dodaj skrót w sekcji MIDI instrumentu. Obsłuż SAF, SYX, packed BIN i ZIP zestawu według specyfikacji. Zakończ ten etap działającym przepływem offline. Sprawdź go po utracie dostępu do pliku źródłowego i restarcie procesu.
4. **Odbiór i kopia.** Dodaj osobny profil odbiornika DX7 z limitem 4104 bajtów łącznie z F0 i F7. Zachowaj dotychczasowe limity pozostałych sesji. Sprawdź fragmentację, komunikaty czasu rzeczywistego, kilka ramek w buforze, uszkodzenia i powrót parsera do poprawnej pracy. Poprowadź użytkownika przez ręczny Bank Export na V016. Przed pierwszą wysyłką w sesji wymagaj świeżej kopii A–D zapisanej trwale i ponownie odczytanej. Wyjaśnij, że banki zawierają zapisane brzmienia DX7. Pozostałe ustawienia, FX i sekwencje wymagają odrębnej kopii.
5. **Podgląd, wysyłka i kontrola.** Obsłuż eksperymentalnie jeden FM-1 z fabrycznym V016 przez USB MIDI. Połącz jednorazową zgodę z urządzeniem, generacją portu, kopią, kolejnością, przypisaniami i hashami. Pokaż zmienione pozycje oraz pełny zakres zastępowanego banku. Ostrzeż, że reset przywraca ostatni import. Pomiń identyczne banki. Przy zerze zmian nie wysyłaj ramek brzmień. Wyklucz równoległy dostęp monitora, kolejki i innych operacji. Po każdym banku czekaj na wybór na panelu i nowy eksport kontrolny. Zastosuj reguły poniżej.
6. **Testy, automatyzacja i dokumentacja.** Przygotuj narzędzia porównujące pliki i wskazujące różnice w pozycjach 01–32. Dodaj instrukcje i tłumaczenia PL, EN oraz zh-Hans. Oddziel dowody z symulacji od odbioru sprzętowego. Brak sprzętu lub zgody pozostawia otwarty odbiór fizyczny. Dokończ wszystkie niezależne prace, w tym etap 7, bez włączania niesprawdzonego transferu domyślnie.
7. **Edycja i źródła społecznościowe.** W osobnych zmianach dodaj kopiowanie całych głosów między pozycjami, cofanie, zapis jako nowy bank oraz zewnętrzne, wersjonowane manifesty JSON. Przetestuj zachowanie 31 pozostałych głosów i nową sumę. Zabezpiecz pobieranie przed podmianą treści, przekierowaniem poza dozwolony zakres i ujawnieniem poświadczeń. Dodawanie źródła ani jego synchronizacja nie mogą wysłać danych na instrument.

## Reguły, od których zależy wiarygodność wyniku

- Według [M-VAVE, V016, punkty 40–42](https://forum.m-vave.com/topic/23) cel wybiera operator na instrumencie. Litera w telefonie jest planowanym przypisaniem. Standardowy SYX nie potwierdza fizycznej litery. Nie rekonstruuj nieudokumentowanych poleceń producenta i nie obiecuj bezobsługowego zapisu A–D.
- Rozdziel stany **Wysłano**, **Operator potwierdził wybór**, **Dane eksportu zgodne**, **Rozbieżność** i **Brak weryfikacji**. Porównuj 4096 bajtów z nowego eksportu, wyklucz poprzednią odpowiedź i lokalne echo. Sukces wywołania MIDI nie dowodzi zapisu. Jeśli nie można odróżnić echa od eksportu, pozostaw wynik niezweryfikowany.
- Po odłączeniu, podmianie źródła, zmianie urządzenia lub odtworzeniu procesu unieważnij zgodę. Po błędzie lub anulowaniu zatrzymaj serię, zachowaj kopię i pokaż wykonane kroki. Bez automatycznego ponowienia, wznowienia ani cofania. Przywracanie z kopii wymaga nowego planu.
- Nie zakładaj zgodności MiniFM, SMK, V015 ani firmware’ów społecznościowych na podstawie samej nazwy USB. Pozostaw dostępną bibliotekę plików. Nie zapisuj prywatnych banków, nazw użytkownika ani identyfikatorów instrumentu w repozytorium, logach diagnostycznych ani telemetrii.

## Weryfikacja i warunek zakończenia

Pracuj etapami. Zacznij od testu wykazującego brak zachowania, wykonaj minimalną zmianę, powtórz test i sprawdź regresje. Zaznaczaj w planie wyłącznie kroki potwierdzone dowodem. Każdy etap ma być możliwy do oceny oddzielnie. Zachowaj dotychczasowe sześć oficjalnych paczek i macierz 18 firmware’ów. Przygotuj wejścia zgodnie z [procedurą ROM](../../rom-parity.md), a następnie uruchom co najmniej poniższe polecenia lub ich odpowiedniki z bieżącego checkoutu.

```bash
python3 scripts/dx7_fixtures.py
./gradlew :shared:jvmTest :app:testDebugUnitTest :app:firmwareIntegrationTest :app:romParityTest
./gradlew :app:lintDebug :app:assembleDebug
python3 -m unittest discover -s automations
python3 tools/sync-resources.py --check
python3 scripts/release_fixtures.py verify
python3 scripts/release_fixtures.py verify-integration
git diff --check
```

Na odizolowanym emulatorze uruchom `./gradlew :app:connectedDebugAndroidTest` z symulowanym transportem. Sprawdź prawdziwą nawigację, awarię po B bez wysłania C i D, podwójne zatwierdzenie, błędny bank, przerwanie procesu, brak miejsca, uszkodzony ZIP i ponowny import wyeksportowanego zestawu. Nie polegaj na istnieniu poprzednich AVD. Filtr emulatora ROM nie przekazuje MIDI.

**Ten prompt nie upoważnia do zmiany fizycznego instrumentu.** Przed próbą zapisu przedstaw operatorowi urządzenie, wersję, banki, ryzyko, lokalizację sprawdzonej kopii oraz plan powrotu. Uzyskaj wyraźną zgodę na konkretną próbę. Wykonaj procedurę sprzętową z etapu 6 tylko w uzgodnionym zakresie. Potwierdzenie operatora w rozmowie nie zastępuje testu ekranu zatwierdzenia w aplikacji.

Na końcu podaj po polsku stan każdego etapu, ścieżkę do zbudowanego APK, wyniki i liczby testów, dowody z urządzenia, otwarte kryteria oraz krótką instrukcję odtworzenia. Wymień odstępstwa od planu i ich przyczyny. Nie oznaczaj pominiętych testów jako zaliczonych. Nie kończ na samym szkielecie, makiecie lub kolejnym planie.
