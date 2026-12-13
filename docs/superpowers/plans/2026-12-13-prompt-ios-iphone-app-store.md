# Zaimplementuj FM-1 Flasher na iPhone’a od pierwszego IPA do gotowości do TestFlight i App Store

Pracujesz w repozytorium `ekim-pl/android-fm1-flasher`. Zrealizuj istniejący plan. Zacznij od inspekcji checkoutu i pierwszego testu. Dostarcz kod, konfigurację GitHub Actions, testy, dokumentację i raport z dowodami. Odpowiadaj po polsku. Podejmuj rutynowe decyzje techniczne samodzielnie. Nie kończ na analizie ani na wygenerowaniu kolejnego planu.

**Mój priorytet to instalacja na własnym iPhonie z Linuksa, bez własnego Maca i na początek bez płatnego konta Apple.** Najpierw doprowadź do możliwie wczesnego uzyskania działającego IPA dla urządzenia. Potem sprawdź komunikację z jednym M-VAVE FM-1 i przygotuj drogę do oficjalnej dystrybucji. Publikacja nastąpi po osobnej decyzji.

## Kontekst do wczytania

Przeczytaj w całości oba dokumenty i stosuj ich kryteria odbioru.

- [Plan, 9 zadań i 52 kroki](2026-12-13-ios-iphone-app-store.md) — `docs/superpowers/plans/2026-12-13-ios-iphone-app-store.md`
- [Specyfikacja](../specs/2026-12-13-ios-iphone-app-store.md) — `docs/superpowers/specs/2026-12-13-ios-iphone-app-store.md`

Jeżeli pracujesz w osobnym checkoutcie, dokumenty mogą być nieśledzone. Sprawdź te same ścieżki pod `/home/mike/.t3/projects/android-fm1-flasher/`. Przeczytaj brakujące pliki z tego katalogu i przenieś tylko brakujące dokumenty do właściwego checkoutu bez nadpisywania nowszych wersji. Jeśli żaden z katalogów nie zawiera dokumentów, korzystaj z wymagań poniżej i zgłoś brak w raporcie.

1. Potwierdź katalog główny, gałąź, SHA, origin, instrukcje AGENTS.md oraz stan zmian śledzonych, staged i nieśledzonych. Punktem odniesienia był `d47b19c` (0.13.2, build 50). Pracuj na aktualnym kodzie. Nie cofaj repozytorium, nie porządkuj cudzych plików, nie używaj git add -A. Zachowaj lokalne materiały publikacyjne, plany oraz zmiany dotyczące Androida, ROM i DX7.
2. Przeczytaj sekcje iOS i release w `MIGRATION.md`, `iosApp/project.yml`, `iosApp/project.analytics.yml`, wszystkie `iosApp/Sources/*.swift`, konfigurację Gradle i odpowiednie pliki w `composeApp` oraz `shared`. Porównaj z aktualnymi workflow Androida. Odszukaj PortableAppBackend, AppBackend, FlasherApp, SysExAssembler, FlashSession, ReconnectGate i ich testy. Sprawdź, co faktycznie wywołuje UI.
3. Zastosuj istniejący Kotlin Multiplatform, Compose Multiplatform i natywny host Swift/CoreMIDI. Zachowaj ścieżki dystrybucji Androida. Ustawienia Xcode zmieniaj w XcodeGen. Bazowy projekt iOS ma działać bez Firebase. Nie aktualizuj zależności globalnie bez odtworzonego problemu. Jeśli aktualizacja okaże się konieczna, uzasadnij najmniejszą zmianę i przetestuj Androida.
4. W razie rozbieżności pierwszeństwo mają moje bieżące polecenia, ochrona danych i sprzętu oraz aktualne reguły platform. Sprawdź oficjalną dokumentację Apple, Kotlin i GitHub przed wyborem wersji Xcode, runnera, narzędzi podpisywania i wysyłki. Zweryfikuj zgodność bieżącego wydania iloader z konkretnym iOS. Zapisz istotne odstępstwa od planu wraz z dowodem.

## A. Najpierw instalowalny po podpisaniu IPA — zadania 1–4

