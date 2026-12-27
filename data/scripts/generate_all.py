"""Sinh dữ liệu JSONL qua API tương thích OpenAI, tự đếm và sinh bù phần còn thiếu."""
from __future__ import annotations

import argparse
import itertools
import json
import os
import random
import sys
import threading
import time
import unicodedata
import urllib.error
import urllib.request
from collections import Counter
from concurrent.futures import ThreadPoolExecutor, as_completed

from matrix import (
    ACOUSTIC_LOCKS,
    PROJECT_ROOT,
    SCENARIO_TYPES,
    find_banned_word,
    sample_seed_context,
)
from clean_and_split import DATA_DIR, load_clean, utterance_key, weak_class_violation

from pydantic import ValidationError
from server.schemas import ALLOWED_USER_STATES, DatasetSample

SCENARIOS = {"dong_nhat": 0.48, "mau_thuan_ham_y": 0.37, "thieu_du_kien": 0.15}
TARGETS = {"test": (35, 25), "val": (35, 25), "train": (200, 130)}  # (mỗi lớp, thieu_thong_tin)
MAX_WORKERS = 4
BATCH_SIZE = 5
TIMEOUT = 45
HTTP_RETRIES = 3
MAX_ROUNDS = 8

WRITE_LOCK = threading.Lock()
STOP = threading.Event()
ID_COUNTER = itertools.count()
RUN_STAMP = int(time.time())


def log(message: str) -> None:
    print(message, flush=True)


# ---------------------------------------------------------------------------
# Cấu hình & API
# ---------------------------------------------------------------------------
def load_env() -> None:
    path = PROJECT_ROOT / ".env"
    if not path.exists():
        return
    for line in path.read_text(encoding="utf-8-sig").splitlines():
        line = line.strip()
        if not line or line.startswith("#") or "=" not in line:
            continue
        key, value = line.split("=", 1)
        value = value.strip()
        if value[:1] in ("'", '"'):
            value = value[1:].split(value[0], 1)[0]
        else:
            value = value.split(" #", 1)[0].strip()
        os.environ.setdefault(key.replace("export ", "").strip(), value)


class FatalAPIError(RuntimeError):
    pass


def call_api(messages: list[dict], config: dict) -> str:
    body = json.dumps(
        {"model": config["model"], "messages": messages, "temperature": 0.95}
    ).encode("utf-8")
    request = urllib.request.Request(
        config["base_url"].rstrip("/") + "/chat/completions",
        data=body,
        headers={
            "Authorization": f"Bearer {config['api_key']}",
            "Content-Type": "application/json",
            "User-Agent": "smarthome-slm-datagen/1.0",
        },
    )
    last_error = ""
    for attempt in range(1, HTTP_RETRIES + 1):
        try:
            with urllib.request.urlopen(request, timeout=TIMEOUT) as response:
                payload = json.loads(response.read().decode("utf-8"))
            return payload["choices"][0]["message"]["content"] or ""
        except urllib.error.HTTPError as error:
            detail = error.read().decode("utf-8", errors="replace")[:300]
            last_error = f"HTTP {error.code}: {detail}"
            if error.code in (400, 401, 402, 403, 404):
                raise FatalAPIError(last_error) from error
        except (OSError, ValueError, KeyError, IndexError, TypeError) as error:
            last_error = f"{type(error).__name__}: {error}"
        log(f"  [API] lần {attempt}/{HTTP_RETRIES} lỗi: {last_error}")
        if attempt < HTTP_RETRIES and STOP.wait(2 ** attempt + random.random()):
            break
    raise RuntimeError(last_error)


def extract_samples(text: str) -> list[dict]:
    decoder = json.JSONDecoder()
    for index, char in enumerate(text):
        if char not in "[{":
            continue
        try:
            data, _ = decoder.raw_decode(text[index:])
        except json.JSONDecodeError:
            continue
        if isinstance(data, dict):
            data = data.get("samples", [data])
        if isinstance(data, list):
            items = [item for item in data if isinstance(item, dict)]
            if items:
                return items
    raise ValueError(f"Không tìm thấy JSON hợp lệ trong phản hồi: {text[:200]!r}")


