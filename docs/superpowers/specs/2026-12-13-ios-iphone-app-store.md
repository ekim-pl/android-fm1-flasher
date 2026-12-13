# FM-1 Flasher na iPhonie i w App Store

Stan odniesienia z 13 grudnia 2026 r. — `main`, `d47b19c`. [Plan wykonawczy](../plans/2026-12-13-ios-iphone-app-store.md).

## Cel i kolejność

Właściciel rozwija projekt na Linuksie bez własnego Maca. Najpierw chce zainstalować aplikację na swoim fizycznym iPhonie i sprawdzić FM-1. Później chce opublikować sprawdzoną aplikację w App Store. Zakładamy najpierw próbę bez płatnego członkostwa. Nie zakładamy konkretnego modelu telefonu, złącza ani zgodności programu do instalacji z bieżącym iOS. Zapisać je przed próbą.

## Zakres pierwszej wersji

- Zachować Kotlin Multiplatform, Compose Multiplatform, Swift, CoreMIDI i XcodeGen. Budować na macOS ARM64 w GitHub Actions. Źródłem ustawień jest `iosApp/project.yml`. Minimum projektu to iOS 15.0. Wymagania narzędzia instalacyjnego sprawdzać oddzielnie.
- Jeden M-VAVE FM-1, dotychczasowe źródło Hub, biblioteka lokalna, odczyt tożsamości, ręczny wybór po ponownym połączeniu, aktualizacja MIDI z weryfikacją. Sprawdzić PL, EN i ZH. Bazowy wariant bez Firebase.
- Przed pierwszym zapisem wykazać poprawny odczyt i powrót urządzenia. Pierwszą próbę zapisu właściciel podejmuje świadomie po sprawdzeniu kopii danych i możliwości odzyskania instrumentu. Błędy transmisji, zanik zasilania oraz wygaśnięcie czasu w tle symulować w testach. Nie wywoływać ich podczas rzeczywistego zapisu.
- Poza zakresem są wielourządzeniowa kolejka Androida, bezpośredni zapis ROM przez USB, dodatkowi dostawcy z OAuth, SMK-37, DX7 i pełny parytet funkcji. Zachować obecne wydania APK, AAB i F-Droid.
- Bez sekretów Apple w kompilacji prywatnej. Lokalnie podpisać IPA na Linuksie przez zewnętrzny iloader po sprawdzeniu zgodności. Opcjonalny SideStore dopiero po pierwszej instalacji. Narzędzia te nie są usługami Apple. Jeśli użytkownik nie chce podawać im danych albo instalacja jest niedostępna, wariant rezerwowy to płatny TestFlight wewnętrzny przed wydaniem publicznym.
- Do dystrybucji użyć Apple Developer Program, identyfikatora `pl.ekim.fm1-flasher` po potwierdzeniu dostępności, osobnej kompilacji Release i TestFlight. Publikację uruchamia właściciel po testach. Bez automatycznej wysyłki do recenzji.

## Warunki odbioru

1. **Telefon** — znane SHA źródła i IPA, instalacja, zimny start, ponowne otwarcie po odnowieniu podpisu, trwałość ustawień i biblioteki. IPA przed podpisaniem i po nim to różne pliki.
2. **Instrument** — potwierdzona tożsamość, odłączenie poza zapisem, ponowny wybór, potwierdzona wersja po aktualizacji. Wynik nieznany pozostaje niepotwierdzony.
3. **Sklep** — podpisany kandydat działa na tym samym telefonie z FM-1 przez TestFlight. Ten sam numer kompilacji zatwierdzony do zgłoszenia. Prawa do treści, prywatność, opis sprzętu i dostęp dla recenzenta sprawdzone przed wysyłką.

Dowody trzymać oddzielnie dla Linux/JVM, symulatora, fizycznego iPhone'a i TestFlight. Nie wpisywać do repozytorium Apple ID, UDID, kluczy, profili, pliku parowania ani surowych logów użytkownika. Plan i specyfikacja nie stanowią raportu z wykonanych testów.
