#!/usr/bin/env python3
"""Build a supplement for existing Projector profiles from the pinned Flipper IRDB.

Pass the same database/categories directory used by tools/catalog.py.
The two InFocus rows contain factual encodings transcribed from the manufacturer:
  LightPro Genesis III / Genesis IV / Vista II User Guide, §7.3.2;
  IN5148HD IR Codes, document 009-1686-00, pp. 2–3.
"""
import argparse
from pathlib import Path
import gzip
import json
import re
import sys
import unicodedata

from catalog import controls, encode


# IDs double as stable group/ordering keys for the Android UI. Labels are ours.
KEYS = {
    "menu": "Меню",
    "up": "Вверх", "left": "Влево", "ok": "OK",
    "right": "Вправо", "down": "Вниз",
    "back": "Назад", "exit": "Выход",
    "source": "Источник", "power_on": "Включить", "power_off": "Выключить",
    "hdmi": "HDMI", "hdmi_1": "HDMI 1", "hdmi_2": "HDMI 2", "hdmi_3": "HDMI 3",
    "computer": "Компьютер", "computer_1": "Компьютер 1", "computer_2": "Компьютер 2",
    "vga": "VGA", "video": "Видео", "composite": "Композитный вход",
    "s_video": "S-Video", "component": "Компонентный вход", "dvi": "DVI",
    "usb": "USB", "lan": "Сеть", "tv": "ТВ", "lightcast": "LightCast", "hdbaset": "HDBaseT",
    "source_info": "Об источнике", "info": "Информация", "home": "Домой", "help": "Справка",
    "auto": "Автонастройка", "freeze": "Стоп-кадр",
    "blank": "Погасить экран", "av_mute": "Выключить изображение и звук",
    "shutter": "Шторка объектива", "aspect": "Формат кадра",
    "keystone": "Трапеция", "keystone_up": "Трапеция +", "keystone_down": "Трапеция −",
    "zoom": "Масштаб", "zoom_up": "Масштаб +", "zoom_down": "Масштаб −",
    "magnify_up": "Увеличение изображения +", "magnify_down": "Увеличение изображения −",
    "focus": "Фокус", "focus_up": "Фокус +", "focus_down": "Фокус −",
    "focus_near": "Фокус ближе", "focus_far": "Фокус дальше",
    "position": "Сдвиг объектива", "picture": "Режим изображения",
    "eco": "Яркость / Eco", "brightness_up": "Яркость +", "brightness_down": "Яркость −",
    "dimming": "Яркость лампы", "overscan": "Обрезка краёв", "three_d": "3D",
    "mode": "Режим", "set": "Настройка", "custom": "Пользовательская кнопка",
    "page_up": "Страница вверх", "page_down": "Страница вниз",
    "play": "Воспроизвести", "pause": "Пауза", "stop": "Стоп",
    "previous": "Предыдущий", "next": "Следующий", "rewind": "Перемотка назад",
    "forward": "Перемотка вперёд", "channel_up": "Канал +", "channel_down": "Канал −",
    "sleep": "Сон", "timer": "Таймер", "favorite": "Избранное",
    **{f"digit_{i}": str(i) for i in range(10)},
}

MAP = {
    "MENU": "menu", "UP": "up", "LEFT": "left", "OK": "ok", "RIGHT": "right", "DOWN": "down",
    "BACK": "back", "EXIT": "exit", "INPUT": "source", "OFF": "power_off",
    "HOME": "home", "INFO": "info", "ZOOM_UP": "zoom_up", "ZOOM_DOWN": "zoom_down",
    "MODE": "mode", "SET": "set", "PLAY": "play", "PAUSE": "pause", "STOP": "stop",
    "PREVIOUS": "previous", "NEXT": "next", "REW": "rewind", "CH_UP": "channel_up",
    "CH_DOWN": "channel_down", "SLEEP": "sleep", "ENERGY_SAVE": "eco", "TIMER": "timer",
    "FAVORITE": "favorite", "TV": "tv", "BRIGHTNESS_UP": "brightness_up",
    "BRIGHTNESS_DOWN": "brightness_down",
}

