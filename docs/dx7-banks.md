# Banki DX7 w Android FM-1 Flasher

## Bez instrumentu

1. Otwórz zakładkę **Banki DX7** z ikoną klawiatury między Biblioteką a Urządzeniami. Wybierz pojedynczy SYX, jawny import **DX7 packed BIN** (16 384 bajty) albo ZIP A–D. Po imporcie aplikacja korzysta z prywatnej kopii. Pełne obrazy ROM i archiwa OPEN mają osobne ścieżki.
2. Pobierz wybrany bank z katalogu, aby zobaczyć jego 32 głosy i wyszukiwać je offline. Numer pozycji odróżnia powtarzające się nazwy. W szczegółach porównaj SHA-256, rewizję i pochodzenie. Gwiazdka oznacza ulubiony wpis.
3. Przypisz banki do A–D, wpisz nazwę i wybierz **Zapisz nowy zestaw**. Możesz użyć tego samego pliku wiele razy. W **Moich kopiach** wybierz **Użyj zestawu**, aby zmienić przypisania i zapisać osobną wersję. Pod każdą literą zobaczysz numery pozycji różniących się od otwartego zestawu. Kreska oznacza identyczne brzmienia.
4. Wyeksportuj pojedynczy SYX lub cały ZIP przez systemowy wybór pliku. Zapisz poza aplikacją i sprawdź ponowny import. Odinstalowanie usuwa prywatną bibliotekę. ZIP zawiera A.syx–D.syx oraz manifest.json ze schematem 1, nazwą i mapą slots z polami file i sha256. Limit po rozpakowaniu wynosi 64 KiB.
5. **Przywróć fabryczne brzmienia** przygotowuje wskazaną literę lub komplet w telefonie. [Dane KingParamount](https://github.com/KingParamount/fm1-factory-presets/tree/04b34cabd69745cf3a549af588619108e2866c0d/banks) pobierane są na żądanie. [Deklaracja CC0](https://github.com/KingParamount/fm1-factory-presets/blob/04b34cabd69745cf3a549af588619108e2866c0d/LICENCE.md) dotyczy wkładu autora w odzyskanie danych. Nie zakładaj identyczności wszystkich rewizji fabrycznych. [Manifest i sumy](../app/src/main/assets/dx7-catalog.json) obejmują też BIN testowy.

## Eksperymentalny USB MIDI

Włącz funkcje eksperymentalne i podłącz jeden FM-1 z fabrycznym V016. Skrót w narzędziach MIDI otwiera bibliotekę. Zapisz edycje na panelu. SYX obejmuje 32 zapisane głosy DX7. Dodatkowe obwiednie, FX, partie, sekwencje, aranżacje i ustawienia globalne wymagają odrębnej kopii. **Reset banku przywraca ostatni import.**

- Aby zachować stan, wybierz kopię jednej litery lub A–D. Włącz odbiór w telefonie, poczekaj na komunikat i wykonaj Bank Export dla tej litery na FM-1. Przed zapisem aplikacja wymaga nowej kopii A–D. Prywatne pliki trafiają do files/banks, a eksport do wybranego miejsca. Odczyt kontrolny obejmuje manifest i wszystkie cztery pliki.
- Przygotuj przypisania. Wybierz **Zrób kopię A–D i pokaż plan**. Porównaj litery, wersje, skróty i zmiany. Każdy zmieniony bank zastępuje pozycje 01–32. Identyczne banki są pomijane. Zgoda w telefonie obejmuje wyłącznie pokazany plan.
- Po zatwierdzeniu wyeksportuj ponownie bieżący bank dla sprawdzenia stanu sprzed zapisu. Gdy stan się zgadza, aplikacja wysyła jeden SYX na kanale o numerze pola 0. Na panelu wybierz i zapisz właściwy cel. W telefonie wskaż rzeczywiście wybraną literę. Poczekaj na otwarcie nowego wejścia i ręcznie uruchom eksport kontrolny. Potwierdź jego pochodzenie wyłącznie po własnym eksporcie. W razie wątpliwości lub możliwego echa przerwij.
- Wysłanie, deklaracja operatora i zgodność 4096 bajtów są osobnymi wynikami. Standardowy SYX nie potwierdza fizycznej litery. Przy błędzie sprawdź A–D. Wybierz zachowaną kopię i przygotuj nowy plan. Brak automatycznego wznowienia, powtórki, restartu i cofania.

## Odbiór fizyczny pozostaje otwarty

Zastosuj telefon USB Host lub dedykowany emulator z przekazanym MIDI. Filtr ROM 4c4a:8057 nie przekazuje MIDI. Wyłącz monitor i inne klienty, w tym ALSA. Przed każdą uzgodnioną próbą przedstaw operatorowi profil, litery, ryzyko, lokalizację sprawdzonej kopii oraz plan powrotu. Uzyskaj wyraźną zgodę. Zgoda na test firmware’u nie obejmuje banków.

1. Zabezpiecz pełny obraz poza urządzeniem. Wyeksportuj dwukrotnie A–D. Dla każdej litery porównaj parę przez `python3 automations/banks.py pierwszy.syx drugi.syx`. Kod 0 oznacza zgodność, 1 wskazuje pozycje różniące się, 2 błąd.
2. Na dedykowanym V016 przeprowadź próbę rozpoznawalnego banku, potwierdź cel na panelu, porównaj eksport i trzy pozostałe banki, sprawdź trwałość po restarcie i odsłuch. Przywróć własny bank nowym planem. Porównaj A–D.
3. W osobnej próbie sprawdź kolejność i odsłuch 128 odzyskanych głosów, eksport po restarcie oraz stan innych parametrów. Zbadaj każdą różnicę przed przyjęciem wyjątków normalizacji. Odtwórz i ponownie porównaj komplet operatora.

[Raport weryfikacji](dx7-verification.md) · [Plan i checklista](superpowers/plans/2026-12-12-banki-dx7.md)

## Edycja i źródła społecznościowe

Na karcie lokalnego banku wybierz **Edytuj kopię**. Wskaż bank źródłowy, głos i pozycję docelową. Każde kopiowanie zastępuje cały rekord 128 bajtów. Możesz cofnąć ostatnią zmianę. **Zapisz jako nowy bank** pozostawia oba oryginały w bibliotece. Zamknięcie edytora porzuca niezapisane zmiany.

W ustawieniach źródeł dodaj publiczny adres HTTPS manifestu JSON. Synchronizacja jest ręczna. Format pokazuje [wbudowany katalog](../app/src/main/assets/dx7-catalog.json). W źródle zewnętrznym użyj tylko rekordów SYX, bez rekordu packed. Wymagany jest obiekt z liczbowym `schema` równym 1 i tablicą `banks` od 0 do 256 elementów. Każdy element zawiera unikalne `id`, `name`, `author`, `tags`, `revision`, `format` równy `syx`, liczbowy `size` równy 4104, `url`, `origin`, `license` i małe litery szesnastkowe w `sha256`.

Pliki muszą znajdować się w katalogu manifestu lub niżej na tym samym serwerze. Adresy z poświadczeniami, zapytaniami, fragmentami albo kodowaniem procentowym są odrzucane. Pobrania nie korzystają z logowania do źródeł firmware’u. Limit manifestu wynosi 256 KiB. Nowe bajty wymagają zmiany rewizji. Błędne odświeżenie pozostawia ostatni poprawny katalog. Usunięcie źródła nie usuwa pobranych banków. Synchronizacja i edycja nie otwierają MIDI.

## Ograniczenie weryfikacji echa

Wysyłka używa ramki z polem kanału 0. Jeżeli po ponownym otwarciu portu odpowiedź jest bitowo identyczna z wysłaną ramką, nawet ręczna deklaracja nie pozwala wykluczyć opóźnionego echa. Wynik to **Brak weryfikacji**. Aplikacja przerywa serię i pozostawia kopię. Dotyczy to również poprawnego eksportu o identycznym nagłówku i treści. Nie zmieniaj ręcznie kanału dla obejścia tego warunku. Wymaga on dalszego odbioru na urządzeniu. Dla rozróżnialnej ramki aplikacja porównuje dokładnie 4096 bajtów brzmień.
