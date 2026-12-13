# FM-1 Flasher na iPhonie 15 z Linuksa

Ta ścieżka używa macOS w GitHub Actions i lokalnego podpisu bez płatnego członkostwa. Kompilacja i testy na symulatorze przeszły. [Testy na fizycznym iPhonie i FM-1](acceptance.md) pozostają do wykonania. Na początek odłącz instrument.

## 1. Uzyskaj paczkę dla urządzenia

Z [wydań Nightly](https://github.com/ekim-pl/android-fm1-flasher/releases) wybierz wersję zawierającą niepodpisane IPA dla iPhone’a. Pobierz z tego samego wydania plik `.ipa`, towarzyszący mu `.ipa.sha256` oraz `ios-build.json` do osobnego katalogu. W tym katalogu wykonaj poniższe polecenia.

```bash
sha256sum -c *.ipa.sha256 && unzip -tq *.ipa || exit 1
cat ios-build.json
```

Porównaj wersję i sumę z manifestem. Po poprawnej weryfikacji przejdź do punktu 2. Plik `SHA256SUMS` w wydaniu Nightly dotyczy Androida.

### Opcjonalna kompilacja z GitHub Actions
GitHub [wymaga definicji na domyślnej gałęzi](https://docs.github.com/en/actions/how-tos/manage-workflow-runs/manually-run-a-workflow). Sprawdź dostępne minuty i koszty przed startem. W Actions wybierz **FM-1 iOS → Run workflow**, wybierz sprawdzoną gałąź i porównaj pełny SHA przebiegu z oczekiwanym. Nie używaj starego przebiegu ani aplikacji z symulatora.

Po sukcesie pobierz z sekcji Artifacts zewnętrzny ZIP `fm1-ios-<SHA>-<run_attempt>`. Retencja wynosi 7 dni. W publicznym repozytorium paczka może być publiczna. Wskaż pobrany plik i wykonaj w Bash poniższe polecenia.

```bash
read -r -p "Ścieżka do ZIP z Actions: " zip
out=$(mktemp -d)
unzip "$zip" -d "$out" && cd "$out" || exit 1
ls -la
cat build.json
sha256sum -c SHA256SUMS && unzip -tq FM1Flasher-unsigned.ipa || exit 1
unzip -l FM1Flasher-unsigned.ipa | head -20
```

Oczekuj trzech plików, wyniku OK i jednego katalogu aplikacji `Payload/FM1Flasher.app/`. Porównaj SHA-256 z podsumowaniem Actions oraz SHA źródła, ID przebiegu, numer próby, wersję, build i platformę IOS arm64 z manifestem. Zostaw IPA w całości. W razie różnic przerwij.

## 2. Przygotuj Linux i USB

1. Sprawdź **Ustawienia → Ogólne → To urządzenie → Wersja iOS**. Zapisz lokalnie dokładny numer. „Najnowszy” zmienia się w czasie. [Apple publikuje wersje systemu](https://support.apple.com/en-us/100100). Minimum aplikacji to projektowo iOS 15.0. [iloader 2.4.3](https://github.com/nab138/iloader/releases/tag/v2.4.3) zawiera poprawkę logowania. Opis wydania nie potwierdza wszystkich wersji iOS. Odnotowano m.in. [problemy z profilem](https://github.com/nab138/iloader/issues/583). Zgodność potwierdzi dopiero próba na telefonie.
2. Na Ubuntu lub Debianie sprawdź `uname -m`. Dla x86_64 wybierz amd64, dla aarch64 arm64. Zainstaluj brakujące narzędzia przez `sudo apt install usbmuxd libimobiledevice-utils`. Podłącz odblokowanego iPhone’a 15 kablem USB-C do transmisji danych. Potwierdź zaufanie do własnego komputera na telefonie. Wykonaj `idevicepair validate`. Jeśli nie jest sparowany, wykonaj `idevicepair pair`, potwierdź na telefonie i ponów walidację. Oczekuj SUCCESS. Nie udostępniaj wyniku z identyfikatorem. Przy braku urządzenia sprawdź kabel, port, uprawnienia i `systemctl status usbmuxd`. Usługa może startować po podłączeniu.
3. Pobierz pakiet wyłącznie z [oficjalnego wydania](https://github.com/nab138/iloader/releases/latest). Dla Ubuntu x86_64 i sprawdzonej wersji 2.4.3 wykonaj w katalogu pobranego pliku następujące polecenia. Przy innej wersji lub architekturze użyj właściwego pliku i jego własnej sumy z GitHub.

```bash
echo 'a743fc8d2a18bac0ed2563578f15ae64350db763d919e638958d949e9a0f434c  iloader-linux-amd64.deb' | sha256sum -c - &&
sudo apt install ./iloader-linux-amd64.deb
```

## 3. Podpisz i uruchom

- iloader to program zewnętrzny. Uruchom go jako zwykły użytkownik, wybierz swój telefon i zaloguj się lokalnie, jeśli akceptujesz użycie konta Apple w tym narzędziu. Rozważ osobne konto testowe. Samodzielnie zatwierdź 2FA. Nie wysyłaj danych konta, pliku parowania ani profilu do czatu, CI czy serwisów podpisujących.
- Wybierz instalację własnego IPA, wskaż zweryfikowany plik **.ipa**, sprawdź urządzenie i pozwól na podpisanie oraz instalację. Zachowaj lokalnie faktyczny identyfikator po podpisie i datę wygaśnięcia. Przy prośbie o usunięcie cudzej aplikacji lub unieważnienie certyfikatu zatrzymaj próbę.
- W razie potrzeby zatwierdź własnego dewelopera w **Ustawienia → Ogólne → VPN i zarządzanie urządzeniem**. Od iOS 16 sprawdź **Prywatność i ochrona → Tryb deweloperski**, wykonaj wymagany restart i potwierdzenie. Odłącz telefon od komputera. Gdy instalator zgłasza błąd, rozróżnij parowanie, logowanie, limit, podpis i zaufanie. Jeśli aplikacja zamyka się już po starcie, zachowaj prywatnie diagnostykę awarii dla tej kompilacji.
- [Bezpłatne konto](https://developer.apple.com/help/account/basics/about-your-developer-account/) ma limit 3 aplikacji na urządzenie, 3 urządzeń i 10 App ID. Profil wygasa po 7 dniach. Przed upływem terminu ponownie podpisz i zainstaluj na istniejącej kopii z tym samym kontem i wynikowym ID. Sprawdź zachowanie danych. Jeśli konieczne byłoby usunięcie aplikacji, zatrzymaj się. Program prosi o wyłączenie katalogu z kopii systemowej. Zmiana podpisu lub ID może odseparować bibliotekę. Nie zakładaj migracji do TestFlight.
- Opcjonalny [SideStore](https://docs.sidestore.io/docs/installation/prerequisites.html) oceń dopiero po pierwszym uruchomieniu, uwzględniając limit aplikacji i ochronę parowania. Jeśli instalacja lub użycie konta w zewnętrznym narzędziu odpada, wariantem rezerwowym jest [wewnętrzny TestFlight](release.md) po przystąpieniu do płatnego programu.

## 4. Odbiór bez instrumentu

1. Uruchom aplikację online. Sprawdź wersję i datę, nawigację między urządzeniami, biblioteką i zadaniami, obrót, krawędzie ekranu, motyw, PL/EN/ZH i licencje.
2. W ustawieniach źródeł sprawdź domyślnie aktywne Awesome FM-1, Awesome M-VAVE, Awesome The Firmware Hub i Awesome Mutant. Bezpośredni Mutant Cloud, Awesome Unstable, M-VAVE Open i The Firmware Hub są początkowo wyłączone. Bezpośredni Hub ogranicza próby odświeżania do jednej na dobę, także po błędzie. Możesz dodać publiczny katalog HTTPS w formacie JSON, repozytorium wydań GitHub lub bezpośredni adres FWSC. W tej wersji nie ma logowania do źródeł ani harmonogramu w tle.
3. Sprawdź pełnoekranowe szczegóły pakietu, powrót do tej samej pozycji i zmianę kolejności źródeł po restarcie. Pobierz pakiet FM-1, dodaj go do ulubionych i sprawdź filtry źródła oraz modelu. W bibliotece otwórz lokalny FWSC z aplikacji Pliki. Porównaj SHA-256. Nazwa pliku nie potwierdza typu pamięci. Przy nieznanej zgodności instalacja pozostaje zablokowana. Sprawdź usunięcie pojedynczego pakietu i cofnięcie tej operacji w bieżącej sesji.
4. Włącz tryb offline, wyłącz sieć, zamknij aplikację i ponownie uruchom. Sprawdź lokalne pakiety, ulubione, motyw i dostępność interfejsu bez MIDI. Powtórz po odnowieniu podpisu.
5. W bibliotece DX7 sprawdź import banku SYX, zestawu BIN i archiwum ZIP. Zapisz bank SYX i zestaw ZIP przez arkusz udostępniania, następnie otwórz je ponownie. Sprawdź także anulowanie wyboru pliku.

## 5. Jeden FM-1

Przy stabilnym zasilaniu połącz instrument przewodem danych, w razie potrzeby przez zasilany koncentrator. Zanotuj przewód i zasilanie. Odśwież porty, wybierz urządzenie i odczytaj model oraz wersję. Porównaj z niezależnym odczytem. **Wyłącznie poza zapisem** powtórz odłączenie, ponowne wykrycie, wybór i odczyt trzy razy. Sprawdź zatrzymanie monitora w tle i powrót bez duplikatów. Niejednoznaczność lub brak MIDI kończy próbę.

Dopiero po osobnej decyzji właściciela, zabezpieczeniu danych i potwierdzeniu możliwości odzyskania, typu pamięci, modelu, źródła, wersji i SHA-256 pakietu właściciel może zatwierdzić pojedynczą aktualizację. Zachowaj zasilanie, połączenie i pierwszy plan. Po restarcie ręcznie potwierdź aktualny port. Sprawdź oddzielnie dostępność bootloadera w CoreMIDI. Nie wymuszaj zgodności. Nie testuj awarii na sprzęcie. Brak końcowej tożsamości albo portu oznacza wynik niepotwierdzony. Nie ponawiaj zapisu bez diagnostyki. Porównaj wersję docelową z wynikiem i kolejnym niezależnym odczytem. Sprawdź powrót automatycznego usypiania.

## 6. Dodatkowe próby na sprzęcie

- **Kilka FM-1.** Po sprawdzeniu pojedynczego urządzenia użyj zasilanego koncentratora. Rozpoznaj każdy instrument osobno, nadaj mu nazwę, potwierdź pamięć i przypisz właściwy pakiet. Przejrzyj kolejkę bez uruchamiania. Po ponownym uruchomieniu aplikacji wymagany jest nowy odczyt tożsamości. Zadania oczekujące zostają anulowane, a przerwane w trakcie zapisu mają wynik niepotwierdzony. Nie przerywaj zapisu w celu sprawdzenia tego zachowania.
- **Kolejka.** Dopiero po spełnieniu warunków z punktu 5 dla każdego instrumentu można zatwierdzić cały plan. Aplikacja aktualizuje jeden FM-1 naraz na pierwszym planie. Przy ponownym połączeniu upewnij się, że potwierdzasz właściwy port. W razie wątpliwości nie zgaduj.
- **MBOOT.** Jeśli zgodny bootloader jest już widoczny przez Core MIDI, sprawdź odczyt informacji i eksport kopii ZIP. Aplikacja porównuje dwa odczyty całej pamięci, CRC32 urządzenia i ponowną identyfikację. Zapisz archiwum w bezpiecznym miejscu i sprawdź sumę SHA-256 obrazu. Na iPhonie nie ma przywracania kopii ani dostępu do USB ROM.
- **DX7 i SMK-37.** W funkcjach eksperymentalnych sprawdź odbiór banku MIDI. Zapis banku do instrumentu jest niedostępny. Dla SMK-37 Pro i Elite sprawdź tylko przeglądanie katalogu i odczyt tożsamości. Instalacja firmware SMK-37 pozostaje niedostępna.
