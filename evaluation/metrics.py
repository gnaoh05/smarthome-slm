import csv
import json
import re
import subprocess
from pathlib import Path
from typing import Any

import psutil
from pydantic import ValidationError
from sklearn.metrics import accuracy_score, confusion_matrix, precision_recall_fscore_support

from server.schemas import ALLOWED_USER_STATES, SmartHomeOutput


def get_system_memory_mb() -> dict[str, float | None]:
    """Đo RAM hệ thống đang dùng và VRAM của GPU NVIDIA (nếu có)."""
    ram_mb = round(psutil.virtual_memory().used / (1024 * 1024), 1)
    vram_mb = None
    try:
        out = subprocess.check_output(
            ["nvidia-smi", "--query-gpu=memory.used", "--format=csv,noheader,nounits"],
            stderr=subprocess.DEVNULL,
            text=True,
            timeout=5,
        )
        first_line = out.strip().splitlines()[0].strip()
        vram_mb = float(first_line)
    except Exception:
        pass
    return {"system_ram_used_mb": ram_mb, "gpu_vram_used_mb": vram_mb}


def parse_model_response(raw_text: str) -> tuple[bool, bool, dict[str, Any] | None, str | None]:
    """
    Phân tích chuỗi đầu ra từ SLM.
    Trả về: (strict_json_ok, schema_ok, parsed_dict, error_msg)
    """
    text = (raw_text or "").strip()
    strict_json_ok = False
    parsed: dict[str, Any] | None = None

    try:
        parsed = json.loads(text)
        strict_json_ok = isinstance(parsed, dict)
    except Exception:
        # Thử bóc tách nếu model bọc trong <think>...</think> hoặc ```json ... ```
        cleaned = re.sub(r"<think>[\s\S]*?</think>", "", text).strip()
        fence = re.search(r"```(?:json)?\s*([\s\S]*?)```", cleaned)
        if fence:
            cleaned = fence.group(1).strip()
        try:
            parsed = json.loads(cleaned)
        except Exception as e:
            return False, False, None, f"JSONDecodeError: {e}"

    if not isinstance(parsed, dict):
        return strict_json_ok, False, None, "Output không phải JSON object"

    try:
        validated = SmartHomeOutput.model_validate(parsed)
        return strict_json_ok, True, validated.model_dump(), None
    except ValidationError as e:
        return strict_json_ok, False, parsed, f"SchemaError: {e.errors()[0]['msg']}"


def percentile(values: list[float], p: float) -> float:
    if not values:
        return 0.0
    ordered = sorted(values)
    k = (len(ordered) - 1) * (p / 100.0)
    f = int(k)
    c = min(f + 1, len(ordered) - 1)
    if f == c:
        return round(ordered[f], 2)
    return round(ordered[f] + (ordered[c] - ordered[f]) * (k - f), 2)


