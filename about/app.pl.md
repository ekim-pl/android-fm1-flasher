# FM-1 Flasher

Niezależny menedżer oprogramowania sprzętowego dla **M-VAVE FM-1**. Wymaga Androida 14 lub nowszego, USB Host/OTG, MIDI, kabla do transmisji danych i stabilnego zasilania. Zalecany jest zasilany hub.

W **Bibliotece** pobierz firmware lub wybierz **Importuj plik FWSC…**. Android sprawdza zawartość pliku i zapisuje prywatną kopię do instalacji offline. Dla SMK-37 Pro i Elite można importować oficjalne paczki V016 i OPEN V01 zgodne z modelem.

Dotknij logo Ekim, aby otworzyć [stronę wydawcy](https://ekim-pl.github.io/). W zakładce **Banki DX7** możesz porządkować brzmienia, edytować je i zapisywać zestawy banków A–D.

## Instalacja firmware

1. Pobierz zgodny pakiet w [Bibliotece](app://library). Sprawdź jego źródło i zgodność z typem pamięci instrumentu.
2. Podłącz i odczytaj każdy instrument w [Urządzeniach](app://devices). Zidentyfikuj go fizycznie, wybierz typ pamięci i pakiet, a następnie dodaj do planu.
3. W [Zadaniach](app://tasks) sprawdź nazwy, wersje i skróty, a następnie uruchom plan. Zapis odbywa się na jednym instrumencie naraz.

Nie odłączaj zasilania ani USB do końca weryfikacji. Firmware może zmienić ustawienia; aktualizacja nie tworzy automatycznie kopii zapasowej. **Zatrzymaj po tym instrumencie** kończy bieżącą operację i pozostawia resztę w kolejce. Po przerwaniu aktywne zadanie jest niepotwierdzone i nie wznawia się automatycznie.

## Kilka instrumentów

W **Urządzenia → Szczegóły → Kolor instrumentu** wybierz jeden z sześciu kolorów, także dla odłączonego FM1. Akcent oznacza urządzenie na listach, w zadaniach i na pasku postępu. Wybór koloru zapamiętuje wpis; restart i ręczne parowanie zachowują kolor. Zadania zachowują pierwotny kolor w historii. Edycja jest zablokowana podczas zajętości aplikacji lub oczekującego/aktywnego zadania urządzenia. Kolor nie potwierdza tożsamości sprzętu.

Po planowanym restarcie sparuj powracający instrument na jego karcie zadania. Pozostałe połączenia muszą pozostać aktywne. Niejednoznaczność lub utrata połączenia zatrzymuje dalszy zapis. Nazwy i adresy USB nie potwierdzają fizycznej tożsamości. Wynik pomyślny potwierdza tożsamość firmware po powrocie, a nie pełny odczyt pamięci flash.

## Źródła i narzędzia

Domyślnie włączone są Awesome FM-1, Awesome M-VAVE, Awesome The Firmware Hub i Awesome Mutant. Inne źródła skonfigurujesz w [Ustawieniach → Źródła firmware](app://settings/sources). Tryb offline używa zapisanych pakietów i nie wykryje nowych wycofań. Same skróty nie potwierdzają autentyczności wydawcy. Opcjonalne dane uwierzytelniające są szyfrowane na urządzeniu.

Włącz [Mutant Cloud](https://mutant.cloud/), aby pobierać katalog bezpośrednio z serwisu. Przesuwaj źródła w górę lub w dół, żeby ustalić ich priorytet. Biblioteka pokazuje pakiet raz, z pierwszego pasującego źródła. W szczegółach możesz wybrać inną ofertę. Filtrujemy i grupujemy autorskie metadane [twórców Awesome FM-1](https://github.com/ekim-pl/awesome-fm1) oraz listę [The Firmware Hub](https://thefirmwarehub.com/). Oba zbiory udostępniono na licencji [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/).

Włącz **Ustawienia → Funkcje eksperymentalne**, aby korzystać z diagnostyki, mapy sektorów, pełnych kopii, importu kopii i Loggera MIDI. Operacje ROM wymagają dokładnie jednego obsługiwanego instrumentu w trybie pobierania. Diagnostyka i kopie MBOOT wymagają wybranego urządzenia MIDI z obsługiwanym bootloaderem.

Otwórz **Urządzenia → Narzędzia instrumentu**. Wybierz **Wgraj firmware**, **Zrób kopię**, **Przywróć kopię** lub **Bootloader**. Wskaż FWSC z telefonu lub biblioteki. Sprawdź płytę, hash, zmieniane sektory i ostrzeżenia o zasobach. Aplikacja weryfikuje pełną kopię w pamięci prywatnej przed zapisem. Zatwierdź raz i zostaw zasilanie podłączone. Wyeksportuj ZIP lub Linux BIN + JSON, aby zachować kopię poza aplikacją. Sprawdź osobno wynik odczytu pamięci i powrót portu MIDI, potem dźwięk.

Zwykła podmiana zachowuje bootloader. Pełne odtworzenie domyślnie obejmuje bootloader z kopii. Aby go pominąć, zaznacz **Zachowaj bieżący bootloader**. Sprawdź UID oraz zmiany danych fabrycznych. Akcja Bootloader przyjmuje wariant 3.1 dla danej płyty, własny plik .boot lub fabryczny boot ze zgodnej paczki. Błąd zapisu może wymagać naprawy sprzętowej. Próby na instrumentach pozostają otwarte.

W **Ustawienia → Źródła firmware → Szczegóły → Kolor źródła** wybierz jeden z ośmiu kolorów lub Automatyczny dla każdego źródła. Kropka przy nazwie źródła oznacza jego firmware w bibliotece, pobranych paczkach i szczegółach. Kolory są zapisywane na tym urządzeniu i można je zmieniać offline.

## Prywatność i licencje

Aplikacja nie wymaga konta i nie zawiera reklam. Stabilna wersja F-Droid nie zawiera SDK analityki. Android Nightly korzysta z testowego projektu Firebase. Wersje Nightly i Google Play domyślnie zbierają statystyki od pierwszego uruchomienia online. Możesz je wyłączyć w każdej chwili w Ustawienia → Statystyki użytkowania. Biblioteka, nazwy urządzeń i historia zadań są przechowywane lokalnie. Serwery katalogów i pobierania otrzymują metadane połączenia. Zobacz [politykę prywatności](../PRIVACY_POLICY.md) i [licencję MIT](../LICENSE.md); firmware i komponenty zewnętrzne mają własne licencje.

Warunki opcjonalnego SDK analityki: [informacje Firebase](../third_party/firebase-analytics-NOTICE.md).

Wydawca: [Ekim](https://ekim-pl.github.io/) · [Kontakt](mailto:ekim.pl@gmail.com) · [Licencje zależności](../third_party/README.md). Aplikacja bezpłatna i otwartoźródłowa.

[Android (Apache 2.0)](../third_party/Apache-2.0.txt) · [m-flasher (MIT)](../third_party/m-flasher-LICENSE.txt)

## Podziękowania

Dziękujemy **Juliusowi Vitkauskasowi** za [M-Flasher](https://github.com/jvitkauskas/m-flasher) i [m-bootloader](https://github.com/jvitkauskas/m-bootloader). Ich otwarty kod, dokumentacja protokołu i loadery umożliwiły powstanie tych narzędzi diagnostyki, zarządzania bootloaderem i odzyskiwania pamięci. Adaptowany kod i dołączone pliki zachowują informacje o autorze i licencję MIT; zobacz [informacje o komponencie](../third_party/m-flasher-NOTICE.md) i [licencję](../third_party/m-flasher-LICENSE.txt).

Dziękujemy [Quixotic7](https://github.com/Quixotic7/MvaveFM1Unbricker) za opis odzyskiwania FM-1 z wersją V15 oraz [KingParamount](https://github.com/KingParamount/fm1-factory-presets) za odzyskanie fabrycznych banków DX7. [Deklaracja CC0](https://github.com/KingParamount/fm1-factory-presets/blob/04b34cabd69745cf3a549af588619108e2866c0d/LICENCE.md) obejmuje wyłącznie pracę nad odzyskaniem banków. Nie obejmuje parametrów brzmień.

Dziękujemy **Svenowi (zvenson)** i zespołowi [The Firmware Hub](https://thefirmwarehub.com/) za prowadzenie katalogu firmware oraz **Davidowi Konsumerowi (konsumer)** i zespołowi [Mutant Cloud](https://mutant.cloud/) za udostępnianie katalogu paczek dla FM-1 i SMK-37.

Dziękujemy [M-VAVE](https://open.m-vave.com/) za udostępnienie firmware OPEN i wersji fabrycznych, [2bbb](https://github.com/2bbb/fm1-firmware-collection) i [aroum](https://github.com/aroum/fm1-custom-fw) za prowadzenie zbiorów projektów społeczności, a zespołowi [Inter](../third_party/Inter-OFL.txt) za krój pisma.

Dziękujemy twórcom i opiekunom firmware, testerom i muzykom ze społeczności FM-1 i SMK-37 za publikowanie nowych wersji, opisywanie rozwiązań i pomoc początkującym.

## Eksperymentalna obsługa SMK-37 Pro i Elite

W Androidzie wybierz **Biblioteka → Filtry i sortowanie → Model urządzenia** i porównaj plakietkę w **Urządzeniach** z oznaczeniem na obudowie. Aplikacja na Androida eksperymentalnie obsługuje oficjalne przejścia V016 ↔ OPEN V01. Przed startem kolejki wyeksportuj kopię, a po restarcie potwierdź powrót tej samej klawiatury w **Zadaniach**. Aplikacja sprawdza ciągłość połączenia, zanim wyśle bloki do wspólnego loadera.

Kopia OPEN przez MIDI obejmuje bieżący projekt roboczy, banki DX7 A–D i osobny bank próbek. Po odtworzeniu zapisz projekt w slocie. Oba warianty sprawdzono w symulacji. Odbiór fizycznych klawiatur pozostaje otwarty.

[Szczegółowa instrukcja instalacji i odzyskiwania](https://github.com/ekim-pl/android-fm1-flasher/blob/main/docs/user-guide.md#experimental-smk-37-pro-and-elite)
