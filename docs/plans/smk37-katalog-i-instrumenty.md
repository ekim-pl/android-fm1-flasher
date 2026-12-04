# Filtry biblioteki i oznaczenia zapisanych instrumentów

Propozycja dla gałęzi SMK-37. Użytkownik powinien móc przejść od pytania „którą klawiaturę mam w studiu?” do listy wydań dla jej modelu, także po odłączeniu USB.

## Biblioteka

- W panelu „Filtry i sortowanie” dodać filtr **Model instrumentu** z wyborem jednej pozycji: Wszystkie (domyślnie), FM-1, SMK-37 Pro, SMK-37 Elite lub Model nieustalony. Przy aktywnym filtrze pokazać nad wynikami usuwalną etykietę modelu. Połączyć wybór z obecnymi filtrami źródła, kategorii, pobranych plików i ulubionych.
- Dopasowywać po modelu odczytanym z pola `product` konkretnego artefaktu. Projekt wydany dla obu klawiatur pokaże po wybraniu Elite tylko plik Elite. W widoku „Wszystkie” obie karty mają widoczny model obok wersji wydania. Nieznane produkty pozostają widoczne w „Wszystkie” i „Model nieustalony”.
- Rozszerzyć wyszukiwarkę o model i identyfikator produktu. Zapytania „smk37 elite”, „SMK-37 Elite_016” i „elite 016” powinny odnaleźć ten sam fabryczny pakiet. W szczegółach pokazać oddzielnie wersję wydania podaną przez autora i identyfikator pakietu, np. „Wydanie V16” oraz „SMK-37 Elite_016”. Zachować zera wiodące.
- Na karcie zapisanego instrumentu dodać akcję **Pokaż firmware dla tego modelu**. Otwiera bibliotekę z widocznym filtrem, również offline. Gdy wariant jest nieustalony, zaproponować wybór Pro lub Elite wyłącznie na potrzeby przeglądania. Filtr określa listę wyników. O dostępności instalacji nadal decydują reguły sesji urządzenia.

## Zapisane instrumenty

Pod nazwą nadaną przez użytkownika pokazać model i ostatnią znaną wersję firmware aplikacyjnego. Kolor nadal pomaga odróżniać egzemplarze tego samego modelu. Przykładowa karta po odłączeniu:

> **Klawiatura w studiu**<br>
> SMK-37 Elite · Firmware 016<br>
> Odłączony · Ostatni odczyt 1 grudnia, 18:42

- Dla instrumentu online oznaczyć świeży odczyt. Dla zapisanego offline podać datę rzeczywistego odczytu. Starszemu rekordowi bez daty pokazać „Data odczytu nieznana”.
- Zachować ostatnią tożsamość aplikacji i jej czas oddzielnie od bieżącego trybu połączenia. Bezpośredni odczyt `ota-SMK-37 Pro_900` pokazuje „SMK-37 · wariant nieustalony” i „Tryb loadera”. Liczba 900 z tej odpowiedzi nie zastępuje wersji firmware aplikacyjnego. Wcześniejszy potwierdzony odczyt Elite może być pokazany jako historyczny po powiązaniu z tym samym egzemplarzem.
- Dodać jawną akcję „Zapamiętaj instrument”, aby zapis urządzenia był dostępny także bez zmiany jego koloru. Opcjonalny ręczny opis modelu oznaczyć „Podane przez użytkownika”. Po sprzecznym odczycie pokazać obie informacje i umożliwić poprawienie opisu. Ręczna etykieta nie daje uprawnień do zapisu firmware.
- Model i numer wersji nie identyfikują fizycznego egzemplarza. Dwa identyczne instrumenty zachowują osobne rekordy, aliasy, kolory i historię także przy ręcznym parowaniu.

## Zakres zmian i odbiór

1. Rozszerzyć wspólne `BrowseFilters` i `CatalogBrowser`, zapis preferencji i interfejs filtrów. Brak nowego pola w zapisanych ustawieniach oznacza „Wszystkie”.
2. Rozszerzyć `FleetDevice`, odczyt i zapis w `FleetStore` oraz karty w `FleetScreen`. Przy migracji przenieść ostatnią zapisaną tożsamość aplikacji bez wymyślania daty. Jeśli stary wpis zawiera tylko odpowiedź loadera, wersja aplikacji pozostaje nieznana.
3. Sprawdzić na danych katalogowych jednoczesne wystąpienie Pro i Elite V16, wyszukiwanie bez łącznika, nieznany produkt i filtrowanie pobranych po odłączeniu sieci. W widoku urządzeń sprawdzić restart aplikacji, dwa egzemplarze tego samego modelu oraz przejście Elite → wspólny loader → offline. Lista i karta mają zachować poprawny wariant, pochodzenie informacji i ostatnią znaną wersję.
