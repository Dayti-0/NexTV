#!/usr/bin/env python3
"""Vérité exacte des pages de pub d'un enregistrement de la télé, tirée de l'enregistrement du Pi relais sur la même chaîne.

Le Pi enregistre sans arrêt le direct public de RMC Story et de RMC Life (tools/ad_record_loop.py), dont la liste HLS
annonce chaque page de pub (tags.tsv). Quand l'enregistrement automatique de la télé passe sur l'une de ces chaînes
(l'appli y va une fois sur deux, PlayerViewModel.REFERENCE_KEYS), ce script recale les deux enregistrements par le son
(le flux du fournisseur a quelques dizaines de secondes de retard ou d'avance sur le direct public) et écrit
« <enregistrement>.truth.tsv » (pages de pub en secondes de l'horloge de l'enregistrement de la télé), puis
AdDeviceReplayTool note la détection comme d'habitude, sans relevé à l'œil.

Usage : python3 -I tools/ad_reference.py <dossier des enregistrements de la télé> <dossier des enregistrements du Pi>
(ceux du Pi remis en format brut par tools/ad_unpack.py). Un .truth.tsv déjà écrit à la main n'est jamais remplacé.
"""
import datetime, math, os, re, struct, sys

device_root, pi_root = sys.argv[1], sys.argv[2]
CHANNELS = {"rmc story": "rmc-story", "rmc life": "rmc-life"}
MAX_LAG = 240  # secondes cherchées de part et d'autre
RATE = 11025


def parse_time(text):
    return datetime.datetime.fromisoformat(text.replace("Z", "+00:00")).timestamp()


