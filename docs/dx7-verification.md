# Raport DX7 z 12 grudnia 2026

W etapie 6 sprawdzono 128 testów shared JVM, 225 Android JVM, 33 integracji firmware’u i 5 ROM. Pełny przebieg emulatora w etapie 3 objął 60 testów. W etapie 5 oddzielnie uruchomiono trzy testy DX7 na API 36 z symulatorem MIDI. Sześć testów automatyzacji i obie bramki wydania przeszły. Lint zgłosił 0 błędów i 47 ostrzeżeń. Wyniki końcowe po rozszerzeniach zestawiono poniżej.

## Granice weryfikacji

Próby wykonano na wejściach publicznych i syntetycznych. Nie wykonywano zapisu na fizycznym instrumencie. Brak sprzętowego potwierdzenia wysyłki, kanału, wyboru litery, ponownego eksportu, trwałości po restarcie i odsłuchu. [Procedura odbioru](dx7-banks.md) wymaga osobnej zgody. Eksperymentalny profil dotyczy jednego FM-1 V016. FM-1 V015, MiniFM, SMK Pro, SMK Elite oraz firmware społecznościowe pozostają poza profilem transferu. Biblioteka offline nie wymaga sprzętu.