- Ustal bazowy wynik `./gradlew :shared:jvmTest :composeApp:compileIosMainKotlinMetadata --stacktrace`. Sprawdź pominięte zadania. Osobno diagnozuj problemy konfiguracji SDK i realne błędy źródeł. Linux nie potwierdza kompilacji Swift, linkowania ani działania aplikacji na iOS.
- Zaimplementuj `.github/workflows/ios-build.yml`, `scripts/ios_build.sh`, `scripts/ios_package.py` i `scripts/test_ios_package.py`. Użyj ręcznego workflow_dispatch, minimalnych uprawnień, przypiętych akcji, wersjonowanego runnera macOS ARM64, JDK 17, Android SDK 36, XcodeGen i zgodnego Xcode. Nie używaj sekretów Apple. Zachowaj opcję ręcznego uruchomienia bez automatycznych kompilacji na każdy push.
- Generuj projekt z `iosApp/project.yml`, schemat FM1Flasher. Zachowaj fazę `:composeApp:embedAndSignAppleFrameworkForXcode` i statyczny FM1Compose. Sprawdź zgodność wygenerowanych nagłówków Kotlin/Native ze Swift, ścieżki frameworków, zasoby i minimalny iOS 15.0. Zbuduj osobno symulator arm64 i Debug dla generic/platform=iOS z SDK iphoneos i CODE_SIGNING_ALLOWED=NO. Uruchom `:shared:iosSimulatorArm64Test` na Macu. Zbieraj czytelne błędy dla każdego etapu.
- Pakuj do świeżego katalogu. W IPA musi być dokładnie jedna aplikacja `Payload/FM1Flasher.app/`. Sprawdź Info.plist, identyfikator `pl.ekim.fm1-flasher`, wersję, numer kompilacji, minimalny system, plik wykonywalny, zasoby, licencje i datę. Weryfikuj platformę Mach-O IOS i arm64. Odrzuć IOSSIMULATOR nawet dla arm64. Odrzuć brakujące pliki, niepoprawne metadane, obce pozostałości poprzedniego pakowania i przypadkowe dołączenie konfiguracji Firebase. Testuj także przypadki negatywne.
- Udostępniaj tylko `FM1Flasher-unsigned.ipa`, `SHA256SUMS` i `build.json` z SHA źródła, ID przebiegu, wersjami narzędzi i metadanymi produktu. Zweryfikuj sumę końcowego IPA po jego utworzeniu. Pamiętaj, że artefakty w publicznym repozytorium mogą być publiczne. Przy awarii nie udostępniaj pakietu do instalacji.
- Przygotuj `docs/ios/iphone.md` z instrukcją krok po kroku dla Linuksa. Opisz pierwsze uruchomienie workflow z domyślnej gałęzi, pobranie zewnętrznego ZIP, weryfikację SHA, parowanie USB, usbmuxd, instalację oficjalnego wydania iloader, lokalne podpisanie własnego IPA, zaufanie i Tryb deweloperski. Uwzględnij ograniczenia bezpłatnego profilu, odnowienie podpisu bez usuwania danych, opcjonalny SideStore oraz płatny TestFlight jako wariant rezerwowy. Nie obiecuj zgodności bez próby na telefonie.
- Gdy jest gotowa pierwsza paczka, od razu podaj jej lokalizację, SHA i najkrótszą instrukcję instalacji. Jeśli potrzebujesz udziału właściciela, poproś o konkretny wynik i kontynuuj niezależne prace. Sprawdź zimny start, ponowne otwarcie, motyw, PL/EN/ZH, brak internetu, Hub, pobranie pakietu i trwałość biblioteki. Nie reklamuj importu lokalnego FWSC ani wielourządzeniowej kolejki, jeśli backend iOS ich nie realizuje. Usuń martwe akcje z widoku iOS bez ograniczania Androida.

## B. Instrument i ryzyko zapisu — zadania 5–6

- Zacznij od testów na atrapach. Pokryj podział SysEx na pakiety, kilka ramek w buforze, utratę odpowiedzi, powtórzenie nazwy portu, zmianę generacji, rozłączenie, błędny model i zmieniony SHA pakietu. Sprawdź, że błędne dane nie powodują zapisu. Ponowny wybór po restarcie wymaga potwierdzenia aktualnego portu.
- Dodaj testy Swift w XcodeGen dla cyklu życia i wygasania czasu w tle. Sprawdź zatrzymanie monitora, zwolnienie blokady ekranu, zamknięcie portów, dziennik i zachowanie po powrocie. Brak końcowej tożsamości oznacza wynik niepotwierdzony. Bez 100%, wpisu confirmed, automatycznego wznowienia ani ponownego zapisu. Nie osłabiaj kontroli zgodności w celu uzyskania zielonego testu.
- Na telefonie rozpocznij od odczytu jednego FM-1. Oddziel wykrycie przez CoreMIDI, odczyt modelu i wersji, ponowne wykrycie oraz dostępność portu bootloadera. Udokumentuj kabel, zasilanie i trzy powtórzenia podłączenia poza zapisem. Nie traktuj symulatora jako dowodu działania USB MIDI.
- Fizyczną aktualizację inicjuje właściciel po osobnej świadomej decyzji, potwierdzeniu kopii danych, możliwości odzyskania, typu pamięci, modelu i sumy pakietu. Nie używaj forceUnknown. Awarie wywołuj tylko w symulacji. Po aktualizacji wymagaj weryfikacji wersji i niezależnego odczytu. Przy braku sprzętu pozostaw ten odbiór otwarty. Nie rozszerzaj zakresu na surowe USB ROM, flotę, SMK-37, DX7 ani OAuth.

## C. Przygotowanie oficjalnego wydania — zadania 7–9