def pi_recording(folder):
    """Enregistrement du Pi : (heure murale de début, sonie par seconde, pages de pub en secondes de l'enregistrement)."""
    tags = [line.rstrip("\n").split("\t", 1) for line in open(os.path.join(folder, "tags.tsv"), encoding="utf-8") if "\t" in line]
    tags = [(float(t), tag) for t, tag in tags]
    pdt = next(((t, parse_time(tag.split(":", 1)[1])) for t, tag in tags if tag.startswith("#EXT-X-PROGRAM-DATE-TIME:")), None)
    if pdt is None:
        return None
    wall_start = pdt[1] - pdt[0]
    pages, open_at = [], None
    for t, tag in tags:
        if tag.startswith("#EXT-X-DATERANGE") and "SCTE35-OUT" in tag:
            attrs = dict(re.findall(r'([A-Z0-9-]+)=("[^"]*"|[^,]*)', tag.split(":", 1)[1]))
            start = attrs.get("START-DATE", "").strip('"')
            length = attrs.get("DURATION") or attrs.get("PLANNED-DURATION")
            if start and length:
                begin = parse_time(start) - wall_start
                pages.append((begin, begin + float(length)))
        elif tag.startswith("#EXT-X-CUE-OUT"):
            length = re.search(r"[\d.]+", tag.split(":", 1)[1]) if ":" in tag else None
            if length:
                pages.append((t, t + float(length.group())))
            else:
                open_at = t
        elif tag.startswith("#EXT-X-CUE-IN") and open_at is not None:
            pages.append((open_at, t))
            open_at = None
    raw = open(os.path.join(folder, "audio.s16"), "rb").read()
    loud = []
    for second in range(len(raw) // (2 * RATE)):
        chunk = struct.unpack_from(f"<{RATE}h", raw, second * 2 * RATE)
        energy = sum(s * s for s in chunk[::7]) / len(chunk[::7]) / 32768.0 ** 2
        loud.append(10 * math.log10(energy + 1e-12))
    # Pages qui se recouvrent (annonce répétée) : réunies.
    merged = []
    for begin, end in sorted(pages):
        if merged and begin <= merged[-1][1] + 1:
            merged[-1] = (merged[-1][0], max(merged[-1][1], end))
        else:
            merged.append((begin, end))
    return wall_start, loud, merged


def device_recording(folder):
    """Enregistrement de la télé : (heure murale de l'horloge 0, sonie par seconde d'horloge, tronçons par chaîne)."""
    info = dict(line.split("=", 1) for line in open(os.path.join(folder, "info.txt"), encoding="utf-8").read().splitlines() if "=" in line)
    events = []
    for line in open(os.path.join(folder, "events.tsv"), encoding="utf-8"):
        parts = line.rstrip("\n").split("\t")
        if len(parts) >= 3 and parts[0].isdigit():
            events.append((int(parts[0]), parts[1], parts[2]))
    if not events:
        return None
    start = events[0][0]
    clock0 = parse_time(info["debut"].replace("+0100", "+01:00").replace("+0200", "+02:00")) - start / 1000
    # Sonie : tranches (carré moyen, durée) mises bout à bout depuis le premier événement, comme AdDeviceReplayTool.
    data = open(os.path.join(folder, "levels.bin"), "rb").read()
    loud, clock, acc, acc_ms = {}, start, 0.0, 0
    for offset in range(0, len(data) - 5, 6):
        square, duration = struct.unpack_from(">fh", data, offset)
        acc += square * duration
        acc_ms += duration
        clock += duration
        if acc_ms >= 1000:
            loud[clock // 1000] = 10 * math.log10(acc / acc_ms + 1e-12)
            acc, acc_ms = 0.0, 0
    # Tronçons : chaîne notée par l'appareil, jusqu'au changement suivant.
    marks = [(t, name) for t, what, name in events if what == "chaine"]
    stretches = []
    for i, (t, name) in enumerate(marks):
        end = marks[i + 1][0] if i + 1 < len(marks) else clock
        stretches.append((t / 1000, end / 1000, name))
    return clock0, loud, stretches


def best_lag(device_loud, pi_loud, guess, begin, end):
    """Décalage (secondes d'horloge de la télé → secondes de l'enregistrement du Pi) qui superpose le mieux les deux sons."""
    seconds = [s for s in range(int(begin), int(end)) if s in device_loud]
    best, best_score = None, -2.0
    for lag in range(int(guess) - MAX_LAG, int(guess) + MAX_LAG + 1):
        pairs = [(device_loud[s], pi_loud[s + lag]) for s in seconds if 0 <= s + lag < len(pi_loud)]
        if len(pairs) < max(60, len(seconds) // 2):
            continue
        xs, ys = zip(*pairs)
        mx, my = sum(xs) / len(xs), sum(ys) / len(ys)
        sx = math.sqrt(sum((x - mx) ** 2 for x in xs)) or 1
        sy = math.sqrt(sum((y - my) ** 2 for y in ys)) or 1
        score = sum((x - mx) * (y - my) for x, y in pairs) / (sx * sy)
        if score > best_score:
            best, best_score = lag, score
    return best, best_score


pis = []
for name in sorted(os.listdir(pi_root)):
    folder = os.path.join(pi_root, name)
    if os.path.isdir(folder) and os.path.exists(os.path.join(folder, "audio.s16")) and os.path.exists(os.path.join(folder, "tags.tsv")):
        recording = pi_recording(folder)
        if recording:
            pis.append((name.split("_")[0], name, recording))

for name in sorted(os.listdir(device_root)):
    folder = os.path.join(device_root, name)
    if not os.path.isdir(folder) or not os.path.exists(os.path.join(folder, "events.tsv")):
        continue
    truth_file = folder.rstrip("/") + ".truth.tsv"
    if os.path.exists(truth_file):
        continue
    device = device_recording(folder)
    if not device:
        continue
    clock0, device_loud, stretches = device
    lines, other_channels = [], False
    for begin, end, channel in stretches:
        key = next((v for k, v in CHANNELS.items() if k in channel.lower()), None)
        if key is None:
            other_channels = True
            continue
        for _, pi_name, (wall_start, pi_loud, pages) in pis:
            if not pi_name.startswith(key):
                continue
            guess = clock0 - wall_start  # recording time of the Pi = device clock + guess
            if begin + guess > len(pi_loud) or end + guess < 0:
                continue
            lag, score = best_lag(device_loud, pi_loud, guess, begin, end)
            if lag is None or score < 0.5:
                print(f"{name} : {channel} non recalé sur {pi_name} (ressemblance {score:.2f})")
                continue
            print(f"{name} : {channel} recalé sur {pi_name}, décalage {lag - guess:+.0f} s (ressemblance {score:.2f})")
            for page_begin, page_end in pages:
                b, e = max(page_begin - lag, begin), min(page_end - lag, end)
                if e > b:
                    lines.append((b, e))
    if lines and not other_channels:
        with open(truth_file, "w") as out:
            for b, e in sorted(lines):
                out.write(f"{b:.0f}\t{e:.0f}\n")
        print(f"{name} : vérité écrite ({len(lines)} pages)")
    elif lines:
        # Autres chaînes dans le même fichier : la vérité ne couvre que les tronçons RMC, à compléter à l'œil.
        with open(folder.rstrip("/") + ".rmc.tsv", "w") as out:
            for b, e in sorted(lines):
                out.write(f"{b:.0f}\t{e:.0f}\n")
        print(f"{name} : pages des tronçons RMC dans {name}.rmc.tsv (le reste du fichier est à relever à l'œil)")
