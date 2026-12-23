# MIDI Hub dla jednego, dwóch lub trzech FM-1

Analiza z 23 grudnia 2026 dla FM-1 Flasher `42309b2`. [Plan wdrożenia](../plans/2026-12-23-midi-clock.md).

## Rekomendacja

Telefon prowadzi zespół. Każdy FM-1 gra własną, wcześniej przygotowaną sekwencję. Flasher rozsyła wspólne tempo, Start i Stop według ustawień każdego portu. Pierwsze wydanie na Androida obejmuje **od jednego do trzech FM-1 łącznie**. Każdy może korzystać z USB lub Bluetooth LE MIDI. Główny wariant przewodowy to trzy FM-1 przez jeden zasilany hub USB OTG. Wybór transportu jest niezależny dla każdego instrumentu.

| Liczba FM-1 | Wszystkie dopuszczalne kombinacje (USB + Bluetooth) |
|---|---|
| 1 | 1 + 0, 0 + 1 |
| 2 | 2 + 0, 1 + 1, 0 + 2 |
| 3 | 3 + 0, 2 + 1, 1 + 2, 0 + 3 |

Można wykryć więcej urządzeń niż trzy. Przy trzech wybranych blokujemy zaznaczenie kolejnych. Nadal można odznaczyć dowolne z wybranych. Skład wolno zmieniać tylko po zatrzymaniu sesji.

[Interaktywne makiety](../../../design/ui-concepts/midi-clock.html) pokazują cztery pełne składy, wybór mniejszych zestawów, odmowę zgody i utratę połączenia. Zestawy demonstracyjne umożliwiają szybkie porównanie trybów.

## MIDI Hub w pierwszym wydaniu

Jeden telefon jest źródłem zegara i komunikatów sterujących. Hub wysyła do wybranych portów. Przekazywanie danych z zewnętrznej klawiatury, MIDI Thru, nagrywanie i synchronizacja do zewnętrznego mastera pozostają poza tym zakresem. Do każdego wyjścia kierujemy sterowanie niezależnie od tego, czy dostaje zegar.

### Pełny ekran X/Y

Po połączeniu można powiększyć kontroler X/Y w pionie i poziomie. Pad zajmuje miejsce pod nazwą instrumentu, kanałem i odczytem obu osi. Wstecz wraca do ustawień bez rozłączania. Podczas gry przycisk Stop pozostaje widoczny także po obrocie.

### Przebieg sesji

1. **Urządzenia → MIDI Hub → Wyjścia.** Wybór 1–3 portów. Na komputerze makieta pokazuje grupę po lewej i drugi widok po prawej. Na telefonie widoki przełącza się u góry. W aplikacji zaczynamy bez wybranych urządzeń. Makieta otwiera przykładowy zestaw trzech USB.
2. **MIDI Hub.** Wiersz wyświetla alias, kolor, wyróżnik portu, tryb i kanał. Dotknięcie wiersza otwiera sterowanie tym instrumentem. Zmiana zaznaczenia na ekranie sterowania nie dodaje ani nie usuwa urządzeń. Dwa porty mogą mieć ten sam kanał. Alias i kolor rozróżniają egzemplarze wizualnie, nie służą do ustalania tożsamości.
3. **Sterowanie.** Przed połączeniem ustaw tryb i alias. Połącz otwiera grupę bez uruchamiania zegara, co pozwala ustawić brzmienia przed grą. Start działa bezpośrednio lub na otwartych portach. Gdy wszystkie wyjścia mają wyłączony Clock, dostępne jest tylko Połącz. Kanał, mapowanie X/Y i numer programu można zmieniać również w trakcie gry.
4. **Stop lub Rozłącz.** Zakończ nutę testową, wyślij Stop do uprawnionych wyjść i zamknij wszystkie uchwyty. Po utracie wybranej trasy zatrzymaj całą grupę. Odłączenie niewybranej nie wpływa na grę. Wyjście z Huba kończy sesję, przejście między jego widokami jej nie kończy.

### Co trafia na dany port

| Clock | Start/Stop | Start grupy | Podczas gry | Stop grupy |
|---|---|---|---|---|
| Tak | Tak | FA, następnie F8 | F8 | FC |
| Tak | Nie | F8 | F8 | Koniec impulsów bez FC |
| Nie | Nie | Brak | Brak zegara | Bez FC |