# ---------------------------------------------------------------------------
# Prompt
# ---------------------------------------------------------------------------
SYSTEM_PROMPT = """Bạn tạo dữ liệu huấn luyện cho trợ lý nhà thông minh tiếng Việt.
Chỉ trả về JSON, không markdown, không giải thích:
{"samples": [{"seed_index": 0, "utterance": "...", "vocal_acoustics": {"pitch": "...", "pitch_variation": "...", "energy": "...", "speaking_rate": "...", "timbre": "...", "hesitation": "...", "non_verbal": "..."}, "arousal_valence": {"arousal": "...", "valence": "..."}, "reason": "...", "smarthome_suggestion": "..."}]}

Giá trị hợp lệ:
- pitch: thấp | trung bình | cao | không rõ
- pitch_variation: đều đều | bình thường | biến thiên mạnh | không rõ
- energy: nhỏ/yếu | vừa phải | to/mạnh | không rõ
- speaking_rate: chậm | bình thường | nhanh/dồn dập | không rõ
- timbre: trong rõ | khàn/hụt hơi | run/hụt hơi | gắt/căng | không rõ
- hesitation: không | vừa | nhiều | không rõ
- non_verbal: không | thở dài | cười nhẹ | ngáp | ho/hắng giọng | nghẹn/nấc | rên nhẹ | la hét | không rõ
- arousal: thấp | trung bình | cao
- valence: tiêu cực | trung tính | tích cực

Quy tắc:
- utterance: lời nói tiếng Việt tự nhiên như STT, tối đa 200 ký tự, hợp với persona; không nhắc tên nhãn; mỗi mẫu mở đầu và đặt câu khác nhau.
- reason: tối đa 180 ký tự, nêu căn cứ từ lời nói, âm học và ngữ cảnh.
- smarthome_suggestion: tối đa 150 ký tự, chỉ điều khiển thiết bị hợp với location và active_devices (không bật lại thứ đang bật); trường hợp nguy hiểm thì cảnh báo/gọi người thân."""

SCENARIO_RULES = {
    "dong_nhat": "Lời nói và âm học cùng thể hiện rõ trạng thái.",
    "mau_thuan_ham_y": "Lời bề ngoài lịch sự hoặc nói ngược; âm học và phi ngôn ngữ lộ trạng thái thật.",
    "thieu_du_kien": "Lời ngắn, thiếu chi tiết; một số trường âm học không bị khóa có thể là 'không rõ'.",
}


def lock_rules(state: str) -> str:
    locks = ACOUSTIC_LOCKS.get(state)
    if not locks:
        return ""
    lines = [f"- {field}: chỉ được là {' hoặc '.join(map(repr, values))}" for field, values in locks.items()]
    text = "\nBẮT BUỘC về âm học (áp dụng cho MỌI mẫu):\n" + "\n".join(lines)
    if state == "met_moi_kiet_suc":
        text += "\nCẤM trong utterance: buồn ngủ, ngáp, đi ngủ, nóng, lạnh, chói, tối."
    if state == "buc_boi_cang_thang":
        text += "\nCẤM trong utterance: buồn ngủ, ngáp, đi ngủ, ngả lưng."
    return text


def build_messages(state: str, seeds: list[dict], avoid: list[str]) -> list[dict]:
    items = [
        {"seed_index": i, **seed, "scenario_rule": SCENARIO_RULES[seed["scenario_type"]]}
        for i, seed in enumerate(seeds)
    ]
    user = (
        f"user_state cần thể hiện: {state}{lock_rules(state)}\n\n"
        f"Tạo đúng {len(seeds)} mẫu, mỗi mẫu theo một seed:\n"
        f"{json.dumps(items, ensure_ascii=False, indent=1)}"
    )
    if avoid:
        user += "\n\nKhông lặp lại các câu đã có:\n- " + "\n- ".join(avoid)
    return [{"role": "system", "content": SYSTEM_PROMPT}, {"role": "user", "content": user}]


# ---------------------------------------------------------------------------
# Chuẩn hóa
# ---------------------------------------------------------------------------
def nfc(value) -> str:
    return " ".join(unicodedata.normalize("NFC", str(value or "")).split())


ENUMS = {
    "pitch": ("thấp", "trung bình", "cao", "không rõ"),
    "pitch_variation": ("đều đều", "bình thường", "biến thiên mạnh", "không rõ"),
    "energy": ("nhỏ/yếu", "vừa phải", "to/mạnh", "không rõ"),
    "speaking_rate": ("chậm", "bình thường", "nhanh/dồn dập", "không rõ"),
    "timbre": ("trong rõ", "khàn/hụt hơi", "run/hụt hơi", "gắt/căng", "không rõ"),
    "hesitation": ("không", "vừa", "nhiều", "không rõ"),
    "non_verbal": ("không", "thở dài", "cười nhẹ", "ngáp", "ho/hắng giọng",
                   "nghẹn/nấc", "rên nhẹ", "la hét", "không rõ"),
    "arousal": ("thấp", "trung bình", "cao"),
    "valence": ("tiêu cực", "trung tính", "tích cực"),
}

