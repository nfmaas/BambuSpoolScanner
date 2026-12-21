# Spoelscanner – Bambu Lab filament RFID scanner for Android

Scan the RFID tag of a Bambu Lab filament spool with your Android phone and see what it is:
**filament type, colour name and Bambu colour code** (e.g. *PLA Matte · Charcoal · 11101*) instead of a hex code.
Also shows nozzle and bed temperature, drying advice, weight, diameter and production date.

*Nederlands: zie [hieronder](#nederlands).*

## ⬇️ Download

**[Download Spoelscanner.apk (latest version)](https://github.com/nfmaas/BambuSpoolScanner/releases/latest/download/Spoelscanner.apk)**

All versions: [Releases](https://github.com/nfmaas/BambuSpoolScanner/releases)

1. Download `Spoelscanner.apk` on your Android phone.
2. Open it and allow installing from unknown sources when asked.
3. Open the app and hold the back of your phone against the side of the spool, near the chip.

## Features
- Type, colour name (English + Dutch), colour swatch and Bambu colour code
- Nozzle/bed temperature, drying temperature and time, weight, diameter, length, production date
- List of previously scanned spools
- Works offline – the official colour list from Bambu Studio is built in
- Read-only: the app never writes to the tag
- Only uses NFC while the app is open on screen, so it does not interfere with other NFC apps

## Phone compatibility
Bambu Lab tags are **MIFARE Classic 1K**. Not every Android phone can read these: phones with an
**NXP NFC chip** usually can, many others cannot. The app tells you if your phone is not supported.
iPhone is not supported (iOS cannot read MIFARE Classic).

## How it works
- The sector keys are derived from the tag UID with HKDF-SHA256, as documented by the
  [Bambu Research Group RFID-Tag-Guide](https://github.com/Bambu-Research-Group/RFID-Tag-Guide).
- Material ID + variant ID (block 1) are looked up in Bambu Studio's colour list
  (`filaments_color_codes.json`, bundled as `app/src/main/assets/colors.json`).
  If that fails, the app matches on the hex colour.

## Updating the colour list
Download the latest `filaments_color_codes.json` from the
[BambuStudio repo](https://github.com/bambulab/BambuStudio/blob/master/resources/profiles/BBL/filament/filaments_color_codes.json)
and run `python3 tools/update_colors.py path/to/filaments_color_codes.json`.

## Building / releasing
Every push to `main` builds an APK (tab **Actions**). When `versionName` in `app/build.gradle.kts`
is new (also bump `versionCode`), the build automatically publishes a
[Release](https://github.com/nfmaas/BambuSpoolScanner/releases) with `Spoelscanner.apk`.

---

## Nederlands

Android-app die de RFID-tag van een Bambu Lab-spoel leest en laat zien wat erop zit: type, kleurnaam
(Engels + Nederlands), Bambu-kleurcode, nozzle-/bedtemperatuur, droogadvies, gewicht, diameter en productiedatum.

**[Download Spoelscanner.apk (nieuwste versie)](https://github.com/nfmaas/BambuSpoolScanner/releases/latest/download/Spoelscanner.apk)**

1. Download `Spoelscanner.apk` op je Android-telefoon en open hem (installeren uit onbekende bronnen toestaan).
2. Open de app en houd de achterkant van je telefoon tegen de zijkant van de spoel, bij de chip.

De app gebruikt NFC alleen zolang hij open op je scherm staat en schrijft nooit naar de tag.
Niet elke telefoon kan MIFARE Classic lezen; telefoons met een NXP NFC-chip meestal wel.

---

*Not affiliated with or endorsed by Bambu Lab. "Bambu Lab" is a trademark of its owner.*
