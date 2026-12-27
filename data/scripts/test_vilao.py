import json
import os
import re
import sys
import time
from pathlib import Path

import requests
from dotenv import load_dotenv
from pydantic import ValidationError

# Cho phép import server.schemas dù chạy bằng nút Run hay terminal
PROJECT_ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(PROJECT_ROOT))

from server.schemas import DatasetSample

load_dotenv(PROJECT_ROOT / ".env")

API_KEY = os.getenv("VILAO_API_KEY", "").strip()
BASE_URL = os.getenv("VILAO_BASE_URL", "https://api.vilao.ai/v1").rstrip("/")
MODEL = os.getenv("VILAO_MODEL", "").strip()

if not API_KEY:
    raise SystemExit("Thiếu VILAO_API_KEY trong file .env")

HEADERS = {
    "Authorization": f"Bearer {API_KEY}",
    "Content-Type": "application/json",
}


def fetch_models() -> list[str]:
    """Lấy danh sách model hỗ trợ từ endpoint chuẩn OpenAI /models."""
    try:
        r = requests.get(f"{BASE_URL}/models", headers=HEADERS, timeout=20)
        if r.status_code == 200:
            data = r.json().get("data", [])
            return [m.get("id") for m in data if isinstance(m, dict) and m.get("id")]
    except Exception as e:
        print(f"Không gọi được /models: {e}")
    return []


def extract_json_payload(text: str):
    """Tách JSON kể cả khi model bọc trong ```json ... ```."""
    cleaned = text.strip()
    fence = re.search(r"```(?:json)?\s*([\s\S]*?)```", cleaned)
    if fence:
        cleaned = fence.group(1).strip()
    return json.loads(cleaned)


PROMPT = """Bạn là chuyên gia tạo dữ liệu tiếng Việt cho hệ thống SmartHome suy luận trạng thái người dùng từ lời nói kết hợp ngữ điệu và âm sắc.

Hãy tạo ĐÚNG 5 mẫu JSON (trả về dạng {"samples": [ ... ]}, KHÔNG thêm lời giải thích ngoài JSON):
- 2 mẫu "dong_nhat" (lời nói khớp với ngữ điệu/âm sắc).
- 2 mẫu "mau_thuan_ham_y" (lời nói tỏ ra ổn/bình thường nhưng ngữ điệu, âm sắc thể hiện mệt mỏi, bực bội hoặc lo âu).
- 1 mẫu "thieu_du_kien" (lời nói cộc lốc hoặc vocal_acoustics là null / nhiều trường "không rõ").

BẮT BUỘC dùng ĐÚNG các giá trị hợp lệ sau:
- scenario_type: "dong_nhat" | "mau_thuan_ham_y" | "thieu_du_kien"
- vocal_acoustics (hoặc null):
  - pitch: "thấp" | "bình thường" | "cao" | "không rõ"
  - pitch_variation: "đều đều" | "bình thường" | "lên xuống thất thường" | "không rõ"
  - energy: "nhỏ/yếu" | "bình thường" | "to/mạnh" | "không rõ"
  - speaking_rate: "chậm" | "bình thường" | "nhanh/dồn dập" | "không rõ"
  - timbre: "trong rõ" | "ấm áp" | "căng thẳng/gắt" | "khàn/hụt hơi" | "run rẩy" | "không rõ"
  - hesitation: "không" | "vừa" | "nhiều/ngập ngừng" | "không rõ"
- output.user_state: "thoai_mai_vui_ve" | "binh_thuong" | "met_moi_cang_thang" | "lo_au_bat_an" | "buc_boi_tuc_gian" | "khan_cap_nguy_hiem" | "thieu_thong_tin"
- output.arousal_valence.arousal: "thấp" | "trung bình" | "cao"
- output.arousal_valence.valence: "tiêu cực" | "trung tính" | "tích cực"
- output.context_label: "sinh_hoat_binh_thuong" | "can_nghi_ngoi" | "dieu_chinh_tien_nghi" | "ho_tro_tam_ly_nhe" | "canh_bao_an_ninh" | "khan_cap_an_toan" | "thieu_thong_tin"

Cấu trúc mỗi phần tử trong mảng "samples":
{
  "id": "test_001",
  "scenario_type": "mau_thuan_ham_y",
  "input": {
    "time": "22:45",
    "location": "phòng khách",
    "environment_sound": "yên tĩnh",
    "utterance": "Ừ không sao đâu, nay về muộn tí thôi.",
    "vocal_acoustics": {
      "pitch": "thấp",
      "pitch_variation": "đều đều",
      "energy": "nhỏ/yếu",
      "speaking_rate": "chậm",
      "timbre": "khàn/hụt hơi",
      "hesitation": "nhiều/ngập ngừng"
    }
  },
  "output": {
    "user_state": "met_moi_cang_thang",
    "arousal_valence": {"arousal": "thấp", "valence": "tiêu cực"},
    "context_label": "can_nghi_ngoi",
    "reason": "Lời nói trấn an nhưng giọng khàn, yếu và nói chậm lúc khuya cho thấy đang rất mệt.",
    "smarthome_suggestion": "Giảm độ sáng đèn phòng khách sang tông vàng dịu."
  }
}
"""