ALIASES = {
    "pitch": {"trầm": "thấp", "vừa": "trung bình", "bình thường": "trung bình"},
    "pitch_variation": {"đều": "đều đều", "vừa": "bình thường", "mạnh": "biến thiên mạnh",
                        "biến thiên": "biến thiên mạnh"},
    "energy": {"yếu": "nhỏ/yếu", "nhỏ": "nhỏ/yếu", "vừa": "vừa phải", "trung bình": "vừa phải",
               "bình thường": "vừa phải", "to": "to/mạnh", "mạnh": "to/mạnh", "lớn": "to/mạnh"},
    "speaking_rate": {"nhanh": "nhanh/dồn dập", "dồn dập": "nhanh/dồn dập", "vừa": "bình thường",
                      "vừa phải": "bình thường", "chậm rãi": "chậm"},
    "timbre": {"trong": "trong rõ", "rõ": "trong rõ", "khàn": "khàn/hụt hơi",
               "hụt hơi": "khàn/hụt hơi", "run": "run/hụt hơi", "gắt": "gắt/căng", "căng": "gắt/căng"},
    "hesitation": {"không có": "không", "ít": "vừa", "vừa phải": "vừa", "có": "vừa"},
    "non_verbal": {"không có": "không", "ho": "ho/hắng giọng", "hắng giọng": "ho/hắng giọng",
                   "cười": "cười nhẹ", "rên": "rên nhẹ", "nghẹn": "nghẹn/nấc", "nấc": "nghẹn/nấc",
                   "hét": "la hét", "thở dài nhẹ": "thở dài"},
    "arousal": {"vừa": "trung bình", "vừa phải": "trung bình"},
    "valence": {"âm": "tiêu cực", "dương": "tích cực", "bình thường": "trung tính"},
}

# (arousal, valence) mặc định theo trạng thái
DEFAULT_AV = {
    "binh_thuong": ("trung bình", "trung tính"),
    "thoai_mai_vui_ve": ("trung bình", "tích cực"),
    "met_moi_kiet_suc": ("thấp", "tiêu cực"),
    "buon_ngu_nham_mat": ("thấp", "trung tính"),
    "doi_khat_nhu_cau_co_ban": ("trung bình", "trung tính"),
    "kho_chiu_moi_truong": ("trung bình", "tiêu cực"),
    "lo_au_bat_an": ("cao", "tiêu cực"),
    "buc_boi_cang_thang": ("cao", "tiêu cực"),
    "khan_cap_nguy_hiem": ("cao", "tiêu cực"),
    "thieu_thong_tin": ("trung bình", "trung tính"),
}
NEVER_POSITIVE = {"met_moi_kiet_suc", "lo_au_bat_an", "buc_boi_cang_thang",
                  "khan_cap_nguy_hiem", "kho_chiu_moi_truong"}


def to_enum(field: str, value, default: str) -> str:
    text = nfc(value).lower().strip(" .")
    if text in ENUMS[field]:
        return text
    return ALIASES[field].get(text, default)


def as_dict(value) -> dict:
    return value if isinstance(value, dict) else {}


def clip(value, limit: int, minimum: int, fallback: str) -> str:
    text = nfc(value)
    if len(text) > limit:
        text = text[: limit - 1].rsplit(" ", 1)[0].rstrip(",;:") + "…"
    return text if len(text) >= minimum else fallback


