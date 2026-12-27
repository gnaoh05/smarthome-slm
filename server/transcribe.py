import os, warnings
os.environ["HF_HUB_DISABLE_SYMLINKS_WARNING"] = "1"
os.environ["HF_HUB_VERBOSITY"] = "error"
warnings.filterwarnings("ignore")

import json
import re
import sys
import av
import numpy as np
from faster_whisper import WhisperModel

sys.stdout.reconfigure(encoding="utf-8")

SR = 16000
FRAME_LEN = 1024  # 64 ms
HOP = 320         # 20 ms
HOP_SEC = HOP / SR
MIN_LAG = SR // 320  # 320 Hz
MAX_LAG = SR // 75   # 75 Hz
PAUSE_MIN_SEC = 0.25

SMARTHOME_PROMPT = (
    "SmartHome: phòng vệ sinh, nhà vệ sinh, nhà tắm, phòng tắm, hơi bí, ngột ngạt, ẩm thấp, mùi hôi, nhiều khói, dầu mỡ, "
    "quạt thông gió, quạt hút mùi, quạt, tivi, loa, bình nóng lạnh, máy nước nóng, chói nắng, tối om, lạnh run, hầm nóng, oi bức, "
    "buồn đi vệ sinh, tắm nước nóng, đi ngủ, khóa cửa, cửa nhà, ông bà, trẻ nhỏ, bị ngã. "
    "Tôi muốn bật/tắt đèn, điều hòa, quạt, tivi/loa, rèm, bếp, bình nóng lạnh, khóa cửa ở phòng khách, phòng ngủ, phòng bếp, "
    "phòng làm việc, cửa nhà, phòng vệ sinh."
)


def empty_result(text: str = "") -> dict:
    return {
        "text": text,
        "f0_hz": 0.0,
        "pitch": "không rõ",
        "pitch_variation": "không rõ",
        "timbre": "không rõ",
        "energy": "không rõ",
        "speaking_rate": "không rõ",
        "hesitation": "không",
        "non_verbal": "không",
        "duration_sec": 0.0,
        "rms_db": -60.0,
        "syllables_per_sec": 0.0,
        "pause_ratio": 0.0,
    }


def load_audio_mono_16k(audio_path: str) -> np.ndarray:
    chunks = []
    with av.open(audio_path) as container:
        if not container.streams.audio:
            return np.zeros(0, dtype=np.float32)
        resampler = av.AudioResampler(format="fltp", layout="mono", rate=SR)
        for frame in container.decode(audio=0):
            for out_frame in resampler.resample(frame):
                chunks.append(out_frame.to_ndarray().reshape(-1))
        for out_frame in resampler.resample(None):
            chunks.append(out_frame.to_ndarray().reshape(-1))
    if not chunks:
        return np.zeros(0, dtype=np.float32)
    return np.concatenate(chunks).astype(np.float32)


