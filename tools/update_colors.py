"""Zet Bambu Studio's filaments_color_codes.json om naar app/src/main/assets/colors.json.

Gebruik: python3 tools/update_colors.py pad/naar/filaments_color_codes.json
Bron: https://github.com/bambulab/BambuStudio/blob/master/resources/profiles/BBL/filament/filaments_color_codes.json
"""
import json
import pathlib
import sys

src = sys.argv[1]
dst = pathlib.Path(__file__).resolve().parent.parent / "app/src/main/assets/colors.json"
data = json.load(open(src, encoding="utf-8"))["data"]
out = [{
    "code": x["fila_color_code"], "id": x["fila_id"], "cc": x["color_code"], "type": x["fila_type"],
    "en": x["fila_color_name"].get("en", ""), "nl": x["fila_color_name"].get("nl", ""),
    "colors": [c[1:].upper() for c in x["fila_color"]],
} for x in data]
dst.write_text(json.dumps(out, ensure_ascii=False, separators=(",", ":")), encoding="utf-8")
print(f"{len(out)} kleuren geschreven naar {dst}")