def normalize_sample(raw: dict, seed: dict, state: str, sample_id: str) -> dict:
    """Ghép phản hồi LLM với seed. Trường ngữ cảnh và nhãn luôn lấy từ seed."""
    inp = as_dict(raw.get("input")) or raw
    out = as_dict(raw.get("output")) or raw
    utterance = nfc(inp.get("utterance") or inp.get("transcript"))

    va_raw = as_dict(inp.get("vocal_acoustics"))
    acoustics = {
        field: to_enum(field, va_raw.get(field), "không" if field == "non_verbal" else "không rõ")
        for field in ENUMS
        if field not in ("arousal", "valence")
    }
    for field, allowed in ACOUSTIC_LOCKS.get(state, {}).items():
        if acoustics[field] not in allowed:
            acoustics[field] = allowed[0]

    av = as_dict(out.get("arousal_valence"))
    arousal = to_enum("arousal", av.get("arousal"), DEFAULT_AV[state][0])
    valence = to_enum("valence", av.get("valence"), DEFAULT_AV[state][1])
    if (state in NEVER_POSITIVE and valence == "tích cực") or (
        state == "thoai_mai_vui_ve" and valence == "tiêu cực"
    ):
        valence = DEFAULT_AV[state][1]

    return {
        "id": sample_id,
        "scenario_type": seed["scenario_type"],
        "input": {
            **{k: seed[k] for k in ("time", "location", "presence", "active_devices", "environment_sound")},
            "utterance": utterance,
            "vocal_acoustics": acoustics,
        },
        "output": {
            "user_state": state,
            "arousal_valence": {"arousal": arousal, "valence": valence},
            "context_label": seed["target_context"],
            "reason": clip(out.get("reason"), 220, 5, f"Tình huống: {seed['situation']}"[:220]),
            "smarthome_suggestion": clip(
                out.get("smarthome_suggestion"), 180, 3, "Hỏi lại người dùng trước khi điều khiển thiết bị"
            ),
        },
    }


# ---------------------------------------------------------------------------
# Kế hoạch & thực thi
# ---------------------------------------------------------------------------
class Progress:
    """Đếm theo đúng bộ lọc của clean_and_split nên mẫu bị loại sẽ được sinh bù."""

    def __init__(self) -> None:
        kept, dropped, self.seen = load_clean()
        self.counts: Counter = Counter()
        self.scenarios: Counter = Counter()
        self.recent: dict[str, list[str]] = {state: [] for state in ALLOWED_USER_STATES}
        for split, samples in kept.items():
            for sample in samples:
                self._record(split, sample)
            if dropped[split]:
                log(f"raw_{split}: bỏ qua khi đếm {dict(dropped[split])}")

    def _record(self, split: str, sample: DatasetSample) -> None:
        state = sample.output.user_state
        self.counts[split, state] += 1
        self.scenarios[split, state, sample.scenario_type] += 1
        self.recent[state].append(sample.input.utterance)

    def save(self, split: str, sample: DatasetSample, target: int) -> str | None:
        """Ghi một mẫu; trả về lý do nếu bỏ qua."""
        state = sample.output.user_state
        key = utterance_key(sample.input.utterance)
        with WRITE_LOCK:
            if self.counts[split, state] >= target:
                return "đã đủ chỉ tiêu"
            if key in self.seen:
                return "trùng utterance"
            path = DATA_DIR / f"raw_{split}.jsonl"
            needs_newline = False
            if path.exists() and path.stat().st_size:
                with path.open("rb") as handle:
                    handle.seek(-1, os.SEEK_END)
                    needs_newline = handle.read(1) != b"\n"
            with path.open("a", encoding="utf-8", newline="\n") as handle:
                if needs_newline:
                    handle.write("\n")
                handle.write(json.dumps(sample.model_dump(), ensure_ascii=False) + "\n")
            self.seen.add(key)
            self._record(split, sample)
        return None


def target_for(split: str, state: str, cap: int | None) -> int:
    per_class, unknown = TARGETS[split]
    target = unknown if state == "thieu_thong_tin" else per_class
    return min(target, cap) if cap is not None else target


def plan_scenarios(progress: Progress, split: str, state: str, target: int, need: int) -> list[str]:
    if state == "thieu_thong_tin":
        return ["thieu_du_kien"] * need
    have = {s: progress.scenarios[split, state, s] for s in SCENARIO_TYPES}
    plan = []
    for _ in range(need):
        pick = max(SCENARIO_TYPES, key=lambda s: SCENARIOS[s] * target - have[s])
        have[pick] += 1
        plan.append(pick)
    random.shuffle(plan)
    return plan


