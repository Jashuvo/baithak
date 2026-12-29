"""Word error rate, speed and memory of candidate speech models on a made test call. Usage: bench_asr.py model call.wav [threads]"""
import sys, json, time, resource, re, os
import numpy as np, soundfile as sf, sherpa_onnx as so, jiwer
name, wav = sys.argv[1], sys.argv[2]; th = int(sys.argv[3]) if len(sys.argv) > 3 else 2
M = os.environ.get("BAITHAK_MODELS", "local/models") + "/"
def f(d, *n): return [M + d + "/" + x for x in n]
base = resource.getrusage(resource.RUSAGE_SELF).ru_maxrss
R = so.OfflineRecognizer
if name == "moon":
    d = "sherpa-onnx-moonshine-base-en-quantized-2026-02-27"
    r = R.from_moonshine_v2(encoder=M+d+"/encoder_model.ort", decoder=M+d+"/decoder_model_merged.ort", tokens=M+d+"/tokens.txt", num_threads=th)
elif name in ("p110", "p06"):
    d = {"p110": "sherpa-onnx-nemo-parakeet_tdt_transducer_110m-en-36000-int8", "p06": "sherpa-onnx-nemo-parakeet-tdt-0.6b-v2-int8"}[name]
    r = R.from_transducer(encoder=M+d+"/encoder.int8.onnx", decoder=M+d+"/decoder.int8.onnx", joiner=M+d+"/joiner.int8.onnx", tokens=M+d+"/tokens.txt", num_threads=th, model_type="nemo_transducer")
elif name == "cohere":
    d = "sherpa-onnx-cohere-transcribe-2.0-nano-int8"
    r = R.from_cohere_transcribe(encoder=M+d+"/cohere-encoder.int8.onnx", decoder=M+d+"/cohere-decoder.int8.onnx", tokens=M+d+"/tokens.txt", language=os.environ.get("LANG_", "en"), num_threads=th)
elif name == "rumble":
    d = "sherpa-onnx-rumble-2-flash-int8-2026-12-04"
    r = R.from_qwen3_asr(conv_frontend=M+d+"/conv_frontend.onnx", encoder=M+d+"/encoder.int8.onnx", decoder=M+d+"/decoder.int8.onnx", tokenizer=M+d+"/tokenizer", num_threads=th)
elif name == "bn":
    d = "sherpa-onnx-streaming-zipformer-bn-vosk-2026-02-09"
    r = so.OnlineRecognizer.from_transducer(encoder=M+d+"/encoder.onnx", decoder=M+d+"/decoder.onnx", joiner=M+d+"/joiner.onnx", tokens=M+d+"/tokens.txt", num_threads=th, decoding_method=os.environ.get("DEC", "greedy_search"))
x, _ = sf.read(wav, dtype="float32"); turns = json.load(open(wav + ".json"))
norm = lambda s: re.sub(r"\s+", " ", re.sub(r"[^\w\s\u0980-\u09ff']", " ", s.lower())).strip()
ref, hyp, dt, dur = [], [], 0, 0
for t in turns:
    c = 0 if t["who"] == "me" else 1; a = int(max(0, t["start"] - .2) * 16000); b = int((t["end"] + .3) * 16000); s = x[a:b, c]
    q = time.time(); st = r.create_stream(); st.accept_waveform(16000, s)
    if name == "bn":
        st.accept_waveform(16000, np.zeros(8000, "float32")); st.input_finished()
        while r.is_ready(st): r.decode_stream(st)
        h = r.get_result(st)
    else:
        if os.environ.get("FORCE"): st.set_option("language", os.environ["FORCE"])
        r.decode_stream(st); h = re.sub(r"^language [A-Za-z]+[।.\\s]*", "", st.result.text)
    dt += time.time() - q; dur += len(s) / 16000; ref.append(norm(t["text"]) or "-"); hyp.append(norm(h))
    if "-v" in sys.argv: print(t["who"], "|", h)
w = jiwer.process_words(ref, hyp)
print(f"{name:7s} WER {100*w.wer:5.1f}%  sub {w.substitutions} del {w.deletions} ins {w.insertions}  RTF {dt/dur:.3f} ({th} threads)  RAM +{(resource.getrusage(resource.RUSAGE_SELF).ru_maxrss-base)/1024:.0f} MB")