Wszystkie trzy tryby dopuszczają nuty, CC i Program Change po otwarciu portów. Wyłączenie Clock wyłącza również Start/Stop. Nie zmieniamy tych przełączników na działającym połączeniu. Sam zegar przydaje się przy lokalnym uruchamianiu sekwencji, jeśli firmware to umożliwia. Zanik impulsów może zatrzymać JIANT po około pół sekundy nawet bez FC.

### Alias i kolor

Dla USB użyć [FleetDevice.displayAlias i color](../../../shared/src/commonMain/kotlin/pl/ekim/fm1_flasher/Fleet.kt) wyłącznie po jednoznacznym powiązaniu z aktualnym urządzeniem. Edycja korzysta z istniejącego zapisu we flocie. Dla BLE i nierozpoznanych wyjść domyślnie nazwa systemowa z wyróżnikiem. Ich zmiany trwają tylko dla bieżącego wykrycia. Nie zapisywać adresów BLE ani nie przypisywać ustawień po samym aliasie. Kanał, tryb i wartości kontrolerów należą do konkretnej trasy w bieżącym Hubie. Domyślne ustawienia nowej trasy to CH 1, Clock i Start/Stop włączone, X = CC74, Y = CC71, PC 0. Przykładowe CH 1/2/3 w makiecie demonstrują niezależność ustawień.

### Sterowanie kanałowe

