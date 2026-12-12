# Lokalny test FM-1 przez Android Emulator na Linuksie

Skrypty działają z jednym fizycznym FM-1 i testowym APK debug. Wymagają Linuxa, Android SDK z emulatorem, JDK 17, Pythona 3.10+, curl, pakietów alsa-utils i acl oraz wyłącznego dostępu do jednego dwukierunkowego portu MIDI. Uruchamiaj z katalogu repozytorium. [Raport z testu](../docs/rom-parity.md#seria-katalogowa-na-fizycznym-fm-1) opisuje wyniki i ograniczenia.

**Zapis potwierdza operator w aplikacji.** Przygotuj stabilne zasilanie i kopię poza emulatorem. Zapis bootloadera może uniemożliwić rozruch w razie przerwania. Przed każdym krokiem sprawdź nazwę, sumę, ostrzeżenia, UID i liczbę zmienianych sektorów. W razie niezgodności lub braku wyniku sprawdź stan urządzenia. Nie ponawiaj zapisu w ciemno.

## Przygotowanie

1. Utwórz osobny AVD `FM1_USB_API36` z Android 16 Google APIs x86_64 userdebug. Użyj wolnego numeru emulatora. Znajdź fizyczny port instrumentu przez `lsusb -t` oraz `cat /sys/bus/usb/devices/*/product`. Przykład używa magistrali 3, portu 5. Numer urządzenia na tej magistrali zmienia się przy każdym restarcie.
2. Ustaw zmienne w terminalach używanych do testu. W pierwszym uruchom emulator. Jeśli ten sam AVD już pracuje z właściwym filtrem ROM, pomiń uruchamianie.

```bash
export ANDROID_SERIAL=emulator-5556
export PATH="$ANDROID_HOME/platform-tools:$PATH"
export PORT=3-5
export LAB="$HOME/FM1-test-$(date +%Y%m%d-%H%M%S)"
./gradlew :shared:jvmJar :app:assembleDebug
automations/emulator.sh "$PORT"
```

3. Po uruchomieniu Androida sprawdź `automations/usb-host.sh`. Tylko gdy brakuje USB Host, można użyć `automations/usb-host.sh --enable` na tym testowym AVD. Wariant ten wymaga adb root, pliku `/vendor/etc/permissions/extra_feature.xml` z elementem permissions i możliwości tymczasowego montowania. Restartuje usługi Androida. Nie uruchamiaj podczas pracy aplikacji. Po zimnym starcie sprawdź funkcję ponownie.
4. Uruchom w osobnym terminalu `automations/usb-access.sh "$PORT"` jako użytkownik emulatora. Skrypt przez maksymalnie 45 minut nadaje temu użytkownikowi ACL tylko dla nowych węzłów ROM `4c4a:8057` na wskazanym porcie. Może poprosić lokalnie o sudo. Zatrzymaj go Ctrl+C po teście. Prawo dostępu wygasa po zniknięciu węzła.
5. Przygotuj APK i pliki. Pobieranie i sprawdzenie sum bez emulatora umożliwia samo `prepare`. Opcja `--push` synchronizuje sześć zaakceptowanych plików do Download/FM1-seria-1212 i odświeża indeks Androida. Baud Girl 102 służy wyłącznie do próby odmowy.

```bash
adb -s "$ANDROID_SERIAL" install -r app/build/outputs/apk/debug/app-debug.apk
python3 automations/fm1.py prepare --push
python3 -m unittest discover -s automations
```

W aplikacji włącz funkcje eksperymentalne i otwórz **Devices → Instrument tools**. Opcjonalne sterowanie ekranem wymaga angielskiego interfejsu, układu 1080 × 2400 z testowego AVD i `AGENT_DEVICE` ustawionego na ścieżkę polecenia agent-device przypisanego do tego samego emulatora przez Device panel. Otwórz wcześniej aplikację przez `"$AGENT_DEVICE" open pl.ekim.fm1_flasher`. Bez tego narzędzia wybieraj pozycje ręcznie. Skrypt obsługuje zgodę Androida dla WL80UBOOT1.00 i zatrzymuje się przed potwierdzeniem zapisu. Gdy układ lub język odbiega od oczekiwanego, sprawdź widoczny ekran przed kolejnym działaniem.

## Kopia i podmiana

```bash
automations/midi.sh "$PORT"
# Tylko gdy wynik brzmi FM-1_901. Dla innego wyniku wpisz faktyczny identyfikator.
automations/midi.sh "$PORT" --enter-rom FM-1_901
python3 automations/preview.py backup
# Podstaw 8 znaków z Saved snapshot. Każdy odczyt ma osobny identyfikator.
python3 automations/fm1.py backup "$ID" "$LAB/first"
python3 automations/fm1.py plan "$LAB/first" obervave
python3 automations/fm1.py plan "$LAB/first" baudgirl-fm1-va
python3 automations/preview.py obervave
# PLAN to identyfikator nowego odczytu z podglądu.
python3 automations/fm1.py backup "$PLAN" "$LAB/before-ober" --first "$LAB/first/backup.json"
python3 automations/fm1.py plan "$LAB/before-ober" obervave
```

Porównaj podgląd z planem. Potwierdź **Write reviewed plan** raz. Dopiero po zapisie sprawdź wynik dla tego samego identyfikatora oraz powrót MIDI.

```bash
python3 automations/fm1.py result "$PLAN" obervave
# Poczekaj na zakończenie restartu i powrót portu.
automations/midi.sh "$PORT"
```

Filtr emulatora obejmuje tylko ROM. Linux przejmuje MIDI, więc Android może pokazać „MIDI return unconfirmed”. Wynik MIDI potwierdza komunikację. Odsłuch, zasoby i sterowanie sprawdź na instrumencie. Przywracanie V016 z paczki zmienia układ danych i nie resetuje wszystkich ustawień.

Powtarzaj po jednym kroku dla `obervave`, `infekt`, `sloop`, `felucca`, `sillage`, `v16`. Przed kolejnym podglądem przełącz instrument do ROM, sprawdzając jego bieżący identyfikator. Przy późniejszej kopii `plan … --after KATALOG` porównuje cały obraz i zwraca błąd również dla zmian danych po starcie. Sprawdź każdy wskazany adres. Bezpośrednią weryfikację przed restartem rejestruje `result`.

## Bootloader i pełne odtworzenie V016

Po pierwszym uruchomieniu V016 wróć do ROM. Utwórz nową kopię i zachowaj jej odpowiednik w aplikacji. Poniższe zmienne oznaczają kolejne identyfikatory odczytów z ekranu.

```bash
python3 automations/preview.py backup
python3 automations/fm1.py backup "$STOCK" "$LAB/v16" --first "$LAB/first/backup.json"
python3 automations/fm1.py plan "$LAB/v16" boot
python3 automations/preview.py boot
python3 automations/fm1.py backup "$BOOT_PLAN" "$LAB/before-boot" --first "$LAB/first/backup.json"
cmp "$LAB/v16/FM1.bin" "$LAB/before-boot/FM1.bin"
# Po oddzielnym zatwierdzeniu 3.1 w aplikacji
python3 automations/fm1.py result "$BOOT_PLAN" boot
automations/midi.sh "$PORT"
# Po zakończeniu restartu i potwierdzeniu V016
automations/midi.sh "$PORT" --enter-rom FM-1_016
python3 automations/preview.py restore "$LAB/v16"
python3 automations/fm1.py backup "$RESTORE_PLAN" "$LAB/boot31" --first "$LAB/first/backup.json"
python3 automations/fm1.py plan "$LAB/v16" boot --after "$LAB/boot31"
python3 automations/fm1.py plan "$LAB/boot31" "$LAB/v16"
# Po zatwierdzeniu pełnego odtworzenia w aplikacji
python3 automations/fm1.py result "$RESTORE_PLAN" "$LAB/v16/FM1.bin"
automations/midi.sh "$PORT"
```

Wybierz dokładny identyfikator źródłowej kopii V016. Opcja zachowania obecnego bootloadera musi być odznaczona. Jeśli wpis jest poza ekranem, przewiń listę i wybierz go ręcznie. Kopie zawierają prywatne dane i UID. Zachowaj je poza repozytorium.

## Porównanie banków DX7 bez sprzętu

Uruchom `python3 automations/banks.py przed.syx po.syx`. Wynik `OK` i kod 0 oznaczają zgodność 4096 bajtów. Przy różnicy skrypt wypisuje numery 01–32 i zwraca 1. Kod 2 oznacza nieprawidłowy plik lub błąd odczytu. Różne kanały przy tych samych brzmieniach są dozwolone. Skrypt nie otwiera MIDI. [Procedura odbioru](../docs/dx7-banks.md) wymaga osobnego dostępu do interfejsu USB MIDI i zgody na zapis. Filtr emulatora ROM nie wystarczy.
