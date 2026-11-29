#!/bin/bash
# Système automatique de NixTV sur le Pi relais (demande de l'utilisateur du 29/11/2026 : « je veux vraiment un système
# automatique »). Lancé par la crontab de l'utilisateur nix (lignes dans tools/pi/crontab.txt) :
#   rmc     : relance l'enregistrement continu de RMC Story / RMC Life (tools/ad_record_loop.py) s'il ne tourne plus ;
#   start   : lance l'enregistrement automatique des pubs sur la Fire TV, seulement si personne ne s'en sert ;
#   stop    : l'arrête le matin ;
#   update  : installe la dernière version de NixTV publiée sur GitHub sur chaque télé qui ne la lit pas en ce moment.
# Les télés sont trouvées par `adb devices -l` (Fire TV : modèle « AFT… ») : aucune adresse n'est écrite ici (dépôt public).
# Page filebin des enregistrements RMC : fichier ~/.config/nixtv/rmc_page (une ligne), hors du dépôt.
# Journal : ~/.local/state/nixtv/auto.log. Rien n'est jamais désinstallé ni effacé (adb install -r garde les données).
set -u
# Cron ne donne qu'un PATH réduit : ffmpeg peut être installé sans sudo dans ~/.local/bin (version autonome).
export PATH="$HOME/.local/bin:/usr/local/bin:/usr/bin:/bin:$PATH"
REPO="$(cd "$(dirname "$0")/../.." && pwd)"
STATE="$HOME/.local/state/nixtv"
mkdir -p "$STATE"
LOG="$STATE/auto.log"
APP=tv.nextv.app

log() { echo "$(date '+%F %T') $*" >> "$LOG"; }

# Numéros de série ADB des télés (Fire TV, puis les autres).
firetvs() { adb devices -l | awk '$2 == "device" && /model:AFT/ { print $1 }'; }
all_tvs() { adb devices -l | awk '$2 == "device" { print $1 }'; }

# Appli au premier plan (paquet), « asleep » si l'écran est en veille.
foreground() {
  local serial=$1
  if adb -s "$serial" shell dumpsys power | grep -q "mWakefulness=Asleep"; then echo asleep; return; fi
  adb -s "$serial" shell dumpsys window | grep -m1 -E "mCurrentFocus" | sed -E 's/.* ([a-zA-Z0-9_.]+)\/.*/\1/'
}

# Personne ne s'en sert : en veille, ou sur l'accueil d'Amazon / d'Android.
idle() {
  case "$(foreground "$1")" in
    asleep|com.amazon.tv.launcher|com.amazon.firebat|*launcher*|*projectivy*) return 0 ;;
    *) return 1 ;;
  esac
}

case "${1:-}" in
  rmc)
    command -v ffmpeg >/dev/null || { log "rmc : ffmpeg manque (sudo apt install -y ffmpeg, ou version autonome dans ~/.local/bin)"; exit 1; }
    pgrep -f ad_record_loop.py >/dev/null && exit 0
    page="$(cat "$HOME/.config/nixtv/rmc_page" 2>/dev/null)"
    [ -n "$page" ] || { log "rmc : pas de page filebin dans ~/.config/nixtv/rmc_page"; exit 1; }
    cd "$REPO" && setsid nohup python3 -I tools/ad_record_loop.py "$page" "$HOME/rmc" \
      rmc-story=https://d15aro46bnpfm8.cloudfront.net/v1/master/3722c60a815c199d9c0ef36c5b73da68a62b09d1/cc-fqkqiax1078up/RMC_Story_FR.m3u8 \
      rmc-life=https://d3dcdjv6dx07iz.cloudfront.net/v1/master/3722c60a815c199d9c0ef36c5b73da68a62b09d1/cc-eaaww2dyp3iih/RMC_Life_FR.m3u8 \
      >/dev/null 2>&1 &
    log "rmc : enregistrement continu relancé"
    ;;
  start)
    for tv in $(firetvs); do
      if ! idle "$tv"; then log "start : $tv utilisée ($(foreground "$tv")), rien lancé"; continue; fi
      adb -s "$tv" shell input keyevent KEYCODE_WAKEUP
      sleep 5
      adb -s "$tv" shell am start -n "$APP/.MainActivity" --es nixtv_analyse start >/dev/null
      log "start : enregistrement automatique lancé sur $tv"
    done
    ;;
  stop)
    for tv in $(firetvs); do
      [ "$(foreground "$tv")" = "$APP" ] || continue
      adb -s "$tv" shell am start -n "$APP/.MainActivity" --es nixtv_analyse stop >/dev/null
      sleep 10
      adb -s "$tv" shell input keyevent KEYCODE_SLEEP
      log "stop : enregistrement arrêté sur $tv, mise en veille"
    done
    ;;
  update)
    latest="$(curl -fsS -m 30 https://api.github.com/repos/Dayti-0/NexTV/releases/latest | python3 -c 'import json,sys; print(json.load(sys.stdin)["tag_name"].lstrip("v"))')" || exit 1
    for tv in $(all_tvs); do
      installed="$(adb -s "$tv" shell dumpsys package $APP | grep -m1 versionName | sed 's/.*versionName=//' | tr -d '\r')"
      [ "$installed" = "$latest" ] && continue
      newer="$(printf '%s\n%s\n' "$installed" "$latest" | sort -V | tail -1)"
      [ "$newer" = "$latest" ] || continue
      if ! idle "$tv" && [ "$(foreground "$tv")" = "$APP" ]; then log "update : $tv lit NixTV, mise à jour remise"; continue; fi
      abi="$(adb -s "$tv" shell getprop ro.product.cpu.abi | tr -d '\r')"
      case "$abi" in arm64-v8a|armeabi-v7a) ;; *) abi="" ;; esac
      file="NexTV-v$latest${abi:+.$abi}.apk"
      dir="$STATE/apk"; mkdir -p "$dir"
      base="https://github.com/Dayti-0/NexTV/releases/download/v$latest"
      curl -fsSL -m 600 -o "$dir/$file" "$base/$file" && curl -fsSL -m 60 -o "$dir/$file.sha256" "$base/$file.sha256" || { log "update : téléchargement de $file raté"; continue; }
      want="$(cut -d' ' -f1 < "$dir/$file.sha256")"; got="$(sha256sum "$dir/$file" | cut -d' ' -f1)"
      [ "$want" = "$got" ] || { log "update : empreinte de $file fausse, pas installé"; continue; }
      if adb -s "$tv" install -r "$dir/$file" >/dev/null 2>&1; then log "update : $tv $installed → $latest"; else log "update : installation sur $tv ratée"; fi
    done
    find "$STATE/apk" -name '*.apk*' -mtime +3 -delete 2>/dev/null
    ;;
  *)
    echo "usage : $0 rmc|start|stop|update" >&2; exit 2 ;;
esac
