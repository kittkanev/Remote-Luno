#!/usr/bin/env python3
"""Build a deterministic offline A/C catalog from a pinned SmartIR checkout."""
import argparse
import base64
import collections
from decimal import Decimal, InvalidOperation
import gzip
import json
from pathlib import Path
import re
import subprocess

SMARTIR_REV = "3dca407e3c475b57c02c08b97ae521a4ef0bbf43"
MODES = ("cool", "heat", "dry", "fan", "auto")
ALIASES = {"heat_cool": "auto", "fan_only": "fan", "medium": "mid"}
TOKEN = re.compile(r"[a-z0-9_+-]{1,28}\Z")


def signal(timings):
    if (not 3 <= len(timings) <= 1024 or any(not 0 < t <= 160_000 for t in timings)
            or sum(timings) > 750_000):
        raise ValueError("outside Android IR limits")
    return "raw:38000:" + ",".join(map(str, timings))


def broadlink(encoded):
    if not isinstance(encoded, str):
        raise ValueError("expected base64 string")
    encoded = "".join(encoded.split())
    packet = base64.b64decode(encoded + "=" * (-len(encoded) % 4), validate=True)
    if len(packet) < 7 or packet[0] != 0x26:
        raise ValueError("not a Broadlink infrared packet")
    declared = int.from_bytes(packet[2:4], "little")
    i, end = 4, min(len(packet), 4 + declared + 3)
    timings = []
    terminal = None
    while i < end:
        ticks = packet[i]
        i += 1
        if not ticks:
            if i + 2 > end:
                raise ValueError("truncated long duration")
            ticks = int.from_bytes(packet[i:i + 2], "big")
            i += 2
            # 00 0d 05 encodes Broadlink's long terminal gap. Interpret it
            # as a gap only between repeats, never as an extra carrier mark.
            if ticks == 0x0d05 and all(x == 0 for x in packet[i:]):
                terminal = (ticks * 8192 + 134) // 269
                break
        timings.append((ticks * 8192 + 134) // 269)
    if terminal is None or abs((i - 4) - declared) > 3:
        raise ValueError("invalid packet length or terminator")
    if len(timings) % 2 == 0:
        terminal = timings.pop()
    if packet[1]:
        if packet[1] > 4:
            raise ValueError("too many hardware repeats")
        timings = (timings + [terminal]) * packet[1] + timings
    return signal(timings)


def temp_key(value):
    t = Decimal(value)
    if not t.is_finite() or not 5 <= t <= 45 or t * 10 != int(t * 10):
        raise ValueError("temperature")
    return str(int(t * 10))


def encode_profile(d):
    commands = d.get("commands")
    if not isinstance(commands, dict):
        return None
    try:
        off = broadlink(commands.get("off"))
        on = broadlink(commands["on"]) if "on" in commands else ""
    except ValueError:
        return None
    rows = {}
    for raw_mode, fans in commands.items():
        mode = ALIASES.get(raw_mode, raw_mode)
        if mode not in MODES or not isinstance(fans, dict):
            continue
        for raw_fan, sub in fans.items():
            raw_fan = raw_fan.strip().lower().replace(" ", "_")
            fan = ALIASES.get(raw_fan, raw_fan)
            if not TOKEN.fullmatch(fan) or not isinstance(sub, dict):
                continue
            for key, wave in sub.items():
                if isinstance(wave, dict):
                    swing = key.strip().lower().replace(" ", "_")
                    if not TOKEN.fullmatch(swing):
                        continue
                    values = wave.items()
                else:
                    swing = "-"
                    values = [(key, wave)]
                for deg, payload in values:
                    try:
                        t = temp_key(deg)
                        frame = broadlink(payload)
                    except (ValueError, InvalidOperation):
                        continue
                    rows.setdefault((mode, fan, swing, t), frame)
    return (off, on, rows) if rows else None


def electra(on, mode="cool", fan="auto", temp=24, swing="stop_swing"):
    # Independently express the published Electra wire layout. See
    # AC-SOURCE.txt for the checked remote IDs and protocol reference.
    mode_bits = {"auto": 0, "cool": 1, "dry": 2, "heat": 4, "fan": 6}
    fan_bits = {"auto": 5, "low": 3, "mid": 2, "high": 1}
    word = bytearray(13)
    word[0] = 0xc3
    word[1] = ((temp - 8) << 3) | (0 if swing == "swing" else 7)
    word[2] = 0xe0
    word[4] = fan_bits[fan] << 5
    word[6] = mode_bits[mode] << 5
    word[9] = 0x20 if on else 0
    word[11] = 8
    word[12] = sum(word) & 255
    pulses = [9166, 4470]
    for octet in word:
        for index in range(8):
            pulses += [646, 1647 if octet & (1 << index) else 547]
    return signal(pulses + [646])


def clean(s):
    return " ".join(s.split())[:300]


def write_catalog(src, dest):
    if subprocess.check_output(["git", "-C", str(src), "rev-parse", "HEAD"], text=True).strip() != SMARTIR_REV:
        raise SystemExit("Unexpected SmartIR source revision")
    profiles = []
    unsupported = collections.Counter()
    for path in sorted((src / "codes/climate").glob("*.json")):
        try:
            d = json.loads(path.read_text(encoding="utf-8-sig"))
        except (ValueError, UnicodeError):
            unsupported["malformed source"] += 1
            continue
        if (d.get("supportedController"), d.get("commandsEncoding")) != ("Broadlink", "Base64"):
            unsupported["non-Broadlink"] += 1
            continue
        payload = encode_profile(d)
        brand = clean(d.get("manufacturer") or "")
        models = [clean(x) for x in d.get("supportedModels", []) if isinstance(x, str) and clean(x)]
        if not payload or not brand or not models or not path.stem.isdigit():
            unsupported["missing valid state, off or model"] += 1
            continue
        profiles.append(("smartir-" + path.stem, brand, " / ".join(models), "catalog", *payload))
    rovex = {(m, f, s, str(t * 10)): electra(True, m, f, t, s)
             for m in MODES for f in ("auto", "low", "mid", "high")
             for s in ("stop_swing", "swing") for t in range(16, 33)}
    profiles.append(("rovex-electra", "Rovex", "YKR-H/102E / YKR-P/002E · RS-07AUIN2 / RS-07PXI1", "test",
                     electra(False), "", rovex))
    aux = next(x for x in profiles if x[0] == "smartir-1963")
    profiles.append(("rovex-aux", "Rovex", "AUX · пробный профиль", "test", aux[4], aux[5], aux[6]))
    profiles.sort(key=lambda p: (p[1].casefold(), p[2].casefold(), p[0]))
    dest.mkdir(parents=True, exist_ok=True)
    with (dest / "ac-index.tsv").open("w", encoding="utf-8", newline="\n") as index, (dest / "ac.lunoac").open("wb") as pack:
        for pid, brand, label, kind, off, on, rows in profiles:
            body = "off\t" + off + "\non\t" + on + "\n" + "".join("\t".join((*key, pulse)) + "\n" for key, pulse in sorted(rows.items()))
            compressed = gzip.compress(body.encode("utf-8"), compresslevel=9, mtime=0)
            index.write("\t".join((pid, brand, label, kind, str(pack.tell()), str(len(compressed)))) + "\n")
            pack.write(compressed)
    print(f"{len(profiles)} profiles, {len({x[1].casefold() for x in profiles})} brands, "
          f"{sum(len(x[6]) for x in profiles)} states; skipped {dict(unsupported)}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("smartir", type=Path)
    parser.add_argument("--out", type=Path, default=Path("assets"))
    args = parser.parse_args()
    write_catalog(args.smartir, args.out)
