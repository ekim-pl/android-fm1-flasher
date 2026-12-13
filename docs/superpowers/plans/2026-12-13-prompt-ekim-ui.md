# Wdróż zaakceptowany design ekiM w całej aplikacji FM-1 Flasher

Pracujesz w repozytorium `ekim-pl/android-fm1-flasher` jako inżynier Kotlin Multiplatform odpowiedzialny za interfejs, integrację i weryfikację. Zaimplementuj wszystkie 12 etapów planu w działającej aplikacji na Androida i iOS. Dostarcz wspólny kod Compose, lokalne zasoby, tłumaczenia, testy, zrzuty działającego interfejsu, debug APK i raport po polsku. Zacznij od inspekcji bieżącego checkoutu i materiałów, następnie przejdź bezpośrednio do implementacji. Samodzielnie rozwiązuj rutynowe problemy techniczne. Kontynuuj do zakończenia wszystkich dostępnych prac.

## 1. Przeczytaj plan i obejrzyj wzorce

Pracuj w istniejącym katalogu roboczym zawierającym poniższe pliki. Ścieżki zapisane w tekście licz od katalogu głównego repozytorium. Przeczytaj cały [plan implementacji](2026-12-13-ekim-ui.md) w `docs/superpowers/plans/2026-12-13-ekim-ui.md`, w tym mapę plików, 50 pól kontrolnych, kryteria odbioru i polecenia. Otwórz wizualnie każdy z czterech zatwierdzonych obrazów w `design/ui-concepts/png/ekim/`.

| Ekran | Jasny | Ciemny |
|---|---|---|
| Biblioteka | [biblioteka-jasny.png](../../../design/ui-concepts/png/ekim/biblioteka-jasny.png) | [biblioteka-ciemny.png](../../../design/ui-concepts/png/ekim/biblioteka-ciemny.png) |
| Przed instalacją | [instalacja-jasny.png](../../../design/ui-concepts/png/ekim/instalacja-jasny.png) | [instalacja-ciemny.png](../../../design/ui-concepts/png/ekim/instalacja-ciemny.png) |

Wersja z podkatalogu `ekim/` jest wzorcem wizualnym. Pomiń wcześniejsze turkusowe propozycje z katalogu nadrzędnego. PNG określają wygląd, plan określa zakres, a bieżące modele, reguły instalacji i rzeczywiste możliwości platform określają dostępność działań. W razie rozbieżności zachowaj prawdziwe dane i właściwe działanie, odnotuj uzasadnioną różnicę w raporcie. Przykładowe nazwy, porty, grafiki paczek i wyniki kontroli wolno odtwarzać w danych testowych.

Sprawdź `git status --short --branch --untracked-files=all`, `git diff`, `git diff --cached` i bieżący HEAD. Punktem odniesienia planu jest `d47b19c`. Pracuj na aktualnym stanie. Plan i grafiki mogą być jeszcze nieśledzone. Zachowaj wszystkie zastane zmiany. Przy brakujących materiałach sprawdź pierwotny katalog roboczy tej sesji, zanim uznasz je za niedostępne. Nie zastępuj wzorców własnymi renderami. Przeczytaj [opis platform](../../../MIGRATION.md), [zasady instalacji](../../firmware-safety.md) i [procedurę DX7](../../dx7-banks.md). Sprawdź aktualne zadania Gradle i sposób uruchamiania testów w `.github/workflows/android-ci.yml`.

## 2. Ustal sposób realizacji

- Najpierw uruchom dostępne kompilacje i testy odniesienia. Zapisz istniejące awarie. Wykonaj zrzuty bieżących ekranów, jeśli środowisko pozwala na uruchomienie aplikacji. Jeśli któryś etap już istnieje, zweryfikuj go i uzupełnij brakujące elementy.
- Pracuj kolejno według planu. Dla każdej zmiany zachowania odtwórz problem lub dopisz test regresji, sprawdź przyczynę awarii, zaimplementuj zmianę i powtórz test. Dla zmian wizualnych porównuj rzeczywiste renderowanie i sprawdzaj obsługę dotyku oraz dostępność.
- Po każdym etapie przejrzyj diff pod kątem utraty funkcji, różnic względem PNG, utraty stanu i powielenia kodu. Usuń wykryte problemy. Zapisuj lokalne, tematyczne commity zgodnie z planem, wybierając wyłącznie powiązane pliki i fragmenty. Uwzględnij plan oraz cztery zatwierdzone PNG w pierwszym przyroście, jeśli są jeszcze nieśledzone. Pozostaw publikację, push i wydania poza zakresem.
- Zaznaczaj w planie wyłącznie potwierdzone kroki. Przy częściowym wyniku pozostaw pole otwarte i dopisz wykonany zakres oraz konkretny brak. Po etapach 3, 7, 11 i 12 przekaż krótkie podsumowanie z dowodami i kontynuuj pracę. Po wznowieniu sesji odczytaj plan, historię commitów i aktualny diff.
- Brak symulatora, macOS, sprzętu lub danych testowych ogranicza tylko zależne próby. Wykonaj pozostałe prace. Rzeczywiste zapisy firmware, ROM, banków i przywracanie danych na fizycznym instrumencie wymagają odrębnej zgody na konkretną próbę. Do automatyzacji użyj testowego backendu i symulowanego transportu.

