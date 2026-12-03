#!/usr/bin/env python3
"""Extract the power key only from the pinned MIT-licensed Flipper IRDB."""
import itertools
import json
import re
import sys
from pathlib import Path

CATEGORIES = ("Projector", "TVs", "Box", "A_V_receiver", "DVD", "Fan", "Air_Purifiers")
PROTOCOLS = {"NEC": (1, 1), "NECext": (2, 2), "Samsung32": (2, 1),
             "SIRC": (1, 1), "SIRC15": (1, 1), "SIRC20": (2, 1)}

def encode(d):
    if d.get("type") == "raw":
        hz = int(d["frequency"])
        t = [int(x) for x in d["data"].split()]
        if not (20_000 <= hz <= 65_000 and 3 <= len(t) <= 1024
                and all(0 < x <= 160_000 for x in t) and sum(t) <= 750_000):
            return None
        return "raw:" + str(hz) + ":" + ",".join(map(str, t))
    p = d.get("protocol")
    if p not in PROTOCOLS:
        return None
    a, c = (bytes.fromhex(d[k]) for k in ("address", "command"))
    an, cn = PROTOCOLS[p]
    if len(a) != 4 or len(c) != 4 or any(a[an:]) or any(c[cn:]):
        return None
    if p == "NECext" and c[0] ^ c[1] != 255:
        return None
    if p.startswith("SIRC") and (c[0] > 127 or
         int.from_bytes(a[:an], "little") >= (1 << {"SIRC":5,"SIRC15":8,"SIRC20":13}[p])):
        return None
    return p + ":" + a[:an].hex() + ":" + c[:cn].hex()

def controls(file):
    meta = json.loads(file.with_name("config.json").read_text())
    key_map = meta.get("key_map", {})
    data = {}
    for part in file.read_text(encoding="utf-8-sig").split("#"):
        d = dict(line.split(": ",1) for line in part.splitlines() if ": " in line)
        if "name" in d:
            data.setdefault(d["name"],d)
    result=[]
    for name in ("PWR", "VOL_DOWN", "MUTE", "VOL_UP"):
        key=key_map.get(name,{})
        d=data.get(key.get("key_name",""))
        result.append((encode(d) or "") if d and key.get("type") == "SHA_256" else "")
    return result

def clean(s):
    return re.sub(r"[\r\n\t_]+", " ", s).strip()

def main(root, dest):
    rows = []
    official = [
        ("Genesis III / Genesis IV / Vista II", "87 4e 17 e8"),
        ("IN5148HD", "87 4e 17 e8"),
    ]
    for n, (model, _) in enumerate(official):
        rows.append(("Projector", "InFocus", model, f"manual-{n}", "NECext:874e:17e8","NECext:874e:04fb","NECext:874e:29d6","NECext:874e:08f7"))
    for cat in CATEGORIES:
        for folder in sorted((root / cat).glob("*/*")):
            files = sorted(folder.glob("*.ir"))
            for file in files:
                try:
                    codes = controls(file)
                except (KeyError, ValueError, OSError, TypeError):
                    continue
                if codes[0]:
                    bn = clean(folder.parent.name)
                    brand = "InFocus" if bn.casefold() == "infocus" else bn
                    label = clean(folder.name)
                    if re.fullmatch(r".+_[0-9]+_(?:[a-z]{2}_10_)?[0-9]+_[0-9]+",folder.name,re.I):
                        label = "Пульт " + folder.name.rsplit("_",1)[1]
                    rows.append((cat,brand,label,cat + "/" + folder.parent.name + "/" + folder.name,*codes))
                    break
    if len(rows) < 500 or len({r[3] for r in rows}) != len(rows):
        raise SystemExit("Unexpected catalog size or duplicate identifiers")
    with dest.open("w",encoding="utf-8",newline="\n") as out:
        out.writelines("\t".join(r) + "\n" for r in rows)
    for cat, records in itertools.groupby(rows,lambda r:r[0]):
        print(cat, sum(1 for _ in records))

if __name__ == "__main__":
    main(Path(sys.argv[1]), Path(sys.argv[2]))
