# Porównanie widoków ekiM

[Raport odbioru](../ekim-ui-verification.md) · [Plan](../superpowers/plans/2026-12-13-ekim-ui.md)

Po prawej są zrzuty emulatora API 34 wykonane podczas testów `InstallReviewUiTest`. Aplikacja używa wspólnego Compose i testowego backendu z rozpoznanym FM-1, czterema ofertami i dwiema lokalnymi paczkami. Język polski, tekst 100%, szerokość 440 dp. Zegar i pasek gestów rysuje Android. Nazwy i okładki są danymi testowymi. Wiersz oryginalnego firmware pokazuje ikonę zastępczą.

### Biblioteka, motyw ciemny

| Wzorzec | Compose, Android 14 |
|---|---|
| [![Wzorzec ciemny](../../design/ui-concepts/png/ekim/biblioteka-ciemny.png)](../../design/ui-concepts/png/ekim/biblioteka-ciemny.png) | [![Render ciemny](biblioteka-ciemny.png)](biblioteka-ciemny.png) |

### Biblioteka, motyw jasny

| Wzorzec | Compose, Android 14 |
|---|---|
| [![Wzorzec jasny](../../design/ui-concepts/png/ekim/biblioteka-jasny.png)](../../design/ui-concepts/png/ekim/biblioteka-jasny.png) | [![Render jasny](biblioteka-jasny.png)](biblioteka-jasny.png) |

### Przed instalacją, motyw ciemny

| Wzorzec | Compose, Android 14 |
|---|---|
| [![Wzorzec ciemny](../../design/ui-concepts/png/ekim/instalacja-ciemny.png)](../../design/ui-concepts/png/ekim/instalacja-ciemny.png) | [![Render ciemny](instalacja-ciemny.png)](instalacja-ciemny.png) |

### Przed instalacją, motyw jasny

| Wzorzec | Compose, Android 14 |
|---|---|
| [![Wzorzec jasny](../../design/ui-concepts/png/ekim/instalacja-jasny.png)](../../design/ui-concepts/png/ekim/instalacja-jasny.png) | [![Render jasny](instalacja-jasny.png)](instalacja-jasny.png) |

## Jak porównałem obrazy

Oryginały zachowują pełną wysokość. Przy pomiarze podzieliłem współrzędne przez szerokość obrazu w pikselach i pomnożyłem przez 440. Wzorzec ma 1320 × 2700 px, a emulator 1080 × 2400 px, czyli około 440 × 978 dp. Położenie elementów treści mierzyłem względem góry karty instrumentu, nawigację względem dołu obszaru aplikacji. Paski systemowe, dodatkowa wysokość okna i antyaliasing wpływają na porównanie pikseli.

| Pomiar w dp | Wzorzec | Compose |
|---|---:|---:|
| Wysokość karty instrumentu, oba widoki i motywy | 117,0 | 116,9 |
| Od góry karty do pierwszej paczki, Biblioteka ciemna | 283,6 | 283,2 |
| Wysokość pierwszej paczki, Biblioteka ciemna | 79,0 | 79,0 |
| Od góry karty do limonkowego przycisku w obu podsumowaniach | 523,0 | 522,7 |

Pomiary oparto na ciągłych odcinkach koloru panelu przy x = 209 dp oraz przycisku przy x = 60 dp. Te próbki mieszczą się w 4 dp. Nie stanowią pomiaru wszystkich odstępów. W Bibliotece po pierwszym porównaniu usunięto nadmiarowy odstęp przed listą, wyrównano pole wyszukiwania i dodano tło ikony pobierania. W podsumowaniu skorygowano odsunięcie nagłówka i sekcji kontroli.

## Świadome różnice

- Najnowsza decyzja o nawigacji dodaje czwartą pozycję z klawiaturą i plakietkę licznika przy tytule. Dolny panel ma dzięki temu mniejsze marginesy boczne. Przewijanie pozwala dotrzeć do ostatniej pozycji także przy większym tekście.
- Inter, znak fali i logo są lokalne. W miejscu zdjęcia producenta jest własny rysunek panelu FM-1. Cień zależy od renderera Compose. Na jasnym ekranie dolna krawędź kart jest wyraźniejsza niż we wzorcu.
- Widoczne są też nieaktywne serca i osobne odświeżanie. Etykieta połączenia nie sugeruje numeru portu, którego nie potwierdził backend.
- Android umieszcza zadanie w planie. W trybie pojedynczym przycisk prowadzi do potwierdzenia. Stan lokalny opisuje obecność pliku. Ponowny odczyt bajtów nie wynika z porównania metadanych.

## Android 16 po integracji katalogu

Dodatkowe zrzuty z emulatora API 36 mają 1080 × 2340 px. Ustawienia to PL, 440 dp i tekst 100%. Test używa osobnych skrótów SHA-256 dla czterech różnych paczek, aby grupowanie ofert zachowało cztery wiersze.

| Ekran | Jasny | Ciemny |
|---|---|---|
| Biblioteka | [PNG](api36/biblioteka-jasny.png) | [PNG](api36/biblioteka-ciemny.png) |
| Przed instalacją | [PNG](api36/instalacja-jasny.png) | [PNG](api36/instalacja-ciemny.png) |

Po normalizacji karta instrumentu ma 116,9 dp w obu widokach i motywach. Pierwszy wiersz ciemnej Biblioteki ma 79,0 dp. Od górnej krawędzi karty do przycisku w obu podsumowaniach jest 522,7 dp. Różnice względem API 34 w położeniu całej treści wynikają z innej wysokości okna i pasków systemu.