## 3. Zbuduj jeden interfejs Compose Multiplatform

Wspólny motyw oraz komponenty umieść w `composeApp/src/commonMain`. Prześledź uruchomienie od `ComposeActivity` i `MainViewController` do `FlasherApp`. Zachowaj natywne integracje hostów, istniejące preferencje, modele, repozytoria, analitykę i protokoły. Korzystaj z `AppSnapshot`, `AppBackend`, `AppAction` i `BankAction`. Zdarzenia wysyłaj w odpowiedzi na intencję użytkownika. Rekompozycja, odtworzenie ekranu i zmiana motywu nie mogą powtarzać operacji.

Przenieś do motywu dokładne wartości z sekcji „Wzorzec wizualny” planu. Odtwórz Inter, znak fali i logo ekiM, limonkowe akcje, cyjan i magentę, siatkę za instrumentem, delikatne cienie i obrysy. Użyj prawdziwych komponentów, tekstów, ikon i responsywnych układów. Nie osadzaj makiet jako interfejsu. Status systemowy, zegar i pasek gestów pozostaw systemowi. Stosuj efekty oszczędnie na gęstych ekranach diagnostycznych. Zachowaj sygnalizację ostrzeżeń i błędów niezależną od koloru urządzenia.

Sprawdź materiały wskazane w etapie 1, w tym Inter Variable i OFL w sąsiednim projekcie `ekim-avatar`. Dołącz uprawnione zasoby lokalnie wraz z pochodzeniem i licencjami. Build musi działać po sklonowaniu samego repozytorium aplikacji. Grafiki katalogu pobieraj zgodnie z regułami źródła i cache. W razie braku zdjęcia użyj przewidzianego w planie zastępstwa i odnotuj różnicę.

## 4. Wykonaj wszystkie etapy

1. **Zasoby i typografia.** Sprawdź wagi, polskie znaki, chińskie glify, uruchomienie offline i pakowanie zasobów obu hostów.
2. **Motyw i komponenty.** Wprowadź SYSTEM, LIGHT i DARK od pierwszej klatki po dialogi. Zastosuj wspólne style kart, pól, przycisków, ikon, statusów, wskaźników postępu i stanów wyłączonych. Sprawdź zmianę wyglądu w czasie pracy.
3. **Nawigacja.** Wprowadź nagłówki, dolny panel i nawigację boczną od 600 dp. Zachowaj dostęp do wszystkich tras, Wstecz, linków, powiadomień, cofania usunięcia i aktualizacji. Android ma kolejkę, iOS obsługuje pojedynczy instrument.
4. **Biblioteka.** Odtwórz dwa PNG. Zapewnij stany bez urządzenia, z jednym i z wieloma. Zachowaj przełącznik banków, wyszukiwanie, liczniki, sortowanie, łączone filtry, ulubione, import, aktualizowanie i odświeżanie. Sprawdź puste wyniki, offline, błędy okładek i powrót ze szczegółów.
5. **Szczegóły paczki.** Zachowaj źródło, opis, licencję, hash, wersję lokalną i dostępną oraz stan wycofania. Przy identycznym ID w dwóch źródłach sprawdź właściwy klucz oferty od kliknięcia do przypisania. Skróty na karcie stosują te same blokady co szczegóły.
6. **Urządzenia.** Odróżnij wykrycie, identyfikację, loader, gotowość i odłączenie. Zachowaj aliasy, kolory, wybór pamięci, parowanie i rozpoznawanie portów. Karta FM-1 wymaga właściwego modelu.
7. **Przed instalacją.** Odtwórz dwie referencje na rzeczywistych ścieżkach. Na Androidzie „Dodaj do planu” wysyła wyłącznie `QUEUE_ADD`. W trybie pojedynczym „Przejdź do potwierdzenia” otwiera właściwy dialog. Weryfikuj aktualność celu, sesji, pamięci i paczki przy zatwierdzeniu. Przetestuj zmianę danych przy otwartym dialogu i podwójne dotknięcie.
8. **Zadania.** Zachowaj reguły `FleetPolicy`, tokeny, osobną zgodę SMK, zatrzymanie, ponowne połączenie i historię. Rozróżnij zakończenie transmisji, wynik potwierdzony i brak potwierdzenia.
9. **Banki DX7.** Obejmij bibliotekę, zestawy A–D, edycję głosów, import, eksport, odbiór i wszystkie etapy transferu. Sprawdź restart podczas podglądu oraz utratę ważności zgody.
10. **Ustawienia i dokumenty.** Obejmij formularze źródeł, OAuth, sekrety, wybór kolorów, prywatność, analitykę, historię, licencje i aktualizacje. Sprawdź szkice formularzy, klawiaturę i warianty dystrybucyjne.
11. **Narzędzia.** Obejmij MIDI, mapę pamięci, kopie, przywracanie, ROM, recovery, SMK OPEN i Logger. Zachowaj ograniczenia funkcji eksperymentalnych, tokeny, liczbę potwierdzeń, pełne ostrzeżenia i czytelność adresów.
12. **Odbiór.** Przejdź całą macierz planu. Uruchom testy z normalnych punktów wejścia aplikacji. Zaktualizuj właściwe instrukcje i listę testów CI. Przygotuj raport oraz wyniki wizualne.