def extract_acoustics(audio: np.ndarray) -> dict:
    defaults = {
        "f0_hz": 0.0,
        "pitch": "không rõ",
        "pitch_variation": "không rõ",
        "timbre": "không rõ",
        "energy": "không rõ",
        "rms_db": -60.0,
        "trimmed_sec": 0.0,
        "voiced_sec": 0.0,
        "pause_ratio": 0.0,
    }
    if len(audio) < FRAME_LEN:
        return defaults

    # Bù suy giảm biên của cửa sổ Hanning khi tính tự tương quan F0
    win = np.hanning(FRAME_LEN).astype(np.float32)
    win_corr = np.correlate(win, win, mode="full")[FRAME_LEN - 1 :]
    win_norm = np.maximum(win_corr / win_corr[0], 1e-6)
    freqs = np.fft.rfftfreq(FRAME_LEN, 1.0 / SR)

    starts = range(0, len(audio) - FRAME_LEN + 1, HOP)
    frame_rms = []
    frame_dbs = []
    for s in starts:
        seg = audio[s : s + FRAME_LEN]
        rms = float(np.sqrt(np.mean(seg ** 2)))
        frame_rms.append(rms)
        frame_dbs.append(20.0 * np.log10(max(rms, 1e-6)))

    frame_rms = np.array(frame_rms, dtype=np.float32)
    frame_dbs = np.array(frame_dbs, dtype=np.float32)

    peak_db = float(np.percentile(frame_dbs, 95))
    if peak_db < -42.0:
        return defaults

    noise_floor_db = float(np.percentile(frame_dbs, 15))
    active_thresh_db = min(peak_db - 10.0, max(-46.0, noise_floor_db + 8.0))
    active_mask = frame_dbs > active_thresh_db
    active_idx = np.where(active_mask)[0]
    if len(active_idx) == 0:
        return defaults

    # Thời lượng nói sau khi cắt lặng đầu/cuối và thời gian phát âm (bỏ khoảng nghỉ >= 0.25s)
    span_frames = int(active_idx[-1] - active_idx[0] + 1)
    gaps = active_idx[1:] - active_idx[:-1] - 1
    long_pause_frames = int(sum(g for g in gaps if g * HOP_SEC >= PAUSE_MIN_SEC))
    trimmed_sec = span_frames * HOP_SEC
    voiced_sec = max(0.3, (span_frames - long_pause_frames) * HOP_SEC)
    pause_ratio = long_pause_frames / max(1, span_frames)

    # Năng lượng RMS chỉ tính trên các frame thực sự có tiếng
    active_rms = frame_rms[active_mask]
    rms_db = float(20.0 * np.log10(max(float(np.sqrt(np.mean(active_rms ** 2))), 1e-6)))
    if rms_db < -32.0:
        energy_lbl = "nhỏ/yếu"
    elif rms_db > -14.0:
        energy_lbl = "to/mạnh"
    else:
        energy_lbl = "vừa phải"

    # Trích xuất F0 và âm sắc CHỈ trên frame hữu thanh rõ
    f0_vals = []
    high_energy_ratios = []
    for idx in active_idx:
        s = int(idx) * HOP
        seg = audio[s : s + FRAME_LEN]
        seg_w = (seg - float(np.mean(seg))) * win
        corr = np.correlate(seg_w, seg_w, mode="full")[FRAME_LEN - 1 :]
        if corr[0] <= 1e-8:
            continue
        norm_corr = (corr / corr[0]) / win_norm
        search = norm_corr[MIN_LAG:MAX_LAG]
        peak_lag = int(np.argmax(search) + MIN_LAG)
        if norm_corr[peak_lag] > 0.50:
            f0_vals.append(SR / peak_lag)
            spec = np.abs(np.fft.rfft(seg_w))
            total_spec = float(np.sum(spec)) + 1e-8
            high_energy_ratios.append(float(np.sum(spec[freqs > 2000])) / total_spec)

    if len(f0_vals) >= 3:
        f0_arr = np.array(f0_vals, dtype=np.float32)
        raw_med = float(np.median(f0_arr))
        clean = f0_arr[(f0_arr >= 0.55 * raw_med) & (f0_arr <= 1.8 * raw_med)]
        if len(clean) >= 3:
            f0_arr = clean
        med_f0 = float(np.median(f0_arr))
        q25, q75 = np.percentile(f0_arr, [25, 75])
        iqr_st = float(12.0 * np.log2(q75 / q25)) if q25 > 0 else 0.0

        pitch_lbl = "thấp" if med_f0 < 105 else ("cao" if med_f0 > 185 else "trung bình")
        var_lbl = "đều đều" if iqr_st < 1.8 else ("biến thiên mạnh" if iqr_st > 4.5 else "bình thường")
    elif f0_vals:
        med_f0 = float(np.median(f0_vals))
        pitch_lbl = "thấp" if med_f0 < 105 else ("cao" if med_f0 > 185 else "trung bình")
        var_lbl = "không rõ"
    else:
        med_f0 = 0.0
        pitch_lbl = "không rõ"
        var_lbl = "không rõ"

    if high_energy_ratios:
        avg_high = float(np.mean(high_energy_ratios))
        timbre_lbl = "khàn/hụt hơi" if avg_high < 0.08 else ("gắt/căng" if avg_high > 0.36 else "trong rõ")
    else:
        timbre_lbl = "không rõ"

    return {
        "f0_hz": round(med_f0, 1),
        "pitch": pitch_lbl,
        "pitch_variation": var_lbl,
        "timbre": timbre_lbl,
        "energy": energy_lbl,
        "rms_db": round(rms_db, 1),
        "trimmed_sec": round(trimmed_sec, 2),
        "voiced_sec": round(voiced_sec, 2),
        "pause_ratio": round(pause_ratio, 3),
    }


def classify_rate_and_hesitation(text: str, ac: dict) -> tuple[str, str, float]:
    words = re.findall(r"[^\W\d_]+|\d+", text, flags=re.UNICODE)
    if not words or ac["voiced_sec"] <= 0:
        return "không rõ", "không", 0.0
    sps = len(words) / ac["voiced_sec"]
    if sps < 2.8:
        rate_lbl = "chậm"
    elif sps > 5.6:
        rate_lbl = "nhanh/dồn dập"
    else:
        rate_lbl = "bình thường"

    if len(words) >= 3 and ac["trimmed_sec"] >= 0.8:
        if ac["pause_ratio"] > 0.38:
            hes_lbl = "nhiều"
        elif ac["pause_ratio"] > 0.20:
            hes_lbl = "vừa"
        else:
            hes_lbl = "không"
    else:
        hes_lbl = "không"

    return rate_lbl, hes_lbl, round(sps, 2)


def main():
    if len(sys.argv) < 2:
        print(json.dumps(empty_result(), ensure_ascii=False))
        return

    audio_path = sys.argv[1]
    audio = load_audio_mono_16k(audio_path)
    if len(audio) < FRAME_LEN:
        print(json.dumps(empty_result(), ensure_ascii=False))
        return

    ac = extract_acoustics(audio)
    # Avoid loading Whisper for a silent recording and keep its schema values neutral.
    if ac["trimmed_sec"] <= 0.0:
        print(json.dumps(empty_result(), ensure_ascii=False))
        return

    model = WhisperModel("small", device="cpu", compute_type="int8")
    segments, _ = model.transcribe(
        audio,
        language="vi",
        beam_size=3,
        vad_filter=True,
        initial_prompt=SMARTHOME_PROMPT,
    )
    kept_segments = [
        seg.text.strip()
        for seg in segments
        if seg.text.strip() and getattr(seg, "no_speech_prob", 0.0) < 0.7
    ]
    text = " ".join(kept_segments).strip()
    rate_lbl, hes_lbl, sps = classify_rate_and_hesitation(text, ac)

    print(json.dumps({
        "text": text,
        "f0_hz": ac["f0_hz"],
        "pitch": ac["pitch"],
        "pitch_variation": ac["pitch_variation"],
        "timbre": ac["timbre"],
        "energy": ac["energy"],
        "speaking_rate": rate_lbl,
        "hesitation": hes_lbl,
        "non_verbal": "không",
        "duration_sec": ac["trimmed_sec"],
        "rms_db": ac["rms_db"],
        "syllables_per_sec": sps,
        "pause_ratio": ac["pause_ratio"],
    }, ensure_ascii=False))


if __name__ == "__main__":
    main()