def compute_benchmark_report(records: list[dict[str, Any]], mode: str) -> dict[str, Any]:
    """Tổng hợp toàn bộ chỉ số định lượng phục vụ báo cáo đồ án."""
    total = len(records)
    strict_json_hits = sum(1 for r in records if r["strict_json_ok"])
    schema_hits = sum(1 for r in records if r["schema_ok"])

    y_true: list[str] = []
    y_pred: list[str] = []
    ctx_hits = 0
    val_hits = 0

    by_scenario: dict[str, dict[str, list[str]]] = {}

    for r in records:
        gt = r["ground_truth"]
        pred = r["prediction"]
        sc = r["scenario_type"]

        gt_state = gt["user_state"]
        pred_state = pred["user_state"] if (r["schema_ok"] and pred) else "__INVALID__"

        y_true.append(gt_state)
        y_pred.append(pred_state)

        if sc not in by_scenario:
            by_scenario[sc] = {"y_true": [], "y_pred": []}
        by_scenario[sc]["y_true"].append(gt_state)
        by_scenario[sc]["y_pred"].append(pred_state)

        if r["schema_ok"] and pred:
            if pred.get("context_label") == gt["context_label"]:
                ctx_hits += 1
            if pred.get("arousal_valence", {}).get("valence") == gt["arousal_valence"]["valence"]:
                val_hits += 1

    acc = accuracy_score(y_true, y_pred)
    prec, rec, f1, sup = precision_recall_fscore_support(
        y_true, y_pred, labels=ALLOWED_USER_STATES, average=None, zero_division=0
    )
    macro_p, macro_r, macro_f1, _ = precision_recall_fscore_support(
        y_true, y_pred, labels=ALLOWED_USER_STATES, average="macro", zero_division=0
    )

    per_class = {}
    for idx, label in enumerate(ALLOWED_USER_STATES):
        per_class[label] = {
            "precision": round(float(prec[idx]) * 100, 2),
            "recall": round(float(rec[idx]) * 100, 2),
            "f1": round(float(f1[idx]) * 100, 2),
            "support": int(sup[idx]),
        }

    scenario_metrics = {}
    for sc, pair in by_scenario.items():
        sc_acc = accuracy_score(pair["y_true"], pair["y_pred"])
        _, _, sc_f1, _ = precision_recall_fscore_support(
            pair["y_true"], pair["y_pred"], labels=ALLOWED_USER_STATES, average="macro", zero_division=0
        )
        scenario_metrics[sc] = {
            "count": len(pair["y_true"]),
            "accuracy": round(float(sc_acc) * 100, 2),
            "macro_f1": round(float(sc_f1) * 100, 2),
        }

    latencies = [r["latency_ms"] for r in records]
    tps_list = [r["tokens_per_sec"] for r in records if r.get("tokens_per_sec", 0) > 0]
    cm = confusion_matrix(y_true, y_pred, labels=ALLOWED_USER_STATES).tolist()

    return {
        "mode": mode,
        "total_samples": total,
        "format_reliability": {
            "strict_json_valid_pct": round(strict_json_hits / total * 100, 2),
            "schema_valid_pct": round(schema_hits / total * 100, 2),
        },
        "classification_metrics": {
            "user_state_accuracy_pct": round(float(acc) * 100, 2),
            "macro_precision_pct": round(float(macro_p) * 100, 2),
            "macro_recall_pct": round(float(macro_r) * 100, 2),
            "macro_f1_pct": round(float(macro_f1) * 100, 2),
            "context_label_accuracy_pct": round(ctx_hits / total * 100, 2),
            "valence_accuracy_pct": round(val_hits / total * 100, 2),
        },
        "by_scenario_type": scenario_metrics,
        "per_class_user_state": per_class,
        "latency_and_throughput": {
            "mean_latency_ms": round(sum(latencies) / len(latencies), 2),
            "p50_latency_ms": percentile(latencies, 50),
            "p95_latency_ms": percentile(latencies, 95),
            "mean_tokens_per_sec": round(sum(tps_list) / len(tps_list), 2) if tps_list else 0.0,
        },
        "resources": get_system_memory_mb(),
        "confusion_matrix": {
            "labels": ALLOWED_USER_STATES,
            "matrix": cm,
        },
    }


def save_artifacts(report: dict[str, Any], records: list[dict[str, Any]], out_dir: Path):
    out_dir.mkdir(parents=True, exist_ok=True)
    mode = report["mode"]

    summary_path = out_dir / f"{mode}_summary.json"
    summary_path.write_text(json.dumps(report, indent=2, ensure_ascii=False), encoding="utf-8")

    # Lưu ma trận nhầm lẫn ra CSV để dễ vẽ biểu đồ hoặc đưa vào Word/LaTeX
    cm_path = out_dir / f"{mode}_confusion_matrix.csv"
    labels = report["confusion_matrix"]["labels"]
    matrix = report["confusion_matrix"]["matrix"]
    with cm_path.open("w", encoding="utf-8-sig", newline="") as f:
        writer = csv.writer(f)
        writer.writerow(["true \\ pred"] + labels)
        for lbl, row in zip(labels, matrix):
            writer.writerow([lbl] + row)

    # Trích riêng các ca dự đoán sai để phục vụ mục Phân tích lỗi trong báo cáo
    errors_path = out_dir / f"{mode}_errors.jsonl"
    with errors_path.open("w", encoding="utf-8") as f:
        for r in records:
            pred_state = r["prediction"]["user_state"] if (r["schema_ok"] and r["prediction"]) else "__INVALID__"
            if pred_state != r["ground_truth"]["user_state"]:
                f.write(json.dumps(r, ensure_ascii=False) + "\n")