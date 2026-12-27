"""Lọc data/raw_{split}.jsonl -> data/{split}.jsonl và in thống kê phân bố."""
from __future__ import annotations

import json
import os
import sys
import unicodedata
from collections import Counter
from pathlib import Path

PROJECT_ROOT = Path(__file__).resolve().parents[2]
if str(PROJECT_ROOT) not in sys.path:
    sys.path.insert(0, str(PROJECT_ROOT))

from pydantic import ValidationError  # noqa: E402

from server.schemas import (  # noqa: E402
    ALLOWED_CONTEXT_LABELS,
    ALLOWED_USER_STATES,
    DatasetSample,
)

DATA_DIR = PROJECT_ROOT / "data"
SPLIT_PRIORITY = ("test", "val", "train")  # thứ tự ưu tiên khi lọc trùng


def utterance_key(utterance: str) -> str:
    return " ".join(unicodedata.normalize("NFC", utterance).lower().split())


def weak_class_violation(sample: DatasetSample) -> str | None:
    state = sample.output.user_state
    if state not in ("met_moi_kiet_suc", "kho_chiu_moi_truong", "buc_boi_cang_thang"):
        return None
    va = sample.input.vocal_acoustics
    if va is None:
        return "thiếu vocal_acoustics"
    if state == "met_moi_kiet_suc":
        if va.energy != "nhỏ/yếu" or va.non_verbal != "thở dài":
            return "met_moi sai energy/non_verbal"
        return None
    if va.energy == "nhỏ/yếu" or va.non_verbal == "thở dài":
        return f"{state} có energy yếu hoặc thở dài"
    if state == "buc_boi_cang_thang" and va.timbre != "gắt/căng":
        return "buc_boi sai timbre"
    return None


def load_clean(data_dir: Path = DATA_DIR) -> tuple[dict, dict, set]:
    """Trả về (mẫu sạch theo split, thống kê loại bỏ theo split, tập utterance đã dùng)."""
    kept: dict[str, list[DatasetSample]] = {s: [] for s in SPLIT_PRIORITY}
    dropped: dict[str, Counter] = {s: Counter() for s in SPLIT_PRIORITY}
    seen: set[str] = set()
    for split in SPLIT_PRIORITY:
        path = data_dir / f"raw_{split}.jsonl"
        if not path.exists():
            continue
        # utf-8-sig: bỏ BOM nếu file từng được ghi bằng PowerShell
        with path.open("r", encoding="utf-8-sig", errors="replace") as handle:
            for line in handle:
                if not line.strip():
                    continue
                try:
                    sample = DatasetSample.model_validate(json.loads(line))
                except (json.JSONDecodeError, ValidationError):
                    dropped[split]["lỗi JSON/schema"] += 1
                    continue
                reason = weak_class_violation(sample)
                if reason:
                    dropped[split][reason] += 1
                    continue
                key = utterance_key(sample.input.utterance)
                if key in seen:
                    dropped[split]["trùng utterance"] += 1
                    continue
                seen.add(key)
                kept[split].append(sample)
    return kept, dropped, seen


def write_jsonl(path: Path, samples: list[DatasetSample]) -> None:
    tmp = path.with_name(path.name + ".tmp")
    with tmp.open("w", encoding="utf-8", newline="\n") as handle:
        for sample in samples:
            handle.write(json.dumps(sample.model_dump(), ensure_ascii=False) + "\n")
    os.replace(tmp, path)


def print_table(title: str, labels: list[str], kept: dict, attribute: str) -> None:
    columns = ("train", "val", "test")
    counts = {s: Counter(getattr(x.output, attribute) for x in kept[s]) for s in columns}
    width = max(len(label) for label in labels) + 2
    print(f"\n=== Phân bố theo {title} ===")
    print(f"{title:<{width}}" + "".join(f"{c:>8}" for c in columns) + f"{'tổng':>8}")
    for label in labels:
        row = [counts[s][label] for s in columns]
        print(f"{label:<{width}}" + "".join(f"{n:>8}" for n in row) + f"{sum(row):>8}")
    totals = [len(kept[s]) for s in columns]
    print(f"{'TỔNG':<{width}}" + "".join(f"{n:>8}" for n in totals) + f"{sum(totals):>8}")


def main() -> int:
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8")
    missing = [s for s in SPLIT_PRIORITY if not (DATA_DIR / f"raw_{s}.jsonl").exists()]
    if missing:
        # Dừng lại để không ghi đè file sạch cũ bằng file rỗng
        print(f"Thiếu file thô: {', '.join(f'data/raw_{s}.jsonl' for s in missing)}. Không ghi gì.")
        return 1

    kept, dropped, _ = load_clean()
    for split in ("train", "val", "test"):
        write_jsonl(DATA_DIR / f"{split}.jsonl", kept[split])
        detail = ", ".join(f"{k}: {v}" for k, v in dropped[split].most_common()) or "không"
        print(f"{split}: giữ {len(kept[split])} | loại {sum(dropped[split].values())} ({detail})")

    print_table("user_state", ALLOWED_USER_STATES, kept, "user_state")
    print_table("context_label", ALLOWED_CONTEXT_LABELS, kept, "context_label")
    return 0


if __name__ == "__main__":
    sys.exit(main())