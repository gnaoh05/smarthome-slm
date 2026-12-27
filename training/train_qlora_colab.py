"""
Fine-tune Qwen3-1.7B (QLoRA v3: 10 user_state x 12 context_label) bằng Unsloth trên Google Colab T4.

Cách chạy (Runtime > Change runtime type > T4 GPU):
  1. !pip install unsloth
  2. Upload train.jsonl, val.jsonl và test.jsonl vào /content/
  3. Nên mount Drive để không mất model khi Colab ngắt:
       from google.colab import drive; drive.mount('/content/drive')
  4. !python /content/train.py
"""
from unsloth import FastLanguageModel  # phải import trước trl/transformers

import json
import math
import shutil
from collections import Counter
from pathlib import Path

import torch
from datasets import Dataset
from transformers import DataCollatorForSeq2Seq
from trl import SFTConfig, SFTTrainer

MODEL_NAME = "unsloth/Qwen3-1.7B-unsloth-bnb-4bit"
MAX_SEQ_LENGTH = 1024
EPOCHS = 3
BATCH_SIZE = 4
GRAD_ACCUM = 4
EVAL_BATCH_SIZE = 16
MAX_NEW_TOKENS = 384
END_TOKEN = "<|im_end|>"

DATA_DIR = Path("/content")
WORK_DIR = Path("/content/smarthome-slm")
CHECKPOINT_DIR = WORK_DIR / "checkpoints"
ADAPTER_DIR = WORK_DIR / "lora"
GGUF_DIR = WORK_DIR / "model"  # Unsloth có thể tự thêm hậu tố _gguf
DRIVE_DIR = Path("/content/drive/MyDrive")

USER_STATES = [
    "binh_thuong", "thoai_mai_vui_ve", "met_moi_kiet_suc", "buon_ngu_nham_mat",
    "doi_khat_nhu_cau_co_ban", "kho_chiu_moi_truong", "lo_au_bat_an", "buc_boi_cang_thang",
    "khan_cap_nguy_hiem", "thieu_thong_tin",
]
CONTEXT_LABELS = [
    "dieu_khien_truc_tiep", "nau_an_an_uong", "nghi_ngoi_ngu_nghi", "lam_viec_hoc_tap",
    "giai_tri_thu_gian", "tiep_khach_sum_hop", "dieu_chinh_tien_nghi", "roi_phong_di_vang",
    "thuc_day_khoi_dau", "canh_bao_an_ninh", "su_co_an_toan", "thieu_thong_tin",
]

# Server suy luận phải dùng đúng prompt này
SYSTEM_PROMPT = (
    "Bạn là hệ thống Edge SLM suy luận trạng thái và ngữ cảnh SmartHome. "
    "Dựa vào bối cảnh phòng, thiết bị, âm thanh môi trường, lời nói và đặc trưng âm học (nếu có), "
    "hãy trả về DUY NHẤT một JSON hợp lệ gồm: user_state, arousal_valence (arousal, valence), "
    "context_label, reason, smarthome_suggestion.\n"
    f"user_state hợp lệ: {' | '.join(USER_STATES)}.\n"
    f"context_label hợp lệ: {' | '.join(CONTEXT_LABELS)}."
)


# ---------------------------------------------------------------------------
# Dữ liệu
# ---------------------------------------------------------------------------
def load_rows(path: Path) -> list[dict]:
    if not path.exists():
        raise FileNotFoundError(f"Chưa thấy {path}. Hãy upload file trước khi chạy.")
    with path.open("r", encoding="utf-8-sig") as f:
        rows = [json.loads(line) for line in f if line.strip()]
    if not rows:
        raise ValueError(f"{path} đang rỗng")
    return rows


def build_prompt(sample_input: dict) -> str:
    user_json = json.dumps(sample_input, ensure_ascii=False)
    return (
        f"<|im_start|>system\n{SYSTEM_PROMPT}{END_TOKEN}\n"
        f"<|im_start|>user\n{user_json}{END_TOKEN}\n"
        f"<|im_start|>assistant\n<think>\n\n</think>\n\n"
    )