def main():
    model_name = MODEL
    if not model_name:
        print(f"Đang kiểm tra danh sách model tại {BASE_URL}/models ...")
        models = fetch_models()
        if not models:
            raise SystemExit(
                "Không lấy được danh sách model. Hãy kiểm tra lại VILAO_BASE_URL và điền VILAO_MODEL trong .env."
            )
        print("Các model khả dụng (tối đa 15):", models[:15])
        model_name = models[0]
        print(f"Đang dùng thử model: {model_name}")

    payload = {
        "model": model_name,
        "temperature": 0.8,
        "messages": [
            {"role": "system", "content": "Chỉ trả về JSON hợp lệ theo đúng schema được yêu cầu."},
            {"role": "user", "content": PROMPT},
        ],
    }

    print(f"\nĐang gọi {BASE_URL}/chat/completions với model '{model_name}'...")
    t0 = time.perf_counter()
    res = requests.post(
        f"{BASE_URL}/chat/completions",
        headers=HEADERS,
        json=payload,
        timeout=90,
    )
    elapsed = time.perf_counter() - t0
    print(f"HTTP {res.status_code} | Thời gian: {elapsed:.2f}s")

    if res.status_code != 200:
        print("Phản hồi lỗi:", res.text[:800])
        return

    body = res.json()
    raw_content = body["choices"][0]["message"]["content"]
    usage = body.get("usage", {})
    print("Token usage:", usage)

    parsed = extract_json_payload(raw_content)
    items = parsed["samples"] if isinstance(parsed, dict) and "samples" in parsed else parsed

    valid_samples = []
    for idx, item in enumerate(items, start=1):
        try:
            sample = DatasetSample.model_validate(item)
            valid_samples.append(sample)
        except ValidationError as err:
            print(f"[Mẫu {idx} LỖI SCHEMA]: {err.errors()[0]}")

    print(f"\nKết quả kiểm tra Pydantic: {len(valid_samples)}/{len(items)} mẫu hợp lệ.")

    if valid_samples:
        out_path = PROJECT_ROOT / "data" / "test_vilao_preview.jsonl"
        with out_path.open("w", encoding="utf-8") as f:
            for s in valid_samples:
                f.write(s.model_dump_json(ensure_ascii=False) + "\n")
        print(f"Đã lưu mẫu hợp lệ vào: {out_path}")
        print("\n--- Xem trước mẫu đầu tiên ---")
        print(valid_samples[0].model_dump_json(indent=2, ensure_ascii=False))


if __name__ == "__main__":
    main()