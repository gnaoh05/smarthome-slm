import argparse
import copy
import json
import os
import sys
import time
from pathlib import Path
from typing import Any

import requests
from dotenv import load_dotenv

PROJECT_ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(PROJECT_ROOT))

from evaluation.metrics import compute_benchmark_report, parse_model_response, save_artifacts
from server.schemas import ALLOWED_CONTEXT_LABELS, ALLOWED_USER_STATES, SmartHomeOutput

load_dotenv(PROJECT_ROOT / ".env")

OLLAMA_URL = os.getenv("OLLAMA_BASE_URL", "http://localhost:11434").rstrip("/")
DEFAULT_MODEL = os.getenv("OLLAMA_MODEL", "qwen3:1.7b").strip()

# Đồng bộ 100% với SYSTEM_PROMPT trong training/train_qlora_colab.py
QLORA_SYSTEM_PROMPT = (
    "Bạn là hệ thống Edge SLM suy luận trạng thái và ngữ cảnh SmartHome. "
    "Dựa vào bối cảnh phòng, thiết bị, âm thanh môi trường, lời nói và đặc trưng âm học (nếu có), "
    "hãy trả về DUY NHẤT một JSON hợp lệ gồm: user_state, arousal_valence (arousal, valence), "
    "context_label, reason, smarthome_suggestion.\n"
    "user_state hợp lệ: binh_thuong | thoai_mai_vui_ve | met_moi_kiet_suc | buon_ngu_nham_mat | "
    "doi_khat_nhu_cau_co_ban | kho_chiu_moi_truong | lo_au_bat_an | buc_boi_cang_thang | "
    "khan_cap_nguy_hiem | thieu_thong_tin.\n"
    "context_label hợp lệ: dieu_khien_truc_tiep | nau_an_an_uong | nghi_ngoi_ngu_nghi | "
    "lam_viec_hoc_tap | giai_tri_thu_gian | tiep_khach_sum_hop | dieu_chinh_tien_nghi | "
    "roi_phong_di_vang | thuc_day_khoi_dau | canh_bao_an_ninh | su_co_an_toan | thieu_thong_tin."
)

# 3 mẫu Few-shot đại diện chuẩn Schema v3
FEW_SHOT_EXAMPLES = [
    {
        "input": {
            "time": "19:30",
            "location": "phòng khách",
            "presence": "có người thân ở cạnh",
            "active_devices": ["đèn phòng khách: sáng trắng", "tivi/loa đang bật"],
            "environment_sound": "tiếng tivi/nhạc nền",
            "utterance": "Cuối cùng cũng xong hết việc rồi, tối nay cả nhà xem phim nhé!",
            "vocal_acoustics": {
                "pitch": "cao",
                "pitch_variation": "bình thường",
                "energy": "to/mạnh",
                "speaking_rate": "nhanh/dồn dập",
                "timbre": "trong rõ",
                "hesitation": "không",
                "non_verbal": "không",
            },
        },
        "output": {
            "user_state": "thoai_mai_vui_ve",
            "arousal_valence": {"arousal": "cao", "valence": "tích cực"},
            "context_label": "giai_tri_thu_gian",
            "reason": "Lời nói hào hứng khớp với giọng cao, trong rõ và năng lượng mạnh.",
            "smarthome_suggestion": "Chuyển đèn phòng khách sang chế độ xem phim.",
        },
    },
    {
        "input": {
            "time": "23:15",
            "location": "phòng làm việc",
            "presence": "có người thân ở cạnh",
            "active_devices": ["đèn phòng làm việc bật", "đèn bàn làm việc bật", "điều hòa bật"],
            "environment_sound": "tiếng quạt/máy móc",
            "utterance": "Ừ anh ổn mà, em cứ đi ngủ trước đi đừng đợi.",
            "vocal_acoustics": {
                "pitch": "thấp",
                "pitch_variation": "đều đều",
                "energy": "nhỏ/yếu",
                "speaking_rate": "chậm",
                "timbre": "khàn/hụt hơi",
                "hesitation": "vừa",
                "non_verbal": "thở dài",
            },
        },
        "output": {
            "user_state": "met_moi_kiet_suc",
            "arousal_valence": {"arousal": "thấp", "valence": "tiêu cực"},
            "context_label": "nghi_ngoi_ngu_nghi",
            "reason": "Dù lời nói trấn an nhưng tiếng thở dài, giọng khàn và nói chậm lúc khuya cho thấy đang kiệt sức.",
            "smarthome_suggestion": "Tắt đèn phòng làm việc, giữ đèn bàn làm việc dịu nhẹ và nhắc nghỉ ngơi.",
        },
    },
    {
        "input": {
            "time": "14:20",
            "location": "phòng khách",
            "presence": "ở một mình",
            "active_devices": ["đèn phòng khách: tắt", "quạt bật"],
            "environment_sound": "yên tĩnh",
            "utterance": "Ừ, để xem đã.",
            "vocal_acoustics": None,
        },
        "output": {
            "user_state": "thieu_thong_tin",
            "arousal_valence": {"arousal": "thấp", "valence": "trung tính"},
            "context_label": "thieu_thong_tin",
            "reason": "Câu nói quá ngắn, đa nghĩa và thiếu dữ liệu ngữ điệu nên không đủ cơ sở kết luận.",
            "smarthome_suggestion": "Giữ nguyên trạng thái thiết bị hiện tại.",
        },
    },
]