def run_batch(progress: Progress, config: dict, split: str, state: str,
              scenarios: list[str], target: int) -> None:
    if STOP.is_set():
        return
    seeds = [sample_seed_context(state, scenario) for scenario in scenarios]
    with WRITE_LOCK:
        pool = progress.recent[state]
        avoid = random.sample(pool, min(15, len(pool)))
    tag = f"[{split}/{state}]"
    try:
        items = extract_samples(call_api(build_messages(state, seeds, avoid), config))
    except FatalAPIError as error:
        STOP.set()
        log(f"{tag} LỖI KHÔNG THỂ TIẾP TỤC: {error}")
        return
    except (RuntimeError, ValueError) as error:
        log(f"{tag} batch thất bại: {error}")
        return

    saved, skipped, used = 0, Counter(), set()
    for position, item in enumerate(items):
        try:
            index = int(item.get("seed_index", position))
        except (TypeError, ValueError):
            index = position
        if not 0 <= index < len(seeds) or index in used:
            skipped["seed_index sai"] += 1
            continue
        used.add(index)
        sample_id = f"{split}_{state}_{RUN_STAMP}_{next(ID_COUNTER)}"
        try:
            sample = DatasetSample.model_validate(normalize_sample(item, seeds[index], state, sample_id))
        except ValidationError as error:
            problems = "; ".join(
                f"{'.'.join(map(str, e['loc']))}: {e['msg']}" for e in error.errors()
            )
            log(f"{tag} ValidationError: {problems}")
            skipped["ValidationError"] += 1
            continue
        banned = find_banned_word(state, sample.input.utterance)
        reason = f"từ cấm '{banned}'" if banned else weak_class_violation(sample)
        reason = reason or progress.save(split, sample, target)
        if reason:
            skipped[reason] += 1
        else:
            saved += 1
    note = f" | bỏ {dict(skipped)}" if skipped else ""
    log(f"{tag} +{saved} -> {progress.counts[split, state]}/{target}{note}")


def pending_batches(progress: Progress, splits, states, cap) -> list[tuple]:
    batches = []
    for split in splits:
        for state in states:
            target = target_for(split, state, cap)
            need = target - progress.counts[split, state]
            if need <= 0:
                continue
            plan = plan_scenarios(progress, split, state, target, need)
            batches += [(split, state, plan[i:i + BATCH_SIZE], target) for i in range(0, need, BATCH_SIZE)]
    return batches


def main() -> int:
    for stream in (sys.stdout, sys.stderr):
        if hasattr(stream, "reconfigure"):
            stream.reconfigure(encoding="utf-8")
    parser = argparse.ArgumentParser(description="Sinh dữ liệu SmartHome SLM")
    parser.add_argument("--splits", nargs="+", choices=list(TARGETS), default=list(TARGETS))
    parser.add_argument("--states", nargs="+", choices=ALLOWED_USER_STATES, default=ALLOWED_USER_STATES)
    parser.add_argument("--max-per-class", type=int, help="Giới hạn chỉ tiêu để chạy thử")
    parser.add_argument("--dry-run", action="store_true", help="Chỉ xem còn thiếu bao nhiêu")
    args = parser.parse_args()

    load_env()
    config = {
        "api_key": os.getenv("VILAO_API_KEY", "").strip(),
        "base_url": os.getenv("VILAO_BASE_URL") or "https://api.vilao.ai/v1",
        "model": os.getenv("VILAO_MODEL") or "gem/gemini-3.8-flash",
    }
    DATA_DIR.mkdir(parents=True, exist_ok=True)
    progress = Progress()

    def missing() -> int:
        return sum(
            max(0, target_for(sp, st, args.max_per_class) - progress.counts[sp, st])
            for sp in args.splits for st in args.states
        )

    for split in args.splits:
        have = sum(progress.counts[split, st] for st in args.states)
        goal = sum(target_for(split, st, args.max_per_class) for st in args.states)
        log(f"{split}: đã có {have}/{goal}")
    log(f"Còn thiếu: {missing()} mẫu | model={config['model']}")
    if args.dry_run or not missing():
        return 0
    if not config["api_key"]:
        log(f"Thiếu VILAO_API_KEY trong {PROJECT_ROOT / '.env'}")
        return 1

    for round_number in range(1, MAX_ROUNDS + 1):
        batches = pending_batches(progress, args.splits, args.states, args.max_per_class)
        if not batches or STOP.is_set():
            break
        log(f"\n--- Vòng {round_number}: {len(batches)} batch ---")
        before = missing()
        executor = ThreadPoolExecutor(max_workers=MAX_WORKERS)
        try:
            futures = [executor.submit(run_batch, progress, config, *batch) for batch in batches]
            for future in as_completed(futures):
                future.result()
        except KeyboardInterrupt:
            STOP.set()
            log("\nĐang dừng, chờ các request đang chạy... (mẫu đã ghi được giữ nguyên)")
            executor.shutdown(wait=True, cancel_futures=True)
            return 130
        executor.shutdown(wait=True)
        if missing() == before:
            log("Cả vòng không thêm được mẫu nào, dừng để tránh tốn token.")
            break

    log(f"\nKết thúc. Còn thiếu: {missing()} mẫu.")
    return 1 if missing() else 0


if __name__ == "__main__":
    sys.exit(main())