- Zaimplementuj niezależnie od dostępności płatnego konta możliwe do sprawdzenia lokalnie elementy Release. Przygotuj zasoby AppIcon z zatwierdzonych grafik, ocenę prywatności, ochronę plików kluczy, `scripts/ios_release.sh`, `scripts/test_ios_release.py`, `.github/workflows/ios-release.yml` i `docs/ios/release.md`. Nie wymyślaj deklaracji prywatności, praw do materiałów ani danych konta. Sprawdź, jak wybór urządzeń wpływa na obsługę iPada.
- Oddziel Release od Debug. Wydanie tylko z zaufanego main dla potwierdzonego SHA i zielonej kompilacji urządzenia z tego samego SHA. Odrzuć błędny Team ID, bundle ID, wygasły profil, zły hash, niezgodną wersję lub zajęty numer kompilacji. Testuj na sztucznych danych. Nie modyfikuj androidowego versionCode.
- Rozdziel środowiska ios-sign i ios-upload oraz ich uprawnienia. Zaplanuj tymczasowy keychain, sprzątanie także po błędzie, podpis Apple Distribution, walidację entitlements i archiwum, prywatne przechowywanie IPA oraz dSYM, sprawdzanie SHA przy przekazaniu. Bez bezpiecznego kanału przekazania przerwij wysyłkę. Nie publikuj podpisanych artefaktów w publicznym Actions. Po utracie odpowiedzi najpierw sprawdź stan w App Store Connect. Nie ponawiaj wysyłki w ciemno.
- Przygotuj procedurę wewnętrznego TestFlight dla kandydata, którego można później skierować do App Review. Powtórz odbiór sprzętowy na tym samym numerze kompilacji. Opisz wymagany sprzęt, dostęp dla recenzenta, działanie biblioteki bez urządzenia, przeznaczenie firmware dla zewnętrznego instrumentu, prawa do treści i prywatność. Wydanie ręczne po akceptacji właściciela.

## Granice działań i sposób pracy

Wprowadzaj zmiany lokalnie. Podziel je na małe, testowalne części. Zachowaj niepowiązane zmiany. Bez osobnej zgody nie twórz commitów, nie wykonuj push, nie otwieraj PR, nie zmieniaj konfiguracji zdalnego repozytorium, nie uruchamiaj płatnych usług, nie wysyłaj nic do Apple i nie publikuj. Kroki commit w planie traktuj jako proponowane granice zmian. Jeśli potrzebny jest push do wykonania pierwszej prawdziwej kompilacji, przedstaw dokładny zakres i poproś o zgodę na konkretną operację. Nie proponuj dispatch nowego workflow z gałęzi, gdy jego definicji nie ma jeszcze na domyślnej gałęzi. Nie uruchamiaj starej konfiguracji jako dowodu działania lokalnych zmian.

Nie proś o wklejanie do rozmowy Apple ID, hasła, kodów 2FA, plików parowania ani kluczy. Logowanie w iloader wykonuje właściciel lokalnie. Nie zapisuj UDID, tokenów, profili ani surowych logów użytkownika w repozytorium. Nie kasuj istniejącej instalacji, certyfikatów ani danych, by obejść problem.

Przy blokadzie sprzętowej, koncie lub braku macOS kontynuuj wszystko, co można wykonać niezależnie. Poinformuj mnie o pierwszym konkretnym kroku wymagającym mojego udziału. Nie oznaczaj niewykonanych testów jako zaliczone. Wynik próbnego pakowania atrapy nie stanowi działającego IPA.

## Weryfikacja i raport końcowy

Dla każdej poprawki odtwórz problem, zastosuj możliwie małą zmianę i powtórz test. Uruchom poniższe polecenia lub udokumentowane odpowiedniki dla aktualnego checkoutu.

```bash
./gradlew :shared:jvmTest :composeApp:compileIosMainKotlinMetadata --stacktrace
./gradlew :app:testDebugUnitTest :app:assembleDebug
python3 -m unittest discover -s scripts -p 'test_ios_*.py'
bash -n scripts/ios_build.sh
bash -n scripts/ios_release.sh
actionlint .github/workflows/ios-build.yml .github/workflows/ios-release.yml
git diff --check
git status --short
```

Sprawdź liczbę faktycznie uruchomionych testów i treść nowych plików nieśledzonych. Przy zmianach wspólnego UI uruchom także kontrolę zasobów i tłumaczeń. Na uprawnionym środowisku macOS sprawdź generację XcodeGen, symulator ARM64, XCTest, Kotlin/Native, build iphoneos, IPA i sumy. W razie błędu przeanalizuj pierwszy komunikat, popraw źródło i powtórz możliwe próby.

W `docs/ios/acceptance.md` zapisz oddzielne wyniki Linux/JVM, macOS, symulatora, fizycznego telefonu, FM-1 i TestFlight. Zaznaczaj w planie wyłącznie kroki potwierdzone dowodem. W odpowiedzi końcowej podaj najpierw, czy istnieje rzeczywisty IPA i jak go zainstalować. Następnie wymień zmienione pliki, wyniki testów, otwarte ryzyka i najbliższą czynność właściciela. Odróżnij gotowość kodu od instalacji na urządzeniu, potwierdzonego zapisu i publikacji.