def tokenize_rows(rows: list[dict], tokenizer, name: str) -> Dataset:
    """Tokenize sẵn; chỉ tính loss trên câu trả lời (phần prompt gán nhãn -100)."""
    features, longest = [], 0
    for item in rows:
        prompt_ids = tokenizer(build_prompt(item["input"]), add_special_tokens=False)["input_ids"]
        answer = json.dumps(item["output"], ensure_ascii=False) + END_TOKEN
        answer_ids = tokenizer(answer, add_special_tokens=False)["input_ids"]
        input_ids = prompt_ids + answer_ids
        longest = max(longest, len(input_ids))
        features.append({
            "input_ids": input_ids,
            "attention_mask": [1] * len(input_ids),
            "labels": [-100] * len(prompt_ids) + answer_ids,
        })
    print(f"{name}: {len(features)} mẫu, dài nhất {longest} token")
    if longest > MAX_SEQ_LENGTH:
        # Cắt bớt sẽ làm mất đuôi JSON trả lời, nên dừng hẳn thay vì cắt ngầm
        raise ValueError(f"Có mẫu dài {longest} token. Hãy tăng MAX_SEQ_LENGTH lên ít nhất {longest}.")
    return Dataset.from_list(features)


# ---------------------------------------------------------------------------
# Huấn luyện
# ---------------------------------------------------------------------------
def train(model, tokenizer, train_ds: Dataset, val_ds: Dataset) -> None:
    total_steps = math.ceil(math.ceil(len(train_ds) / BATCH_SIZE) / GRAD_ACCUM) * EPOCHS
    eval_steps = max(1, total_steps // 6)  # đánh giá khoảng 6 lần, tập nhỏ vẫn chạy được
    use_bf16 = torch.cuda.get_device_capability()[0] >= 8  # T4 (7.5) dùng fp16

    trainer = SFTTrainer(
        model=model,
        processing_class=tokenizer,
        train_dataset=train_ds,
        eval_dataset=val_ds,
        data_collator=DataCollatorForSeq2Seq(tokenizer, padding=True, label_pad_token_id=-100),
        args=SFTConfig(
            output_dir=str(CHECKPOINT_DIR),
            dataset_kwargs={"skip_prepare_dataset": True},  # đã tokenize ở trên
            num_train_epochs=EPOCHS,
            per_device_train_batch_size=BATCH_SIZE,
            per_device_eval_batch_size=BATCH_SIZE,
            gradient_accumulation_steps=GRAD_ACCUM,
            warmup_steps=int(total_steps * 0.06),
            learning_rate=2e-4,
            lr_scheduler_type="cosine",
            fp16=not use_bf16,
            bf16=use_bf16,
            logging_steps=20,
            eval_strategy="steps",
            eval_steps=eval_steps,
            save_strategy="steps",
            save_steps=eval_steps,
            save_total_limit=2,
            load_best_model_at_end=True,
            metric_for_best_model="eval_loss",
            optim="adamw_8bit",
            seed=42,
            report_to="none",
        ),
    )
    trainer.train()


# ---------------------------------------------------------------------------
# Đánh giá (đo trên model 4-bit + LoRA, chưa phải file GGUF)
# ---------------------------------------------------------------------------
def parse_output(text: str) -> dict:
    start = text.find("{")
    if start < 0:
        return {}
    try:
        data, _ = json.JSONDecoder().raw_decode(text[start:])
    except json.JSONDecodeError:
        return {}
    return data if isinstance(data, dict) else {}


def predict(model, tokenizer, rows: list[dict], drop_acoustics: bool = False) -> list[dict]:
    stop_id = tokenizer.convert_tokens_to_ids(END_TOKEN)
    predictions = []
    for start in range(0, len(rows), EVAL_BATCH_SIZE):
        prompts = []
        for item in rows[start:start + EVAL_BATCH_SIZE]:
            sample_input = dict(item["input"])
            if drop_acoustics:
                sample_input["vocal_acoustics"] = None
            prompts.append(build_prompt(sample_input))
        batch = tokenizer(
            prompts, return_tensors="pt", padding=True, add_special_tokens=False
        ).to(model.device)
        with torch.inference_mode():
            output = model.generate(
                **batch,
                max_new_tokens=MAX_NEW_TOKENS,
                do_sample=False,
                use_cache=True,
                eos_token_id=stop_id,
                pad_token_id=tokenizer.pad_token_id,
            )
        new_tokens = output[:, batch["input_ids"].shape[1]:]
        texts = tokenizer.batch_decode(new_tokens, skip_special_tokens=True)
        predictions += [parse_output(text) for text in texts]
    return predictions


def report(title: str, rows: list[dict], predictions: list[dict]) -> None:
    total = len(rows)
    valid = sum(
        p.get("user_state") in USER_STATES and p.get("context_label") in CONTEXT_LABELS
        for p in predictions
    )
    print(f"\n===== {title} ({total} mẫu) =====")
    print(f"JSON có đủ nhãn hợp lệ: {valid / total:.1%}")

    for key, labels in (("user_state", USER_STATES), ("context_label", CONTEXT_LABELS)):
        gold = [row["output"][key] for row in rows]
        guess = [str(p.get(key)) for p in predictions]
        correct = Counter(g for g, h in zip(gold, guess) if g == h)
        support, predicted = Counter(gold), Counter(guess)
        print(f"\n{key}: accuracy {sum(correct.values()) / total:.1%}")
        print(f"  {'nhãn':<26}{'recall':>8}{'số mẫu':>8}{'số đoán':>9}")
        for label in labels:
            recall = f"{correct[label] / support[label]:.0%}" if support[label] else "-"
            print(f"  {label:<26}{recall:>8}{support[label]:>8}{predicted[label]:>9}")

    print()
    for scenario in sorted({row["scenario_type"] for row in rows}):
        pairs = [(r, p) for r, p in zip(rows, predictions) if r["scenario_type"] == scenario]
        hits = sum(r["output"]["user_state"] == p.get("user_state") for r, p in pairs)
        print(f"user_state ở kịch bản {scenario}: {hits / len(pairs):.1%}")


# ---------------------------------------------------------------------------
def backup(path: Path) -> None:
    if not DRIVE_DIR.exists():
        return
    target = DRIVE_DIR / "smarthome-slm" / path.name
    try:
        if path.is_dir():
            shutil.copytree(path, target, dirs_exist_ok=True)
        else:
            target.parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(path, target)
        print("Đã sao lưu:", target)
    except OSError as error:
        print(f"CẢNH BÁO: không sao lưu được {path} lên Drive: {error}")


def main() -> None:
    # Đọc dữ liệu trước để thiếu file thì báo ngay, không phải chờ tải model
    train_rows = load_rows(DATA_DIR / "train.jsonl")
    val_rows = load_rows(DATA_DIR / "val.jsonl")
    test_path = DATA_DIR / "test.jsonl"
    eval_name = "test" if test_path.exists() else "val"
    eval_rows = load_rows(test_path) if test_path.exists() else val_rows

    model, tokenizer = FastLanguageModel.from_pretrained(
        model_name=MODEL_NAME,
        max_seq_length=MAX_SEQ_LENGTH,
        dtype=None,
        load_in_4bit=True,
    )
    if tokenizer.pad_token is None:
        tokenizer.pad_token = tokenizer.eos_token
    tokenizer.padding_side = "right"

    model = FastLanguageModel.get_peft_model(
        model,
        r=16,
        target_modules=["q_proj", "k_proj", "v_proj", "o_proj", "gate_proj", "up_proj", "down_proj"],
        lora_alpha=32,
        lora_dropout=0.05,
        bias="none",
        use_gradient_checkpointing="unsloth",
        random_state=42,
    )

    train_ds = tokenize_rows(train_rows, tokenizer, "train")
    val_ds = tokenize_rows(val_rows, tokenizer, "val")
    train(model, tokenizer, train_ds, val_ds)

    # Lưu LoRA ngay: nếu bước sau lỗi thì không phải train lại
    model.save_pretrained(str(ADAPTER_DIR))
    tokenizer.save_pretrained(str(ADAPTER_DIR))
    backup(ADAPTER_DIR)

    FastLanguageModel.for_inference(model)
    tokenizer.padding_side = "left"  # sinh theo batch phải đệm bên trái
    report(f"{eval_name}: đầy đủ đầu vào", eval_rows, predict(model, tokenizer, eval_rows))
    report(
        f"{eval_name}: bỏ vocal_acoustics",
        eval_rows,
        predict(model, tokenizer, eval_rows, drop_acoustics=True),
    )

    # Xuất GGUF Q8_0 (đổi thành "q4_k_m" nếu muốn bản nhẹ hơn)
    model.save_pretrained_gguf(str(GGUF_DIR), tokenizer, quantization_method="q8_0")
    gguf_files = sorted(WORK_DIR.rglob("*.gguf"))
    if not gguf_files:
        print(f"CẢNH BÁO: không thấy file .gguf trong {WORK_DIR}, hãy xem log xuất GGUF ở trên.")
    for path in gguf_files:
        print("File GGUF:", path)
        backup(path)
    if not DRIVE_DIR.exists():
        print(f"Chưa mount Drive: hãy tải {WORK_DIR} về trước khi Colab ngắt phiên.")


if __name__ == "__main__":
    main()