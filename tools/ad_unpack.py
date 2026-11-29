#!/usr/bin/env python3
"""Remet en format brut les enregistrements compacts du Pi relais (ad_record_loop.py), pour AdReplayTool.

Usage : python3 -I tools/ad_unpack.py <dossier>   (chaque .tar du dossier est extrait, puis chaque enregistrement
contenant frames.mkv / small.mkv / audio.opus reçoit frames.gray, small.gray et audio.s16). Demande ffmpeg.
"""
import os, subprocess, sys, tarfile

root = sys.argv[1]
for name in sorted(os.listdir(root)):
    if name.endswith(".tar"):
        with tarfile.open(os.path.join(root, name)) as tar:
            tar.extractall(root, filter="data")
        os.remove(os.path.join(root, name))

for name in sorted(os.listdir(root)):
    folder = os.path.join(root, name)
    if not os.path.isdir(folder) or not os.path.exists(os.path.join(folder, "frames.mkv")):
        continue
    if os.path.exists(os.path.join(folder, "frames.gray")):
        continue
    for source, target, extra in (
        ("frames.mkv", "frames.gray", ["-f", "rawvideo", "-pix_fmt", "gray"]),
        ("small.mkv", "small.gray", ["-f", "rawvideo", "-pix_fmt", "gray"]),
        ("audio.opus", "audio.s16", ["-f", "s16le", "-ac", "1", "-ar", "11025"]),
    ):
        subprocess.run(["ffmpeg", "-v", "error", "-y", "-i", source] + extra + [target], cwd=folder, check=True)
    print("prêt :", name)