OUTPUT_SCHEMA = SmartHomeOutput.model_json_schema()


def build_messages_and_options(sample_input: dict[str, Any], mode: str) -> tuple[list[dict[str, str]], dict[str, Any]]:
    inp = copy.deepcopy(sample_input)
    if mode == "ablation_no_audio":
        inp["vocal_acoustics"] = None

    # 1. Mốc đối chứng Baseline: Zero-shot thô, giữ cấu hình thinking mặc định của Qwen3
    if mode == "baseline":
        sys_prompt = (
            "Bạn là trợ lý SmartHome. Hãy phân tích dữ liệu JSON đầu vào và trả về JSON gồm 5 trường: "
            f"user_state ({', '.join(ALLOWED_USER_STATES)}), "
            "arousal_valence ({arousal: thấp|trung bình|cao, valence: tiêu cực|trung tính|tích cực}), "
            f"context_label ({', '.join(ALLOWED_CONTEXT_LABELS)}), "
            "reason (tiếng Việt), smarthome_suggestion (tiếng Việt)."
        )
        user_content = json.dumps(inp, indent=2, ensure_ascii=False)
        return (
            [{"role": "system", "content": sys_prompt}, {"role": "user", "content": user_content}],
            {"format": "json", "options": {"temperature": 0.6, "num_predict": 2048}},
        )

    # 2. Mức 1: Tắt thinking ẩn (/no_think, think=False) + temperature=0.1 + Schema
    if mode == "opt1_decoding":
        sys_prompt = (
            "Phân tích bối cảnh SmartHome, lời nói và đặc trưng giọng nói để suy luận trạng thái người dùng. "
            f"Chọn đúng 1 giá trị user_state trong: {', '.join(ALLOWED_USER_STATES)}. "
            f"Chọn đúng 1 giá trị context_label trong: {', '.join(ALLOWED_CONTEXT_LABELS)}. /no_think"
        )
        user_content = json.dumps(inp, indent=2, ensure_ascii=False)
        return (
            [{"role": "system", "content": sys_prompt}, {"role": "user", "content": user_content}],
            {"think": False, "format": OUTPUT_SCHEMA, "options": {"temperature": 0.1, "num_predict": 320}},
        )

    # 3. Mức 2: Rút gọn format JSON đầu vào (compact) để giảm token & hạ độ trễ
    if mode == "opt2_compact":
        sys_prompt = (
            "Suy luận trạng thái người dùng SmartHome từ JSON đầu vào (ưu tiên đặc trưng vocal_acoustics nếu mâu thuẫn với lời nói). "
            f"user_state: {'|'.join(ALLOWED_USER_STATES)}. "
            f"context_label: {'|'.join(ALLOWED_CONTEXT_LABELS)}. /no_think"
        )
        user_content = json.dumps(inp, ensure_ascii=False, separators=(",", ":"))
        return (
            [{"role": "system", "content": sys_prompt}, {"role": "user", "content": user_content}],
            {"think": False, "format": OUTPUT_SCHEMA, "options": {"temperature": 0.1, "num_predict": 320}},
        )

    # 4. Bản Fine-tune QLoRA: Khớp nguyên bản SYSTEM_PROMPT và format user_json lúc train
    if mode in ("qlora", "ablation_no_audio"):
        user_content = json.dumps(inp, ensure_ascii=False)
        return (
            [{"role": "system", "content": QLORA_SYSTEM_PROMPT}, {"role": "user", "content": user_content}],
            {"think": False, "format": OUTPUT_SCHEMA, "options": {"temperature": 0.1, "num_predict": 320}},
        )

    # 5. Mức 3 (opt3_full) & Ablation Study (ablation_no_audio): Few-shot + Structured Output Schema
    sys_prompt = (
        "Bạn là bộ suy luận ngữ cảnh SmartHome. Phân tích kết hợp bối cảnh, lời nói và vocal_acoustics.\n"
        "Quy tắc:\n"
        "- Nếu lời nói tỏ ra ổn/lịch sự nhưng vocal_acoustics tiêu cực (thở dài, khàn, run, gắt, nói chậm), ưu tiên cảm xúc thật từ giọng nói.\n"
        "- Nếu lời nói quá ngắn/mơ hồ và vocal_acoustics là null hoặc 'không rõ', gán user_state='thieu_thong_tin', context_label='thieu_thong_tin'.\n"
        "- Nếu user_state='khan_cap_nguy_hiem' thì context_label phải là 'su_co_an_toan' hoặc 'canh_bao_an_ninh'. /no_think"
    )
    messages = [{"role": "system", "content": sys_prompt}]
    for ex in FEW_SHOT_EXAMPLES:
        ex_in = copy.deepcopy(ex["input"])
        if mode == "ablation_no_audio":
            ex_in["vocal_acoustics"] = None
        messages.append({"role": "user", "content": json.dumps(ex_in, ensure_ascii=False, separators=(",", ":"))})
        messages.append({"role": "assistant", "content": json.dumps(ex["output"], ensure_ascii=False, separators=(",", ":"))})

    messages.append({"role": "user", "content": json.dumps(inp, ensure_ascii=False, separators=(",", ":"))})
    return (
        messages,
        {"think": False, "format": OUTPUT_SCHEMA, "options": {"temperature": 0.1, "num_predict": 320}},
    )