ALIASES = {
    "menu": "menu;settings;setup;osd",
    "up": "up;arrow up;cursor up", "left": "left;arrow left;cursor left",
    "down": "down;arrow down;cursor down", "right": "right;arrow right;cursor right",
    "ok": "ok;enter;select;confirm",
    "back": "back;return", "exit": "exit;esc;escape",
    "source": "source;input;input select;source select",
    "power_on": "power on;poweron", "power_off": "power off;poweroff;off",
    "source_info": "source info", "info": "info;display info;display information;status",
    "computer": "computer;pc;rgb", "computer_1": "computer 1;pc 1",
    "computer_2": "computer 2;pc 2",
    "vga": "vga", "hdmi": "hdmi", "video": "video", "composite": "composite",
    "s_video": "s video;svideo", "component": "component;ypbpr", "dvi": "dvi", "usb": "usb",
    "lan": "lan;network", "tv": "tv", "lightcast": "lightcast", "hdbaset": "hdbaset;hd base t",
    "home": "home", "help": "help",
    "auto": "auto;auto sync;autosync;auto image;automatic;auto adjust;resync;re sync;auto setup",
    "freeze": "freeze;still", "blank": "blank;black screen;blank screen",
    "av_mute": "av mute;a v mute", "shutter": "shutter",
    "aspect": "aspect;aspect ratio;screen size;resize;ratio",
    "keystone": "keystone", "keystone_up": "keystone+;keystone up;+keystone",
    "keystone_down": "keystone-;keystone down;-keystone",
    "zoom": "zoom", "zoom_up": "zoom+;zoom up;zoom in;+zoom;screen enlarging",
    "zoom_down": "zoom-;zoom down;zoom out;-zoom;narrow screen",
    "magnify_up": "magnify+;magnify up;magnify in",
    "magnify_down": "magnify-;magnify down;magnify out",
    "focus": "focus", "focus_up": "focus+;focus up;+focus",
    "focus_down": "focus-;focus down;-focus", "focus_near": "focus near", "focus_far": "focus far",
    "position": "lens shift;position", "picture": "picture;picture mode;color mode;colour mode;preset;presets",
    "eco": "eco;energy save;energy saving;brightness mode",
    "brightness_up": "brightness+;+brightness;brightness up",
    "brightness_down": "brightness-;-brightness;brightness down",
    "dimming": "dimming", "overscan": "overscan", "three_d": "3d", "mode": "mode",
    "set": "set", "custom": "custom",
    "page_up": "page up;page+;pgup", "page_down": "page down;page-;pgdn",
    "play": "play", "pause": "pause", "stop": "stop", "previous": "previous;prev", "next": "next",
    "rewind": "rew;rewind", "forward": "ff;fast forward",
    "channel_up": "ch+;channel up", "channel_down": "ch-;channel down",
    "sleep": "sleep", "timer": "timer", "favorite": "favorite;favourite",
    **{f"hdmi_{i}": f"hdmi {i};hdmi{i}" for i in range(1,4)},
    **{f"digit_{i}": str(i) for i in range(10)},
}


def normalized(name):
    name = unicodedata.normalize("NFKC", name).strip().casefold()
    name = re.sub(r"[_/]+", " ", name)
    name = re.sub(r"(?:\s+r|\s+key)$", "", name)
    name = re.sub(r"(?<=\w)-(?=\w)", " ", name)
    return re.sub(r"\s+", " ", name)


BY_NAME = {normalized(n): k for k, s in ALIASES.items() for n in s.split(";")}


def manual_codes():
    # Values are the NEC command byte, in hex; fourth byte is the complement.
    # IN5148HD Computer: use 0x19 per its numeric columns and corroborating LightPro
    # table. The IN5148HD PDF's binary column has a typo for this one row.
    common = dict(menu=0x02, up=0x13, left=0x11, ok=0x32, right=0x12, down=0x14,
                  source=0x10, hdmi=0x71, auto=0x33, freeze=0x0e, av_mute=0x51,
                  keystone_up=0x20, keystone_down=0x21, aspect=0x34, picture=0x2c)
    gen = dict(common, vga=0x19, video=0x1a, eco=0x77, zoom_up=0x52, zoom_down=0x53)
    in5148 = dict(common, exit=0x50, power_on=0x3a, power_off=0x39, computer=0x19,
                  composite=0x72, s_video=0x73, lightcast=0x75, hdbaset=0x7a,
                  source_info=0x7c, home=0x7b, help=0x0a, blank=0x31, zoom_up=0x4a,
                  zoom_down=0x4b, magnify_up=0x52, magnify_down=0x53, focus_near=0x48,
                  focus_far=0x49, position=0x4c, page_up=0x24, page_down=0x25, custom=0x2b,
                  overscan=0x35, dimming=0x78, three_d=0x76)
    for profile, commands in (("manual-0", gen), ("manual-1", in5148)):
        yield profile, {k: f"NECext:874e:{v:02x}{255-v:02x}" for k, v in commands.items()}


