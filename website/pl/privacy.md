# Polityka prywatności — FM-1 Flasher

Kolory źródeł i ustawienia interfejsu pozostają na tym urządzeniu.

## Wydawca i kontakt

ekim.pl@gmail.com. Data obowiązywania: 17 listopada 2026 r. Dokument opisuje sposób przetwarzania danych przez FM-1 Flasher.

## Dane lokalne

Aplikacja nie wymaga konta i nie zawiera reklam. Stabilna wersja F-Droid nie zawiera SDK analityki. Android Nightly korzysta z testowego projektu Firebase. Wersje Nightly i Google Play domyślnie zbierają statystyki od pierwszego uruchomienia online. Możesz je wyłączyć w każdej chwili w Ustawienia → Statystyki użytkowania. Opcjonalne prywatne źródła mogą wymagać własnych danych uwierzytelniających lub konta OAuth. Ulubione, ustawienia przeglądania, motyw i język, kopie katalogu, grafiki podglądu, pliki firmware i metadane pobrań są zapisywane w prywatnej pamięci aplikacji. Log operacji (pliki dzienne, domyślnie siedem dni; do 256 KiB dziennie i 10 MiB łącznie) jest zapisywany w prywatnej pamięci aplikacji i pozostaje po jej restarcie. Zawiera czas, operacje, zdarzenia portów USB/MIDI, etapy transferu i komunikaty błędów; nie zapisuje surowego ruchu MIDI ani zawartości firmware. Parametry zapytania i fragmenty adresów URL są usuwane z komunikatów logu. W ustawieniach eksperymentalnych możesz wyeksportować go jako JSON Lines lub wyczyścić. Logi nie są automatycznie wysyłane. Wyeksportowane pliki pozostają we wskazanym miejscu i mogą zawierać nazwy urządzeń, ścieżki USB i szczegóły techniczne błędów; sprawdź je przed udostępnieniem. Nazwy instrumentów, odczytane numery seryjne USB, wskazany typ pamięci, ostatnia tożsamość firmware i historia zadań (cele, sumy paczek, etapy i wyniki) są zapisywane lokalnie. Numery seryjne nie trafiają do zwykłego dziennika połączeń. Ostatnią usuniętą poprawną paczkę można przywrócić w czasie otwartej sesji aplikacji. Dane te nie są wysyłane wydawcy aplikacji. Wybór providera, publiczna konfiguracja uwierzytelniania, nazwy użytkowników Basic, client ID/zakresy OAuth i deklaracje zgodności paczek są zapisywane lokalnie. Hasła, klucze API, tokeny access/refresh OAuth, client secret i oczekujące weryfikatory PKCE są szyfrowane kluczem Android Keystore w prywatnym magazynie, osobno od katalogu. Pola sekretów nie trafiają do logu operacji ani zapisanego stanu aktywności. Nagłówki są ograniczone do skonfigurowanego pochodzenia zasobu i usuwane przy zmianie pochodzenia w przekierowaniu; przekierowania POST tokenów są odrzucane. Opcjonalne logowanie OAuth otwiera przeglądarkę i łączy się ze wskazanymi serwerami autoryzacji/tokenów, których operatorzy przetwarzają uwierzytelnianie według własnych zasad. Tożsamość ani ustawienia instrumentu nie są dołączane do tych żądań. Usunięcie źródła lub odtworzenie jego wbudowanych ustawień usuwa zapisane sekrety; odinstalowanie/wyczyszczenie danych usuwa poświadczenia aplikacji. Niesekretna historia i pochodzenie źródła mogą pozostać po usunięciu subskrypcji.

## Połączenia sieciowe

W trybie online aplikacja sprawdza włączone źródła katalogów i może pobierać ich dozwolone grafiki. Domyślnie włączone są Awesome FM-1, Awesome M-VAVE, Awesome The Firmware Hub i Awesome Mutant. Te katalogi są pobierane z raw.githubusercontent.com. Opcjonalne źródło Mutant Cloud łączy się bezpośrednio z mutant.cloud. Kolejność źródeł i pogrupowane wyniki pozostają na urządzeniu. Wyłączone źródła nie wykonują automatycznych żądań; Sprawdź teraz oznacza jawne jednorazowe żądanie także dla źródła wyłączonego. Sprawdzanie włączonych źródeł łączy się z GitHub lub zatwierdzonymi autorami. Providery repozytorium i adresu paczki mogą pobierać nagłówki firmware lub całe pliki FWSC w celu identyfikacji i obliczenia sumy, także przy opcjonalnym sprawdzaniu w tle. Wybranie Pobierz zapisuje zweryfikowaną kopię offline w bibliotece. Sprawdzanie według harmonogramu zachowuje interwał źródła 1–168 godzin, także po błędzie. Buildy release domyślnie używają 8 godzin, a debug 1 godziny. W trybie eksperymentalnym jawne sprawdzenie może pominąć interwał dla źródeł innych niż Hub, z zachowaniem opóźnień serwera; Hub zachowuje minimum 24 godzin. Jawna zmiana sekretu lub udana autoryzacja OAuth pozwala na nowe sprawdzenie. Opcjonalne sprawdzanie katalogów w tle używa WorkManager i jest domyślnie wyłączone; tryb offline je wstrzymuje. Wszystkie żądania korzystają z HTTPS. Firmware nigdy nie jest instalowane automatycznie.