def call_ollama(model: str, messages: list[dict[str, str]], extra: dict[str, Any]) -> tuple[str, float, float]:
    payload = {
        "model": model,
        "stream": False,
        "messages": messages,
        **extra,
    }
    last_err = None
    for attempt in range(3):
        try:
            t0 = time.perf_counter()
            res = requests.post(f"{OLLAMA_URL}/api/chat", json=payload, timeout=180)
            res.raise_for_status()
            latency_ms = (time.perf_counter() - t0) * 1000.0

            data = res.json()
            content = data.get("message", {}).get("content", "")
            eval_s = data.get("eval_duration", 0) / 1e9
            eval_count = data.get("eval_count", 0)
            tps = (eval_count / eval_s) if eval_s > 0 else 0.0
            return content, latency_ms, tps
        except Exception as e:
            last_err = e
            time.sleep(2 * (attempt + 1))
    raise RuntimeError(f"Ollama lỗi sau 3 lần thử: {last_err}")


def main():
    parser = argparse.ArgumentParser(description="Chạy benchmark đánh giá SLM trên tập test.jsonl")
    parser.add_argument(
        "--mode",
        required=True,
        choices=["baseline", "opt1_decoding", "opt2_compact", "opt3_full", "qlora", "ablation_no_audio"],
        help="Chế độ thực nghiệm cần chạy",
    )
    parser.add_argument("--model", default=DEFAULT_MODEL, help="Tên model trong Ollama (mặc định lấy từ .env)")
    parser.add_argument("--limit", type=int, default=0, help="Giới hạn số mẫu chạy thử (0 = chạy toàn bộ tập test)")
    args = parser.parse_args()

    test_path = PROJECT_ROOT / "data" / "test.jsonl"
    samples = [json.loads(line) for line in test_path.open("r", encoding="utf-8") if line.strip()]
    if args.limit > 0:
        samples = samples[: args.limit]

    print(f"=== Bắt đầu benchmark | Mode: {args.mode} | Model: {args.model} | Số mẫu: {len(samples)} ===")

    warm_msgs, warm_extra = build_messages_and_options(samples[0]["input"], args.mode)
    call_ollama(args.model, warm_msgs, warm_extra)

    records = []
    for idx, sample in enumerate(samples, start=1):
        msgs, extra = build_messages_and_options(sample["input"], args.mode)
        raw_out, latency_ms, tps = call_ollama(args.model, msgs, extra)
        strict_ok, schema_ok, pred_dict, err_msg = parse_model_response(raw_out)

        records.append(
            {
                "id": sample["id"],
                "scenario_type": sample["scenario_type"],
                "input": sample["input"],
                "ground_truth": sample["output"],
                "prediction": pred_dict,
                "strict_json_ok": strict_ok,
                "schema_ok": schema_ok,
                "error": err_msg,
                "raw_output": raw_out,
                "latency_ms": round(latency_ms, 2),
                "tokens_per_sec": round(tps, 2),
            }
        )

        if idx % 25 == 0 or idx == len(samples):
            correct_so_far = sum(
                1
                for r in records
                if r["schema_ok"] and r["prediction"]["user_state"] == r["ground_truth"]["user_state"]
            )
            print(
                f"[{idx}/{len(samples)}] Acc tạm tính: {correct_so_far/idx*100:.1f}% | "
                f"Schema OK: {sum(r['schema_ok'] for r in records)}/{idx} | "
                f"Latency mẫu cuối: {latency_ms:.0f} ms"
            )

    report = compute_benchmark_report(records, args.mode)
    out_dir = PROJECT_ROOT / "results"
    save_artifacts(report, records, out_dir)

    print("\n================ KẾT QUẢ TỔNG HỢP ================")
    print(json.dumps(report["format_reliability"], indent=2, ensure_ascii=False))
    print(json.dumps(report["classification_metrics"], indent=2, ensure_ascii=False))
    print("Theo kịch bản:", json.dumps(report["by_scenario_type"], ensure_ascii=False))
    print("Độ trễ & Tài nguyên:", json.dumps({**report["latency_and_throughput"], **report["resources"]}, ensure_ascii=False))
    print(f"Đã lưu báo cáo chi tiết tại: results/{args.mode}_summary.json")


if __name__ == "__main__":
    main()
