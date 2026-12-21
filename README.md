# Spoelscanner voor Bambu Lab filament

Android-app die de RFID-tag van een Bambu Lab-spoel leest en laat zien wat erop zit:
type (bijv. PLA Matte), kleurnaam (Engels + Nederlands), Bambu-kleurcode, nozzle-/bedtemperatuur,
droogadvies, gewicht, diameter en productiedatum. Gescande spoelen komen in een lijstje.

## Installeren
1. Tabblad **Actions** → laatste groene run → onderaan **BambuSpoolScanner-apk** downloaden.
2. Zip uitpakken en de `.apk` op je telefoon openen (installeren van onbekende bronnen toestaan).

## Gebruik
Open de app en houd de achterkant van je telefoon tegen de zijkant van de spoel, bij de chip.
De app gebruikt NFC alleen zolang hij open op je scherm staat; andere NFC-apps worden niet gestoord.

## Hoe het werkt
- Bambu-tags zijn MIFARE Classic 1K. De sectorsleutels worden met HKDF-SHA256 afgeleid uit de UID
  (methode uit de [Bambu Research Group RFID-Tag-Guide](https://github.com/Bambu-Research-Group/RFID-Tag-Guide)).
- Materiaal-ID + variant-ID (blok 1) worden opgezocht in de kleurenlijst uit Bambu Studio
  (`filaments_color_codes.json`, meegeleverd in `app/src/main/assets/colors.json`).
  Lukt dat niet, dan wordt op hexkleur gezocht.
- De app leest alleen; hij schrijft niets naar de tag.

## Tag beschrijven (tekst/URL)
Via de knop **Tag beschrijven** kun je een **lege** spoeltag herschrijven naar een gewone
NFC-tag met je eigen tekst en/of een URL (NDEF). Elke telefoon kan die daarna lezen.

Let op:
- Dit **wist** de oorspronkelijke, door Bambu gesigneerde gegevens. Namaken kan niet (de
  handtekening is RSA-2048, sleutel alleen bij Bambu), dus dit is **onomkeerbaar** voor
  AMS-gebruik: de spoel wordt daarna niet meer als Bambu-filament herkend. Bedoeld om lege
  spoelen te hergebruiken als eigen label.
- Het werkt alleen op een lege of al-ontgrendelde tag. Zet Bambu de datablokken nog op
  alleen-lezen, dan meldt de app per sector dat de toegangsbits niet te wijzigen zijn.
- Samen passen tekst + URL in ± 700 tekens (MIFARE Classic 1K).

## Beperking
Niet elke telefoon kan MIFARE Classic lezen. Telefoons met een NXP NFC-chip meestal wel, veel andere niet.
De app meldt het als jouw telefoon het niet kan.

## Kleurenlijst bijwerken
Download de nieuwste `filaments_color_codes.json` uit de BambuStudio-repo en draai `tools/update_colors.py`.
