import csv
import json
from pathlib import Path

PROJECT_ROOT = Path(__file__).resolve().parents[1]
RESULTS_DIR = PROJECT_ROOT / "results"

MODES = [
    ("baseline", "0. Baseline (Zero-shot, Thinking ON)"),
    ("opt1_decoding", "1. Tắt Thinking + Schema"),
    ("opt2_compact", "2. Nén Input JSON (Compact)"),
    ("opt3_full", "3. Few-shot + JSON Schema"),
    ("ablation_no_audio", "4. Ablation (Bỏ vocal_acoustics)"),
    ("qlora", "5. Fine-tune QLoRA"),
]


def main():
    rows = []
    for mode_key, label in MODES:
        path = RESULTS_DIR / f"{mode_key}_summary.json"
        if not path.exists():
            continue
        data = json.loads(path.read_text(encoding="utf-8"))
        fmt = data["format_reliability"]
        cls = data["classification_metrics"]
        sc = data["by_scenario_type"]
        lat = data["latency_and_throughput"]
        res = data["resources"]

        rows.append(
            {
                "Cấu hình": label,
                "Schema OK (%)": fmt["schema_valid_pct"],
                "Accuracy (%)": cls["user_state_accuracy_pct"],
                "Macro-F1 (%)": cls["macro_f1_pct"],
                "F1 Mâu thuẫn (%)": sc.get("mau_thuan_ham_y", {}).get("macro_f1", 0.0),
                "Context Acc (%)": cls["context_label_accuracy_pct"],
                "Mean (ms)": lat["mean_latency_ms"],
                "P50 (ms)": lat["p50_latency_ms"],
                "P95 (ms)": lat["p95_latency_ms"],
                "VRAM (MB)": res.get("gpu_vram_used_mb", ""),
            }
        )

    if not rows:
        print("Chưa tìm thấy file *_summary.json nào trong thư mục results/.")
        return

    headers = list(rows[0].keys())
    print("\n| " + " | ".join(headers) + " |")
    print("| " + " | ".join(["---"] * len(headers)) + " |")
    for r in rows:
        print("| " + " | ".join(str(r[h]) for h in headers) + " |")

    out_csv = RESULTS_DIR / "comparison_table.csv"
    with out_csv.open("w", encoding="utf-8-sig", newline="") as f:
        writer = csv.DictWriter(f, fieldnames=headers)
        writer.writeheader()
        writer.writerows(rows)
    print(f"\nĐã xuất bảng tổng hợp ra: {out_csv}")


if __name__ == "__main__":
    main()