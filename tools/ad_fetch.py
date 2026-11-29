# Télécharge les enregistrements d'analyse des pubs d'une page filebin et les décompresse.
# Usage : python3 -I tools/ad_fetch.py <adresse de la page filebin> <dossier>
# Un dossier par enregistrement (déjà présent : pas retéléchargé). Rien n'est écrit dans le dépôt.
import json, os, re, sys, urllib.error, urllib.request, zipfile

page, out = sys.argv[1].rstrip("/"), sys.argv[2]
if not page.startswith("http"):
    page = "https://" + page
os.makedirs(out, exist_ok=True)


def listing(url):
    """Liste de la page ; une page fermée par filebin répond 404 (vide)."""
    request = urllib.request.Request(url, headers={"Accept": "application/json", "User-Agent": "curl/8.5.0"})
    try:
        return json.load(urllib.request.urlopen(request))
    except urllib.error.HTTPError as e:
        if e.code == 404:
            return {"bin": {"created_at": "fermée"}, "files": []}
        raise


def fetch(page):
    files = listing(page).get("files") or []
    for f in sorted(files, key=lambda f: f["filename"]):
        name = f["filename"]
        if not name.endswith(".zip"):
            continue
        folder = os.path.join(out, name[:-4])
        if os.path.isdir(folder):
            print("déjà là :", name)
            continue
        target = folder + ".zip"
        with urllib.request.urlopen(urllib.request.Request(page + "/" + name, headers={"User-Agent": "curl/8.5.0"})) as r, open(target, "wb") as w:
            while True:
                chunk = r.read(1 << 20)
                if not chunk:
                    break
                w.write(chunk)
        if os.path.getsize(target) != f["bytes"]:
            print("incomplet :", name)
            continue
        zipfile.ZipFile(target).extractall(folder)
        os.remove(target)
        info = open(os.path.join(folder, "info.txt"), encoding="utf-8").read().replace("\n", " | ")
        print("reçu :", name, "|", info)


# Page fermée par filebin (une semaine sans envoi) : l'appli passe à la suivante (« …-1 », « …-2 »…, 3.0.2).
# On les parcourt toutes, jusqu'à la première jamais utilisée.
match = re.fullmatch(r"(.*/nixtv-[a-z0-9]{12})(?:-(\d+))?", page)
base, number = (match.group(1), int(match.group(2) or 0)) if match else (page, 0)
while number < 100:
    current = base if number == 0 else f"{base}-{number}"
    if listing(current)["bin"].get("created_at", "").startswith("0001") and current != page:
        break
    print("page :", current.rsplit("/", 1)[-1])
    fetch(current)
    if not match:
        break
    number += 1
