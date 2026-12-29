"""Turns a meeting script into a two-sided test call.

Left = the phone's owner through the microphone, right = the other person as WhatsApp plays them.
Each side goes through a WhatsApp-like codec (Opus, 16 kHz, low rate) and gets room noise; with
--speaker the other person's voice also leaks into the microphone, as on speakerphone.
Usage: make_call.py script.tsv out.wav [--speaker] [--bn] [--seed N]
"""
import argparse, os, subprocess, sys, tempfile, json
import numpy as np, sherpa_onnx, soundfile as sf

TTS = os.environ.get("TTS_DIR", "local/tts")
ap = argparse.ArgumentParser()
ap.add_argument("script"); ap.add_argument("out")
ap.add_argument("--speaker", action="store_true"); ap.add_argument("--bn", action="store_true")
ap.add_argument("--me", type=int, default=24); ap.add_argument("--them", type=int, default=21)
ap.add_argument("--kbps", type=int, default=16); ap.add_argument("--loss", type=int, default=3)
ap.add_argument("--seed", type=int, default=7)
a = ap.parse_args()
rng = np.random.default_rng(a.seed)

if a.bn:
    d = f"{TTS}/vits-coqui-bn-custom_female"
    v = sherpa_onnx.OfflineTtsVitsModelConfig(model=f"{d}/model.onnx", tokens=f"{d}/tokens.txt")
else:
    d = f"{TTS}/vits-piper-en_US-libritts_r-medium"
    v = sherpa_onnx.OfflineTtsVitsModelConfig(model=f"{d}/en_US-libritts_r-medium.onnx", data_dir=f"{d}/espeak-ng-data", tokens=f"{d}/tokens.txt")
tts = sherpa_onnx.OfflineTts(sherpa_onnx.OfflineTtsConfig(model=sherpa_onnx.OfflineTtsModelConfig(vits=v, num_threads=4)))

def to16k(x, sr):
    n = int(len(x) * 16000 / sr)
    X = np.fft.rfft(x); Y = np.zeros(n // 2 + 1, complex); m = min(len(X), len(Y)); Y[:m] = X[:m]
    return np.fft.irfft(Y, n) * n / len(x)

turns = []; t = 0.8; prev_end = 0.0
lines = [l.rstrip("\n").split("\t") for l in open(a.script, encoding="utf-8") if l.strip() and not l.startswith("#")]
for who, text in lines:
    over = text.startswith("+"); text = text.lstrip("+")
    g = tts.generate(text, sid=0 if a.bn else (a.me if who == "me" else a.them), speed=1.0 + float(rng.uniform(-.06, .08)))
    x = to16k(np.asarray(g.samples, float), g.sample_rate); x *= .12 / (np.sqrt(np.mean(x**2)) + 1e-9)
    start = prev_end - .9 if over else prev_end + float(rng.uniform(.25, .9))
    turns.append((who, max(start, 0), x, text)); prev_end = turns[-1][1] + len(x) / 16000
total = int((prev_end + 1.5) * 16000)
sides = {"me": np.zeros(total), "them": np.zeros(total)}
for who, s, x, _ in turns:
    i = int(s * 16000); sides[who][i:i + len(x)] += x

def codec(x):
    with tempfile.TemporaryDirectory() as td:
        sf.write(f"{td}/a.wav", x, 16000)
        subprocess.run(["ffmpeg", "-loglevel", "error", "-y", "-i", f"{td}/a.wav", "-c:a", "libopus", "-b:a", f"{a.kbps}k", "-application", "voip", "-packet_loss", str(a.loss), f"{td}/b.ogg"], check=True)
        subprocess.run(["ffmpeg", "-loglevel", "error", "-y", "-i", f"{td}/b.ogg", "-ar", "16000", "-ac", "1", f"{td}/c.wav"], check=True)
        y, _ = sf.read(f"{td}/c.wav")
    return np.pad(y, (0, max(0, len(x) - len(y))))[:len(x)]

def room(n, level):
    w = rng.standard_normal(n); k = np.ones(24) / 24
    return level * (np.convolve(w, k, "same") * 3 + .25 * w)

them = codec(sides["them"] + room(total, .0015)); me = sides["me"] * .7 + room(total, .003)
if a.speaker:
    ir = np.zeros(1600); ir[int(.045 * 16000)] = .55
    for k in range(60): ir[rng.integers(720, 1600)] += float(rng.normal(0, .05))
    me = me + np.convolve(them, ir)[:total]
out = np.stack([np.clip(me, -1, 1), np.clip(them, -1, 1)], 1)
sf.write(a.out, out, 16000, subtype="PCM_16")
json.dump([dict(who=w, start=round(s, 2), end=round(s + len(x) / 16000, 2), text=t_) for w, s, x, t_ in turns], open(a.out + ".json", "w"), ensure_ascii=False, indent=0)
print(a.out, f"{total/16000:.0f} s", len(turns), "turns")
