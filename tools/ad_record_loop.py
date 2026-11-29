#!/usr/bin/env python3
"""Enregistre sans fin des directs publics qui annoncent leurs pubs (RMC Story, RMC Life…) et envoie chaque heure sur filebin.

Fait tourner sur le Pi relais (rien ne passe par l'abonnement de l'utilisateur) : vérité de référence (repères SCTE de la
liste HLS, tags.tsv) pour noter la détection des pubs avec AdReplayTool, sans relevé à l'œil.

Usage : python3 -I tools/ad_record_loop.py <page filebin> <dossier de travail> <nom>=<adresse .m3u8> [...]
Chaque heure et chaque chaîne : un dossier « <nom>_<AAAA-MM-JJ_HH-MM> » enregistré par ad_record.py en mode compact
(AD_COMPACT=1), mis en .tar et envoyé sur https://filebin.net/<page>/ ; supprimé du Pi quand filebin confirme la taille.
Page fermée par filebin (une semaine sans envoi, 405) : page suivante « <page>-1 », « -2 »… (comme l'appli).
Les adresses des pages ne vont jamais dans le dépôt (public). Arrêt : tuer le processus.
"""
import json, os, re, subprocess, sys, tarfile, time, urllib.error, urllib.request

page, work = sys.argv[1], os.path.expanduser(sys.argv[2])
channels = [arg.split("=", 1) for arg in sys.argv[3:]]
recorder = os.path.join(os.path.dirname(os.path.abspath(__file__)), "ad_record.py")
os.makedirs(work, exist_ok=True)
log = open(os.path.join(work, "boucle.log"), "a")


def note(text):
    log.write(time.strftime("%Y-%m-%d %H:%M:%S ") + text + "\n")
    log.flush()


def next_page(name):
    match = re.fullmatch(r"(.*)-(\d+)", name)
    return f"{match.group(1)}-{int(match.group(2)) + 1}" if match and len(match.group(2)) < 4 else name + "-1"


def upload(folder):
    """Envoie le dossier en .tar ; vrai si filebin a reçu toute la taille."""
    global page
    archive = folder + ".tar"
    with tarfile.open(archive, "w") as tar:
        tar.add(folder, arcname=os.path.basename(folder))
    size = os.path.getsize(archive)
    for _ in range(5):
        request = urllib.request.Request(
            f"https://filebin.net/{page}/{os.path.basename(archive)}", data=open(archive, "rb").read(), method="POST",
            headers={"Content-Type": "application/x-tar", "User-Agent": "curl/8.5.0", "Accept": "application/json"})
        try:
            answer = json.load(urllib.request.urlopen(request, timeout=600))
            received = answer.get("file", {}).get("bytes")
            if received == size:
                os.remove(archive)
                subprocess.run(["rm", "-rf", folder])
                note(f"envoyé {os.path.basename(archive)} ({size} octets) sur {page}")
                return True
            note(f"taille reçue {received} au lieu de {size}")
        except urllib.error.HTTPError as e:
            if e.code == 405:
                page = next_page(page)
                note(f"page fermée par filebin : suivante {page}")
                continue
            note(f"envoi refusé ({e.code})")
        except Exception as e:  # réseau : nouvel essai plus tard
            note(f"envoi raté : {e}")
        time.sleep(60)
    return False


def pending():
    """Dossiers terminés pas encore envoyés (un envoi raté est refait à l'heure suivante)."""
    for name in sorted(os.listdir(work)):
        path = os.path.join(work, name)
        if os.path.isdir(path) and os.path.exists(os.path.join(path, "fini")):
            yield path


while True:
    stamp = time.strftime("%Y-%m-%d_%H-%M")
    running = []
    for name, url in channels:
        folder = os.path.join(work, f"{name}_{stamp}")
        os.makedirs(folder, exist_ok=True)
        proc = subprocess.Popen([sys.executable, "-I", recorder, url, folder, "1"], env={**os.environ, "AD_COMPACT": "1"})
        running.append((folder, proc))
    note(f"enregistrement {stamp} : {', '.join(name for name, _ in channels)}")
    for folder, proc in running:
        proc.wait()
        open(os.path.join(folder, "fini"), "w").close()
    for folder in pending():
        upload(folder)