**Reguła dla statusów z PNG.** Pobrana kopia, potwierdzona integralność bajtów i zgodność z urządzeniem są trzema odrębnymi informacjami. Porównanie hashy zapisanych w metadanych nie dowodzi sprawdzenia zawartości pliku. Przy braku wiarygodnego wyniku użyj neutralnego komunikatu z planu. Zachowaj `InstallPolicy.block`, ścieżkę `ForceUnknownDialog`, walidację po stronie backendu i aktualne ograniczenia iOS. Pojawienie się ekranu podsumowania nigdy nie rozpoczyna zapisu.

## 5. Sprawdź jakość i dostarcz wynik

Po etapie 7 zestaw rzeczywiste zrzuty Compose z czterema wzorcami. Użyj testowego stanu z porównywalnymi danymi, PL, skali tekstu 100% i szerokości 440 dp, jeśli dostępna. Wyrównaj obszar treści i skalę. Porównaj tytuły, instrument, odstępy, filtry, okładki, przyciski, kolory, cienie i nawigację. Stosuj tolerancję z planu tylko dla referencyjnego rozmiaru. Popraw wspólne komponenty i powtórz porównanie przed dalszym wdrażaniem. Zrzuty umieść oddzielnie od referencji. Dla braku docelowego środowiska opisz dokładnie użyty zamiennik i otwarte kryteria.

Sprawdź PL, EN i zh-Hans, oba motywy oraz przełączenie systemowe, wskazane szerokości od 320 do 840 dp, poziom, tekst do 200%, cele dotykowe minimum 48 dp, kontrast, TalkBack i VoiceOver. Zweryfikuj starsze dane użytkownika, start offline, odtworzenie procesu i powrót z tła. Porównaj płynność listy i loggera z punktem odniesienia.

Użyj poleceń z planu i aktualnej konfiguracji projektu. Po zmianie XML uruchom `python3 tools/sync-resources.py`. Podstawowa kontrola końcowa obejmuje poniższe kroki.

```bash
python3 tools/sync-resources.py --check
./gradlew :shared:jvmTest :app:testDebugUnitTest :app:lintDebug
./gradlew :app:assembleDebug :app:assembleDebugAndroidTest :composeApp:compileIosMainKotlinMetadata
./gradlew -Pfm1Analytics=true -Pfm1AnalyticsEnvironment=test :app:compileDebugKotlin :app:lintDebug
git diff --check
git diff --cached --check
```

Na Androidzie API 34 i 36 uruchom klasy instrumentacyjne osobno według procedury projektu. Uwzględnij nowy `InstallReviewUiTest` oraz oba testy UI banków. Sprawdź wynik i dodatnią liczbę testów każdej klasy. Na dostępnym macOS uruchom `:shared:iosSimulatorArm64Test`, wygeneruj projekt Xcode i zbuduj oraz uruchom `FM1Flasher` na symulatorze arm64. Raportuj oddzielnie metadane Kotlin, natywny build, działanie UI i próby fizyczne.

Na zakończenie zapisz `docs/ekim-ui-verification.md`. Dla każdego z 12 etapów podaj stan, dowód, odstępstwa i otwarte próby. Dołącz ścieżki do czterech aktualnych PNG, zestawienia z wzorcami oraz debug APK, wyniki testów z liczbami i krótką instrukcję odtworzenia. Sprawdź cały diff względem początkowego HEAD, w tym nowe pliki i lokalne commity. W odpowiedzi po polsku podsumuj wdrożone funkcje, wskaż artefakty i nazwij pozostałe ograniczenia. Kryterium ukończenia jest działający, zweryfikowany interfejs w całej aplikacji. Każdą niewykonaną próbę pozostaw jawnie otwartą.
