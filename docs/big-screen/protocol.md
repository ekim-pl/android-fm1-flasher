# Panel USB — zgodność protokołów

Stan na 13 grudnia 2026 r. Porównanie źródeł oraz testy syntetyczne. Próby na instrumentach i nagrania z portów USB pozostają otwarte. Czasy w tabeli opisują kolejność wektora testowego, nie zmierzony czas reakcji. Każdy wariant używa własnej sesji.

## Źródła i rozpoznawanie

- [Big Screen v1](https://github.com/pfkellogg/fm1_open/blob/ba7f7c5042ffcadc3c2e0589b6fffa3e1be89b43/BIG_SCREEN.md) i [nadajnik](https://github.com/pfkellogg/fm1_open/blob/ba7f7c5042ffcadc3c2e0589b6fffa3e1be89b43/screen_mirror/screen_mirror.c). Wiersz, kolumna i kolor od najmłodszych bitów. Nagłówek FS. Echo zapytania ma tylko sześć bajtów. Wiersze i diody nie deklarują zdalnego sterowania. Na FM‑1 wymagany jest jawny wybór Remote Panel. Po trzech sekundach bez podtrzymania firmware ma zakończyć strumień i zwolnić zdalne wejścia.
- [Big Screen v2](https://github.com/konsumer/foma/blob/885100f027356014b42a1d9c7d9902eb3ac41801/bigscreen/bigscreen.h). Nagłówek BS, do 256 bajtów, INFO dla RGB565 240 × 240, RECT z lokalną tablicą 64 kolorów i seriami, SYNC zatwierdza obraz. Składowe nowego koloru od najstarszych bitów. Klient czeka na SYNC również przy dużym obciążeniu. Bez komend sterujących. Trzy zapytania co sekundę, potem w trybie automatycznym v1. Koniec po trzech sekundach ciszy hosta.
- [fm1-base](https://github.com/charlesvestal/fm1-base/blob/f5e3afdd4fe2162fc8ec5f362ecf053d7add8fcc/device/mirror.c). Obwiednia SysEx zawiera spakowane do siedmiu bitów pola 00 59, komendę, długość 24-bitową od młodszego bajtu, dane i dopełnienie sumy danych. Zapytanie 50 z wartością 02 wymusza odświeżenie, 01 podtrzymuje, 00 kończy i zwalnia wejścia. Odpowiedź ma cztery bajty danych, w tym wersję, stan i rozmiary pomniejszone o jeden. Rozmiar pakietu do 1132 bajtów dla bufora 988 bajtów. Komendy 51 i 52 przesyłają prostokąt z kompresją albo wypełnienie, z numeracją modulo 256 i kolorem od starszego bajtu. Luka wymusza odświeżenie. Komenda 53 niesie m.in. maski LED, 54 zdarzenia z potwierdzeniem. Tylko przy włączonym mirror w wersjach protokołu 2–5. Po 300 ms bez potwierdzenia ponawiany jest ten sam numer, do pięciu prób łącznie. Firmware wygasza mirror po sześciu sekundach bez zapytań lub po utracie łącza.
- [FRASIL Viewer](https://viewer.frasilsynth.com/) z oznaczeniem silnika 71b41ea9, SHA‑256 HTML `2524a97be36ff5d371e5d696bb082e674f89100bac18fbf2daf5e8a010a923ce`. Korzysta z fm1-base. Wybiera poprzednio wskazane porty lub wejście z nazwą FRASIL, preferuje wyjście o tej samej nazwie. Źródła aplikacji i generatora USB wskazują nazwę produktu FRASIL FM-1 SMK-37 na obu wariantach. Nazwy i numery portów Androida wymagają próby. W aplikacji wybiera się parę na jednym urządzeniu. Nie rozsyła ona zapytań czytnika ekranu na inne porty.

## SMK‑37 Pro i Elite

| Model | Wydanie FRASIL | Źródła mapy i odmiany fm1-base | Próba na sprzęcie |
| --- | --- | --- | --- |
| Pro | 3.4.1 | [etykiety](https://github.com/styvesgoupil/frasil/blob/dd3cd7d11ce16b1cf345daf6b8d06a9cc7d31697/app/controls.h), [mirror](https://github.com/styvesgoupil/fm1-base/blob/0246d853178aa90de44e6b83cc18be30f867855c/device/mirror.c) | oczekuje |
| Elite | 3.4.1 | [role](https://github.com/styvesgoupil/fm1-base/blob/0246d853178aa90de44e6b83cc18be30f867855c/include/plat.h), [klawiatura](https://github.com/styvesgoupil/fm1-base/blob/0246d853178aa90de44e6b83cc18be30f867855c/device/plat_smk37.c) | oczekuje |
| Pro | 3.5 | [etykiety](https://github.com/styvesgoupil/frasil/blob/caf52c70cf71a96765976b0e668b9f6a3e1fbbc2/app/controls.h), [mirror](https://github.com/styvesgoupil/fm1-base/blob/c95d5d4824580bf2b40b0712debfaf351310fd3e/device/mirror.c) | oczekuje |
| Elite | 3.5 | [role](https://github.com/styvesgoupil/fm1-base/blob/c95d5d4824580bf2b40b0712debfaf351310fd3e/include/plat.h), [klawiatura](https://github.com/styvesgoupil/fm1-base/blob/c95d5d4824580bf2b40b0712debfaf351310fd3e/device/plat_smk37.c) | oczekuje |

Oba modele korzystają z tych samych ról w obu wydaniach. Identyfikatory poniżej są dziesiętne.

- Przyciski 0–15 odpowiadają FX, SCALE, CHORD, NOTE REPEAT, PARA, GLOBE, PATCH, BT, ARP, SEQ, SEQ PLAY, SEQ REC, OCT−, OCT+, KNOB BANK, FADER BANK. Mirror przechowuje stan zdalnych przycisków w 16 bitach, więc pominięto strzałki 16 i 17 nawet przy pozytywnym potwierdzeniu. Maska diod przycisków obejmuje pierwszych 14.
- K1–K7 mają role 3, 4, 5, 6, 2, 0, 1. K8 jest obsługiwany w aplikacji instrumentu jako osobny enkoder. Brak jego roli w zdalnych obrotach. MASTER FM‑1 jest skalowany z zakresu 0–1023 do 0–4096. Na SMK ta droga jest wyłączona.
- Klawisze 5–31 z zakresu 0–36 trafiają do opcji zdalnych klawiszy jako 0–26 (F3–G5). Brak regulacji velocity tym poleceniem. Pozostałe klawisze, pady, suwaki i koła wymagają osobnego mapowania MIDI. Dla V016 i OPEN V01 nie ustalono zgodnego zdalnego panelu.

## Wektory

| Wariant | ms | Kierunek | SysEx w zapisie szesnastkowym | Wynik |
| --- | ---: | --- | --- | --- |
| v1 | 0 | do | F0 7D 46 53 01 F7 | pełny obraz |
| v1 | 10 | z | F0 7D 46 53 01 6F 01 6F 01 01 00 70 03 F7 | czerwony piksel (239,239) |
| v1 | 20 | z | F0 7D 46 53 05 01 00 00 20 00 02 F7 | świecą klawisze 0 i 26 oraz HOME |
| v1 Remote | 30 | do | F0 7D 46 53 07 08 01 F7 | HOME w dół |
| v1 Remote | 80 | do | F0 7D 46 53 07 08 00 F7 | HOME w górę |
| v1 | 1000 | do | F0 7D 46 53 00 F7 | podtrzymanie |
| v2 | 0 | do | F0 7D 42 53 00 02 01 F7 | pełny obraz |
| v2 | 10 | z | F0 7D 42 53 01 02 70 01 70 01 00 F7 | INFO |
| v2 | 20 | z | F0 7D 42 53 02 20 01 60 01 50 00 10 00 69 5E 73 70 00 F7 | ostatni prostokąt |
| v2 | 30 | z | F0 7D 42 53 03 F7 | publikacja |
| fm1-base | 0 | do | F0 00 32 41 0A 00 00 00 01 7D 01 F7 | pełny obraz |
| fm1-base | 10 | z | F0 00 32 41 22 00 00 00 02 01 5E 3F 67 01 F7 | mirror v4 aktywny |
| fm1-base | 20 | z | F0 00 32 45 42 00 00 40 77 6F 03 04 78 0F 18 3E 00 68 00 F7 | czerwony piksel (239,239) |
| fm1-base | 30 | do | F0 00 32 51 2A 00 00 40 00 01 0C 04 00 60 1E F7 | HOME na FM‑1 lub PATCH na SMK |

Wektor v1 zapisano ręcznie. INFO, ostatni prostokąt i SYNC wygenerował nadajnik C z bigscreen.h dla czarnego bufora 240 × 240 z ostatnim pikselem F800. Pominięto 44 prostokąty wypełnione czernią. Dla fm1-base użyto funkcji mrRequest, mrRemote i mrPack7 z klienta FRASIL w środowisku Node, a jego dekoder createMirror potwierdził obraz. Test PanelProtocolReplayTest porównuje SHA‑256 dla porcji 1, 3, 5, 16 i 512 bajtów. Kolejność od lewego górnego rogu wierszami, RGB565 od starszego bajtu. Wartość referencyjna `253d658dbe18f3949a603906a849f6d02242854b435df0cd3f653529d7b1e014`.

## Materiały referencyjne

Wykorzystano informacje o formacie komunikatów i lokalnie wygenerowane wektory. [screen_mirror](https://github.com/pfkellogg/fm1_open/blob/ba7f7c5042ffcadc3c2e0589b6fffa3e1be89b43/screen_mirror/LICENSE) — MIT, © 2026 Patrick F. Kellogg. [bigscreen.h](https://github.com/konsumer/foma/blob/885100f027356014b42a1d9c7d9902eb3ac41801/bigscreen/bigscreen.h) — MIT, © 2026 David Konsumer. [fm1-base](https://github.com/charlesvestal/fm1-base/blob/f5e3afdd4fe2162fc8ec5f362ecf053d7add8fcc/LICENSING.md) i [FRASIL](https://github.com/styvesgoupil/frasil/blob/caf52c70cf71a96765976b0e668b9f6a3e1fbbc2/LICENSING.md) — MPL‑2.0 z wyjątkami dla poszczególnych plików. Pliki referencyjne pozostają poza projektem. Aplikacja nie linkuje do nich i nie zawiera binarnego SDK instrumentu.