Stabilne wydania F-Droid i wersje debug Androida (w tym Nightly) sprawdzają także aktualizacje aplikacji,
korzystając z publicznych metadanych odpowiednio na GitHub Pages i GitHub
Releases. Wydanie F-Droid sprawdza przy otwarciu aplikacji, najwyżej raz na
24 godziny. Build debug sprawdza cyklicznie przy otwartej aplikacji, domyślnie
co 15 minut. Tryb offline wstrzymuje oba sprawdzenia. Aplikacja porównuje
wersję i podpis lokalnie.

## Dane widoczne dla serwisów zewnętrznych

Operatorzy serwerów otrzymują adres żądanego zasobu, adres IP połączenia i standardowe dane techniczne HTTPS. Aplikacja wysyła ogólny techniczny nagłówek User-Agent, który nie identyfikuje konkretnej osoby ani urządzenia. Poza uwierzytelnianiem jawnie skonfigurowanym dla źródła nie dołącza do żądań ulubionych, ustawień, zawartości pamięci instrumentu, tożsamości MIDI ani identyfikatora konta. Operatorzy przetwarzają logi według własnych polityk prywatności; wydawca aplikacji nie kontroluje ich przechowywania ani przetwarzania.

## USB MIDI

Aplikacja odczytuje tożsamość FM-1 wskazanego przez użytkownika i przesyła wybrany firmware przez USB MIDI po potwierdzeniu aktualizacji. Informacje o urządzeniu USB i odpowiedzi MIDI służą do obsługi tej lokalnej sesji i nie trafiają do serwisów sieciowych ani wydawcy aplikacji.

## Przechowywanie, usuwanie i offline

Dane lokalne pozostają na urządzeniu do ich usunięcia w aplikacji, wyczyszczenia danych w ustawieniach Androida lub odinstalowania aplikacji. Usunięcie paczki zachowuje ulubione. Katalogi, zasady źródeł i metadane lokalnych paczek są przechowywane w SQLite. Usunięcie subskrypcji zachowuje pochodzenie, poznane wycofania, paczki i ulubione. Wyczyszczenie danych lub odinstalowanie usuwa bibliotekę i preferencje. Kopia zapasowa danych aplikacji w Androidzie jest wyłączona. Nie ma konta aplikacji. Dane analityki, gdy jest włączona, są przetwarzane osobno zgodnie z opisem poniżej. Tryb offline wyłącza odświeżanie katalogu i pobieranie paczek oraz grafik; zapisane wcześniej treści pozostają dostępne.

## Zmiany i pytania

Zaktualizowane zasady będą dołączane do odpowiednich aktualizacji aplikacji i publikowane w repozytorium projektu. Pytania o prywatność: ekim.pl@gmail.com.


Statystyki w wersjach z Firebase są domyślnie włączone od pierwszego uruchomienia online. Aby zatrzymać zbieranie, wyłącz Udostępniaj statystyki użytkowania w Ustawienia → Statystyki użytkowania; wybór jest zapisywany lokalnie i zachowywany po restarcie oraz aktualizacji. Domyślne ustawienie aplikacji nie jest zapisem wyraźnej zgody użytkownika. Google przetwarza nazwy ekranów, wyniki i kategorie operacji, czasy, identyfikatory instancji aplikacji, dane aplikacji/systemu/urządzenia i metadane połączenia, w tym przybliżoną lokalizację wywnioskowaną z IP. Dane są pseudonimowe, a nie anonimowe. Nie dołączamy tożsamości instrumentu, seriali, nazw, adresów prywatnych źródeł, poświadczeń, zawartości firmware ani logów. Dane i identyfikatory reklamowe oraz personalizacja reklam są wyłączone. Tryb offline wstrzymuje zbieranie i żąda resetu lokalnych danych SDK; rozpoczęta transmisja może się zakończyć. Wyłączenie statystyk zatrzymuje nowe zbieranie i resetuje lokalne dane analityki, lecz nie usuwa danych wcześniej wysłanych do Google. Zdarzenia i operacje z okresu wyłączenia są odrzucane i nie są wysyłane później. Ponowne włączenie rozpoczyna zbieranie nowych zdarzeń. Retencja danych użytkowników i zdarzeń zależy od konfiguracji projektu GA4; raporty zbiorcze mogą pozostać dłużej. Google przetwarza dane zgodnie ze swoją polityką (https://policies.google.com/privacy). W sprawach prywatności i szczegółów retencji skontaktuj się z wydawcą.


Historia zakończonych zadań jest domyślnie przechowywana przez 30 dni. W Ustawieniach można zmienić okres lub wyczyścić zakończoną historię. Zadania oczekujące i trwające, backupy oraz zapis nierozstrzygniętej sesji są chronione. Logi diagnostyczne można przechowywać przez 7, 14 lub 30 dni. Starsze logi są usuwane przy zapisie lub odczycie; nieużywana aplikacja sprząta przy kolejnej aktywności. Ręczne czyszczenie usuwa zachowane pliki dzienne, ale nie wyeksportowane kopie.

## Eksperymentalne kopie i narzędzia ROM

Na Twoje żądanie narzędzia eksperymentalne odczytują diagnostykę i pełne kopie pamięci przez USB ROM lub obsługiwany MBOOT MIDI. Lokalne kopie i importy zawierają firmware, ustawienia i dane instrumentu, ID pamięci, klucz układu, pojemność oraz UID pamięci, jeśli dostępny. Plany i wyniki zapisu pozostają lokalne. Te dane i identyfikatory nie są dołączane do analityki ani automatycznie wysyłane. Eksport zapisuje obraz i metadane we wskazanym miejscu; sprawdź archiwum przed udostępnieniem. Wyeksportowane kopie pozostają poza aplikacją i nie są usuwane przy czyszczeniu jej danych. Zapis ROM wymaga sprawdzenia planu, eksportu kopii i potwierdzenia.