def load_ir(file):
    records = {}
    for part in file.read_text(encoding="utf-8-sig").split("#"):
        data = dict(line.split(": ", 1) for line in part.splitlines() if ": " in line)
        if data.get("name"):
            records.setdefault(data["name"], data)
    return records


def payload(d):
    try:
        return encode(d)
    except (KeyError, ValueError, TypeError):
        return None


def supplement(file):
    key_map = json.loads(file.with_name("config.json").read_text()).get("key_map", {})
    data = load_ir(file)
    commands = {}
    for original, normalized_id in MAP.items():
        key = key_map.get(original, {})
        name = key.get("key_name", "")
        if key.get("type") == "SHA_256" and name in data:
            # Several upstream mapped buttons are paired to a generic catch-all
            # name, e.g. SHUTTER -> picture. Prefer literal semantics there.
            known_id = BY_NAME.get(normalized(name))
            if known_id in (None, normalized_id) and (signal := payload(data[name])):
                commands[normalized_id] = signal
    for name, code in data.items():
        generic = BY_NAME.get(normalized(name))
        if generic and generic not in commands and (signal := payload(code)):
            commands[generic] = signal
    power, down, mute, up = controls(file)
    # PWR can be an IRDB alias for a discrete command; don't add duplicates.
    basic = {power, down, mute, up}
    for key in ("power_on", "power_off"):
        if commands.get(key) in basic:
            commands.pop(key, None)
    if commands.get("back") and commands.get("back") == commands.get("exit"):
        commands.pop("exit")
    return commands


def catalog_keys(path):
    opener = gzip.open if path.suffix == ".gz" else open
    with opener(path, "rt", encoding="utf-8") as f:
        return {r[3] for line in f if (r := line.split("\t"))[0] == "Projector"}


def generate(root, catalog_path):
    known = catalog_keys(catalog_path)
    for key, commands in manual_codes():
        if key not in known:
            raise ValueError(f"Missing manufacturer catalog key: {key}")
        yield key, commands
    for model in sorted((root / "Projector").glob("*/*")):
        key = "Projector/" + model.parent.name + "/" + model.name
        if key not in known:
            continue
        for file in sorted(model.glob("*.ir")):
            try:
                # Match tools/catalog.py's profile selection.
                if controls(file)[0]:
                    yield key, supplement(file)
                    break
            except (KeyError, ValueError, OSError, TypeError):
                continue


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("upstream", type=Path)
    parser.add_argument("output", type=Path)
    parser.add_argument("--catalog", type=Path, default=Path("assets/catalog.tsv.gz"))
    args = parser.parse_args()
    root = args.upstream
    if not (root / "Projector").is_dir():
        parser.error("upstream must contain Projector/ (use the pinned database/categories)")
    rows, profile_count, brands = [], 0, set()
    for profile, commands in generate(root, args.catalog):
        if not commands:
            continue
        profile_count += 1
        brands.add(profile.split("/")[1] if "/" in profile else "Infocus")
        for key, label in KEYS.items():
            if key in commands:
                rows.append(f"{profile}\t{key}\t{label}\t{commands[key]}\n")
    if profile_count < 300 or len(rows) < 1500:
        sys.exit("Unexpectedly small projector supplement; check the pinned upstream and base catalog")
    asset = "".join(rows).encode("utf-8")
    if args.output.suffix == ".gz":
        with args.output.open("wb") as f, gzip.GzipFile(filename="", fileobj=f, mode="wb", mtime=0) as out:
            out.write(asset)
    else:
        args.output.write_bytes(asset)
    print(f"{profile_count} projector profiles / {len(brands)} brands / {len(rows)} supplemental commands")


if __name__ == "__main__":
    main()
