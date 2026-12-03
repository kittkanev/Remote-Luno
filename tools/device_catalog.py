#!/usr/bin/env python3
"""Build a compact offline index from Google's Android device CSV.
Usage: python3 tools/device_catalog.py supported_devices.csv assets/phone-models.tsv.gz
Get source: https://support.google.com/googleplay/answer/1727131
"""
import csv
import gzip
import sys
import unicodedata
from pathlib import Path

def clean(value):
    normalized = unicodedata.normalize("NFC", value or "")
    return " ".join(normalized.split())

with open(sys.argv[1], encoding="utf-16", newline="") as src:
    reader = csv.DictReader(src)
    fields = ("Retail Branding", "Device", "Model", "Marketing Name")
    if set(fields) != set(reader.fieldnames or []):
        raise SystemExit("Unexpected Android device CSV schema")
    rows = set()
    for row in reader:
        brand, device, model, name = (clean(row[field]) for field in fields)
        if not (brand and model and name) or max(map(len, (brand, device, model, name))) > 160:
            continue
        if any(unicodedata.category(c) in {"Cc", "Cf"} for c in brand + device + model + name):
            continue
        if name.casefold() in {"android", "unknown", "smartphone", "tablet", brand.casefold()}:
            continue
        rows.add((brand, device, model, name))
# Keep unchanged names where another row uses the same model with a different name.
# Otherwise omitting those rows could turn a collision into a false unique match.
renamed_models = {model.casefold() for brand, device, model, name in rows if name.casefold() != model.casefold()}
rows = {row for row in rows if row[2].casefold() in renamed_models}
data = ("brand\tdevice\tmodel\tname\n" + "".join("\t".join(row) + "\n" for row in sorted(rows))).encode("utf-8")
Path(sys.argv[2]).write_bytes(gzip.compress(data, compresslevel=9, mtime=0))
print(f"{len(rows)} distinct brand/device/model/name records; {len(set(x[0] for x in rows))} retail brands")