- **CH 1–16.** Kanał zmienia tylko komunikaty kanałowe. Zmiana kanału lub osi niczego nie nadaje, z wyjątkiem zakończenia trwającej nuty na starym kanale. W domyślnym ROUTE CH1–6 JIANT kieruje typowe nuty i CC na odpowiadające ścieżki. Dla T5 i T6 potrzeba TRACKS 6. W trybie SEL i przy KEY SPLIT zachowanie może być inne. [Routing JIANT](https://github.com/juanjiant-bit/JIANT/blob/c76e3188d85973bfa10c52067b3e13c02b8d566c/docs/MIDI.md#L71-L99).
- **X/Y.** Surowe wartości 0–127, dwie różne osie z listy CC 7, 10, 71, 74, 91, 93, 94, 102, 103. Wysyłka tylko do wybranego urządzenia po dotknięciu. Działanie CC71 i CC74 zależy od silnika. [Tabela CC](https://github.com/juanjiant-bit/JIANT/blob/c76e3188d85973bfa10c52067b3e13c02b8d566c/docs/MIDI.md#L120-L143).
- **Nuta 60.** Krótka próba o velocity 96 i długości 250 ms, zawsze z Note Off na pierwotnej trasie i kanale. Próba może nagrać się na uzbrojonej ścieżce JIANT. Używać przy wyłączonym nagrywaniu.
- **Program Change.** Wartość na ekranie odpowiada wysłanemu bajtowi 0–127. Wybór programu, otwarcie sesji i Start nie wysyłają PC. Wyłącznie przycisk „Wyślij” wysyła raz do wybranego instrumentu. Wyświetlany podgląd bajtów opisuje wysyłkę, bez potwierdzenia wykonania przez FM-1.

### CH 16 z ostrzeżeniem

**CH 16 jest dostępny dla wszystkich typów komunikatów kanałowych.** Ostrzeżenie jest informacyjne, widoczne przed wysyłką i aktualizowane przy zmianie PC. Bez dodatkowego okna potwierdzenia. Przykłady dla JIANT V10.9.61 z numeracją PC od zera.

| Wartość | Ostrzeżenie |
|---|---|
| 0–3 | Możliwe przełączenie sekcji A–D. Pokazać docelową literę. |
| 16–23 | Możliwe wczytanie projektu 1–8 przy zatrzymanym instrumencie. Pokazać numer projektu. |
| Pozostałe | Ten komunikat na CH 16 nie wybiera zwykłego brzmienia w JIANT. |

W tej wersji [instrukcja](https://github.com/juanjiant-bit/JIANT/blob/c76e3188d85973bfa10c52067b3e13c02b8d566c/docs/MIDI.md#L97) wymienia projekty 1–6. Sprawdzone źródła wskazują szerszy zakres. [Obsługa CH 16](https://github.com/juanjiant-bit/JIANT/blob/c76e3188d85973bfa10c52067b3e13c02b8d566c/firmware/src/midi_control.c#L393-L396) przekazuje PC do [midi_pc_poll](https://github.com/juanjiant-bit/JIANT/blob/c76e3188d85973bfa10c52067b3e13c02b8d566c/firmware/src/ui.c#L1644-L1654), gdzie granica wynosi 16 + [NSONG = 8](https://github.com/juanjiant-bit/JIANT/blob/c76e3188d85973bfa10c52067b3e13c02b8d566c/firmware/src/song_chain.c#L24). [song_switch](https://github.com/juanjiant-bit/JIANT/blob/c76e3188d85973bfa10c52067b3e13c02b8d566c/firmware/src/song_main.c#L308-L324) odrzuca zmianę przy zajętym transporcie. Hub nie zna stanu sekwencera, więc pozostawia wysyłkę dostępną. Sprawdzić zachowanie na zainstalowanej wersji.

## Czy trzy wyjścia są realne?

W [kodzie usługi MIDI AOSP](https://android.googlesource.com/platform/frameworks/base/+/master/services/midi/java/com/android/server/midi/MidiService.java) limit połączeń jednego klienta wynosi 64, a urządzenia Bluetooth są śledzone indywidualnie. Trzy porty mieszczą się w tym limicie. Nie wynika z tego liczba połączeń BLE, które konkretny kontroler radiowy utrzyma z akceptowalnym opóźnieniem. Limit czterech wyjść w Das-Clock pochodzi z jego kodu. Nie przenosimy go do Flashera.

Przy 120 BPM jeden FM-1 dostaje 48 impulsów/s, a trzy łącznie 144. Przy 240 BPM to 288 zapisów impulsów/s. Dla każdej grupy trzech zapisów pozostaje około 10,42 ms do kolejnego terminu. Mała liczba bajtów nie przesądza o wyniku. Ryzykiem są blokujące zapisy, opóźnienia radia i przesunięcie dźwięku BLE względem USB. Ocenę wykonalności należy zacząć od pomiaru na telefonie docelowym.

### Połączenie sprzętu

- Telefon z USB host → OTG lub hub USB-C z własnym zasilaniem → trzy porty danych → trzy osobne FM-1. Android ma pokazać trzy odrębne ścieżki urządzeń. Nie wymagamy rozpoznania topologii huba ani jego fizycznej numeracji.
- W wariancie mieszanym jeden lub dwa FM-1 zasilić oddzielnie i włączyć na nich BLE. W wariancie bez kabli danych włączyć BLE na wszystkich trzech. Na instrumentach przewodowych można wyłączyć Bluetooth, żeby uprościć rozpoznanie. MIDI nie wymaga łączenia wyjść audio z telefonem.
- Systemowy identyfikator USB nie wskazuje automatycznie odpowiednika BLE. Blokować duplikaty w obrębie transportu i potwierdzone duplikaty między transportami. Dla niepewnych powiązań wymagamy potwierdzenia, że wybrane wyjścia należą do różnych instrumentów. Po zmianie składu potwierdzenie wygasa.

Przyjmuję, że celem jest wspólny rytm sekwencerów. MIDI Clock nie przesyła patternów, brzmień ani audio. Nie wyrówna opóźnień torów audio co do próbki. Różne długości pętli mogą dać różne początki fraz mimo zgodnego tempa. Nie zakładam obsługi przez fabryczny firmware, inne projekty FM-1 ani SMK-37 bez weryfikacji ich odbiorników MIDI.

## Próba muzyczna

1. Na wszystkich instrumentach z tą samą wersją JIANT ustaw identyczny jednotaktowy pattern z krótkim kliknięciem na każdą ćwierćnutę, akcentem na pierwszą i bez swingu lub efektów. Podłącz wyjścia audio do osobnych kanałów tego samego rejestratora.
2. Na każdym ustaw **GLO → GLOBAL → CLOCK → USB +BT** (pokrętło 3). Dla kabla FM-1 jest urządzeniem USB, telefon hostem. Dla BLE włącz **MENU → SYSTEM → BLUETOOTH → ON**. Wyłącz inne źródła zegara. JIANT łączy USB i BT w jednym ustawieniu, więc nie wysyłaj do tego samego FM-1 obiema drogami.
3. Wybierz **Urządzenia → MIDI Hub → Wyjścia**. W pierwszej próbie wybierz trzy USB, w drugiej zamień jedno USB na BLE. Na każdej trasie włącz Clock i Start/Stop. Ustaw 120 BPM i naciśnij Start. Oczekuj równych akcentów co 2 s. Zmień na 128 BPM, następnie Stop i ponowny Start. Wszystkie instrumenty powinny wrócić do pierwszego kroku. Przed powstaniem widoku tę samą próbę odbiorników można wykonać z DAW z wysyłką zegara i transportu na wybrane porty.

Ustawienia i ograniczenia pochodzą z [instrukcji JIANT V10.9.61](https://github.com/juanjiant-bit/JIANT/blob/c76e3188d85973bfa10c52067b3e13c02b8d566c/docs/MIDI.md#5-clock-and-sync) oraz [opisu połączeń](https://github.com/juanjiant-bit/JIANT/blob/c76e3188d85973bfa10c52067b3e13c02b8d566c/docs/MIDI.md#L18-L29). Starsze wydania mogą różnić się nazwami ustawień i obsługą BLE.

## Co warto przejąć z Das-Clock

Analizowana wersja to [1.0 Beta 1, f9adb73](https://github.com/KickAndSnare/Das-Clock/tree/f9adb73ce45df57df47531e0f4dc9c510e9b62a8). To osobny zegar na ESP32-C3 z ESP-IDF i NimBLE. FM-1 jest odbiornikiem. Na Androidzie warto odtworzyć zachowanie w Kotlinie.

| Mechanizm | Wniosek dla Flashera |
|---|---|
| [Wykrywanie i połączenia](https://github.com/KickAndSnare/Das-Clock/blob/f9adb73ce45df57df47531e0f4dc9c510e9b62a8/main/main.c#L89-L178) | Das wybiera nazwę `JIANT FM-1`, sprawdza usługę i charakterystykę BLE MIDI z zapisem bez odpowiedzi. Prosi o interwał 7,5–15 ms. Łączy przed grą. Android może wynegocjować inne parametry. Cztery sloty w kodzie to limit projektu. [Instrukcja](https://github.com/KickAndSnare/Das-Clock/blob/f9adb73ce45df57df47531e0f4dc9c510e9b62a8/GUIDE.en.md#controls-and-connection) zaznacza brak pomiaru czterech urządzeń. |
| [Oś czasu](https://github.com/KickAndSnare/Das-Clock/blob/f9adb73ce45df57df47531e0f4dc9c510e9b62a8/main/clock.h) | Jeden licznik, 24 impulsy na ćwierćnutę, 96 na takt 4/4. Termin liczony od poprzedniego terminu, z przenoszeniem reszty dzielenia. Oddzielny timer dla każdego portu powodowałby narastające różnice. |
| [Rozsyłanie](https://github.com/KickAndSnare/Das-Clock/blob/f9adb73ce45df57df47531e0f4dc9c510e9b62a8/main/main.c#L182-L220) | Najpierw rozstrzyga wszystkie zmiany na danej granicy, potem wysyła. Wyłączony tor w działającej grupie nadal dostaje Clock. Wejście dostaje Start tuż przed impulsem. To pozwala trzymać tempo w gotowości. |
| [Błędy](https://github.com/KickAndSnare/Das-Clock/blob/f9adb73ce45df57df47531e0f4dc9c510e9b62a8/main/main.c#L221-L296) | Przy spóźnieniu o cały okres lub błędzie zapisu Das zatrzymuje grupę, wysyła Stop trzy razy co 20 ms. Po utracie pojedynczego połączenia może grać dalej. Proponuję na początek zatrzymać grupę także po utracie wybranego urządzenia. To jednoznaczne zachowanie do sprawdzenia na scenie. |

W katalogu tymczasowym przeszły `cc -O2 -std=c11 test_clock.c -o clock-test && ./clock-test`, `python3 test_dispatch.py cc` i `mkdir -p build && python3 test_peers.py cc`. Sprawdzają m.in. 20 001 ustawień tempa, symulowane cztery łącza, 10 000 impulsów, wejścia, zerwania i błędy. Testy używają sztucznego czasu i połączeń. Nie mierzą Androida, radia ani dźwięku.

## Co faktycznie robi JIANT

- [Odbiornik USB](https://github.com/juanjiant-bit/JIANT/blob/c76e3188d85973bfa10c52067b3e13c02b8d566c/firmware/src/usb.c#L1020-L1023) rozpoznaje komunikaty czasu rzeczywistego MIDI. Są niezależne od kanału. Trzy egzemplarze wymagają trzech tras do instrumentów. Ustawienie trzech różnych kanałów na jednym porcie nie rozdzieli zegara.
- [Obsługa transportu](https://github.com/juanjiant-bit/JIANT/blob/c76e3188d85973bfa10c52067b3e13c02b8d566c/firmware/src/midi_clock.c#L11-L81) i [start sekwencera](https://github.com/juanjiant-bit/JIANT/blob/c76e3188d85973bfa10c52067b3e13c02b8d566c/firmware/src/seq.c#L1243-L1275) pokazują, dlaczego samo wysyłanie BPM lub Clock nie wystarczy. Start (`FA`) zeruje kroki, pierwszy Clock (`F8`) ustala punkt odniesienia, kolejne przesuwają pozycję. Stop (`FC`) zatrzymuje. Na każdym porcie z włączonym transportem `FA` powinno poprzedzić pierwszy `F8`. Powtarzanie Start co takt ucinałoby dłuższe frazy.
- Continue (`FB`) zachowuje lokalną pozycję. JIANT nie czyta Song Position Pointer. Dołączenie na początku taktu zaczyna własny pattern od kroku 1. Przykładowo przy wejściu w trzecim takcie czterotaktowej frazy nowy instrument zagra swój pierwszy takt. Dla wspólnej frazy trzeba poczekać do jej początku albo jawnie zrestartować grupę.
- [Pętla odbiorcza](https://github.com/juanjiant-bit/JIANT/blob/c76e3188d85973bfa10c52067b3e13c02b8d566c/firmware/src/seq.c#L2411-L2438) zatrzymuje odtwarzanie po przerwie ponad 500 ms. To dodatkowe zabezpieczenie tej wersji. Brak potwierdzenia po stronie instrumentu oznacza, że aplikacja może raportować „Wysyłam”, a zgodność fazy trzeba sprawdzić w audio.

## Jak to włączyć do aplikacji

1. **Silnik w shared.** Jedna oś czasu w nanosekundach. Dla tempa w setnych BPM okres wynosi `250_000_000_000 / bpm100` ns. Przy 120 BPM to ok. 20,833 ms, przy 240 BPM ok. 10,417 ms. Od impulsu 0 do impulsu 96 przy 120 BPM upływają równo 2 s. Zmiana BPM obowiązuje od następnego wyznaczanego odstępu i zachowuje numer impulsu. Domyślnie 120, zakres 40–240 BPM.
2. **Osobne wyjścia Androida.** [AndroidMidi.kt](../../../app/src/main/java/pl/ekim/fm1_flasher/AndroidMidi.kt) udostępnia `interfaces()`. Z nich wybierać porty `TYPE_INPUT` urządzenia, czyli kierunek telefon → instrument. `devices()` preferuje porty dwukierunkowe i może wybrać prywatny port serwisowy. [PanelUsbPorts.kt](../../../app/src/main/java/pl/ekim/fm1_flasher/PanelUsbPorts.kt) też wymaga pary. Dla zegara wystarczy `MidiDevice.openInputPort`. Jedna trasa na fizyczną ścieżkę USB, z numerem portu, generacją i epoką podłączenia. Wykluczyć rozpoznane bootloadery i porty prywatne. Przy wielu portach potrzebny jawny wybór.
3. **Jedna sesja w [FlasherService](../../../app/src/main/java/pl/ekim/fm1_flasher/FlasherService.kt).** Przed grą zebrać zgody na wszystkie urządzenia i otworzyć cały zestaw. W razie błędu zamknąć wszystko bez Start. [MidiSessionGuard](../../../app/src/main/java/pl/ekim/fm1_flasher/MidiSessionGuard.kt) używa blokady przypisanej do wątku. Jeden wątek rezerwuje ją dla grupy i zwalnia po zamknięciu portów. Odrzucać kolizje z panelem X/Y, monitorem, bankami, odczytami, ROM i kolejką również na poziomie serwisu. Zachować blokadę flashowania podczas ponownych połączeń.
4. **Czas i UI.** Jeden dedykowany wątek poza Compose, bez odpytywania USB, logu per impuls i aktualizacji UI 96 razy na sekundę. [MidiReceiver.send](https://developer.android.com/reference/android/media/midi/MidiReceiver#send(byte%5B%5D,%20int,%20int,%20long)) przyjmuje czas z `System.nanoTime()` i może blokować. Pierwszy wariant wysyła na termin ze wspólnym znacznikiem. Jeśli pomiar wykaże rozrzut, porównać małe wyprzedzenie i zachowanie Stop wobec zakolejkowanych danych. Wspólny znacznik nie gwarantuje jednoczesnego dźwięku.
5. **BLE w tej samej sesji.** Skan tylko na życzenie przed Start. Rozróżnić identyczne nazwy, sprawdzić otwarcie [MidiManager.openBluetoothDevice](https://developer.android.com/reference/android/media/midi/MidiManager#openBluetoothDevice(android.bluetooth.BluetoothDevice,%20android.media.midi.MidiManager.OnDeviceOpenedListener,%20android.os.Handler)) i utrzymać uchwyt. Wysyłać surowe bajty MIDI przez port systemowy. Nagłówki BLE z funkcji `encode` w Das-Clock dotyczą bezpośredniego GATT. Potrzebne [zgody Androida](https://developer.android.com/develop/connectivity/bluetooth/bt-permissions) na skan i połączenie. Zachować USB bez tych zgód. Zastosować [ograniczony czasowo skan](https://developer.android.com/develop/connectivity/bluetooth/ble/find-ble-devices) i osobny rejestr kandydatów BLE. Nie dodawać ich do kolejki aktualizacji USB.

## Kryteria decyzji o wydaniu

To proponowane progi eksperymentu, bez gwarancji dla konkretnych telefonów. Pełne próby dla 3 + 0, 2 + 1, 1 + 2 i 0 + 3. Pozostałe pięć wariantów sprawdzić w krótszych próbach kontrolnych. Zanotować wersje JIANT, Androida, model telefonu, hub, liczbę wyjść i ustawienia audio.

| Próba | Pomiar i decyzja |
|---|---|
| 20 startów i zatrzymań, 40/120/240 BPM | Każdy Start gra od kroku 1, Stop kończy wszystkie sekwencje. Brak dodatkowego uderzenia przy ponownym starcie. |
| 10 min na tempo, potem zmiana 120 → 128 | Rejestrować spóźnienie wątku, czas od pierwszego do ostatniego zapisu, liczbę błędów i przekroczonych okresów. Cel to zero zgubionych terminów i zatrzymań w normalnym przebiegu. |
| Nagranie wielokanałowe | Dla każdego uderzenia policzyć różnicę między najwcześniejszym i najpóźniejszym atakiem. Oddzielnie podać pierwszy atak, medianę, p95 i maksimum. Wstępny cel USB to p95 ≤ 5 ms, BLE ≤ 10 ms, cała grupa mieszana ≤ 10 ms. W grupie mieszanej podać też medianę różnicy czasu BLE minus USB z zachowaniem znaku. Przy dwóch portach USB sprawdzić także rozrzut między nimi. Porównać pierwszą i ostatnią minutę dla każdej pary, cel zmiany mediany przesunięcia ≤ 2 ms. Brakujące lub podwójne ataki dyskwalifikują próbę. |
| Odłączenie, cofnięcie zgody, tło, ponowne podłączenie | Dostępne wyjścia z aktywnym Start/Stop dostają Stop. Brak automatycznego Start. Po zamknięciu sesji można ponownie użyć panelu i diagnostyki. |

Jeżeli któryś wariant nie przejdzie prób, zapisać skład i przyczynę awarii. Nie zmniejszać grupy po cichu. Za pełne wykonanie celu uznajemy pozytywny wynik wszystkich dziewięciu kombinacji. Poza zakresem są praca w tle, iOS, odbiór zewnętrznego zegara, rampy, setlisty i wykrywanie tempa mikrofonem.
