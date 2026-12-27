from typing import Literal, Optional, get_args
from pydantic import BaseModel, Field, field_validator, model_validator

# --- 1. Danh mục 6 phòng & chế độ thiết bị chuẩn hóa cho SmartHome ---
LocationType = Literal[
    "phòng khách",
    "phòng bếp",
    "phòng ngủ",
    "phòng làm việc",
    "cửa nhà",
    "phòng vệ sinh",
]

PresenceType = Literal[
    "ở một mình",
    "có người thân ở cạnh",
    "có khách/bạn bè",
    "trẻ nhỏ ở một mình",
    "người cao tuổi ở một mình",
]

# Mirrors ROOM_DEVICES in mobile-expo/App.js and MqttService.java.
ROOM_DEVICE_STATES = {
    "phòng khách": {"light": {"white", "warm", "movie", "off"}, "ac": {"on", "off"}, "fan": {"on", "off"}, "media": {"on", "off"}, "curtain": {"on", "off"}},
    "phòng bếp": {"stove": {"on", "off"}, "light": {"on", "off"}, "tableLight": {"on", "off"}, "hood": {"on", "off"}, "fan": {"on", "off"}},
    "phòng ngủ": {"light": {"white", "relax", "night", "off"}, "ac": {"on", "off"}, "fan": {"on", "off"}, "media": {"on", "off"}, "computer": {"on", "off"}, "curtain": {"on", "off"}},
    "phòng làm việc": {"light": {"on", "off"}, "deskLight": {"on", "off"}, "computer": {"on", "off"}, "ac": {"on", "off"}, "fan": {"on", "off"}, "curtain": {"on", "off"}},
    "cửa nhà": {"door": {"locked", "unlocked", "open"}, "light": {"on", "off"}},
    "phòng vệ sinh": {"light": {"on", "off"}, "vent": {"on", "off"}, "heater": {"on", "off"}},
}

DeviceStateType = Literal[
    # Chế độ đèn phòng khách (loại trừ nhau)
    "đèn phòng khách: sáng trắng",
    "đèn phòng khách: vàng ấm",
    "đèn phòng khách: xem phim",
    "đèn phòng khách: tắt",
    # Chế độ đèn phòng ngủ (loại trừ nhau)
    "đèn phòng ngủ: sáng trắng",
    "đèn phòng ngủ: thư giãn",
    "đèn phòng ngủ: đèn ngủ dịu",
    "đèn phòng ngủ: tắt",
    # Đèn các phòng khác
    "đèn bếp sáng",
    "đèn bàn ăn ấm",
    "đèn phòng làm việc bật",
    "đèn bàn làm việc bật",
    "đèn sảnh bật",
    "đèn phòng vệ sinh bật",
    # Thiết bị tiện nghi & an ninh
    "điều hòa bật",
    "quạt bật",
    "quạt hút mùi bật",
    "quạt thông gió bật",
    "tivi/loa đang bật",
    "máy tính/màn hình bật",
    "bếp/ấm đun đang bật",
    "bình nóng lạnh bật",
    "rèm đang mở",
    # Trạng thái cửa chính (loại trừ nhau)
    "cửa chính đang mở",
    "cửa chính chưa khóa",
    "cửa chính đã khóa",
    "không có thiết bị bật",
]

EXCLUSIVE_GROUPS = (
    {"đèn phòng khách: sáng trắng", "đèn phòng khách: vàng ấm", "đèn phòng khách: xem phim", "đèn phòng khách: tắt"},
    {"đèn phòng ngủ: sáng trắng", "đèn phòng ngủ: thư giãn", "đèn phòng ngủ: đèn ngủ dịu", "đèn phòng ngủ: tắt"},
    {"cửa chính đang mở", "cửa chính chưa khóa", "cửa chính đã khóa"},
)

EnvSoundType = Literal[
    "yên tĩnh",
    "tiếng mưa/gió lớn",
    "tiếng tivi/nhạc nền",
    "tiếng quạt/máy móc",
    "tiếng xe cộ ồn ào",
    "tiếng sinh hoạt bếp/nước",
    "tiếng động lạ/cạy cửa",
    "tiếng va chạm/đổ vỡ",
    "tiếng bước chân vội",
    "không rõ",
]

# --- 2. Đặc trưng ngữ điệu, âm sắc & tín hiệu phi ngôn ngữ (khớp App.js) ---
PitchType = Literal["thấp", "trung bình", "cao", "không rõ"]
PitchVarType = Literal["đều đều", "bình thường", "biến thiên mạnh", "không rõ"]
EnergyType = Literal["nhỏ/yếu", "vừa phải", "to/mạnh", "không rõ"]
RateType = Literal["chậm", "bình thường", "nhanh/dồn dập", "không rõ"]
TimbreType = Literal["trong rõ", "khàn/hụt hơi", "run/hụt hơi", "gắt/căng", "không rõ"]
HesitationType = Literal["không", "vừa", "nhiều", "không rõ"]
NonVerbalType = Literal["không", "thở dài", "cười nhẹ", "ngáp", "ho/hắng giọng", "nghẹn/nấc", "rên nhẹ", "la hét", "không rõ"]


class VocalAcoustics(BaseModel):
    pitch: PitchType = Field(..., description="Cao độ giọng nói (F0)")
    pitch_variation: PitchVarType = Field(..., description="Độ biến thiên ngữ điệu")
    energy: EnergyType = Field(..., description="Âm lượng / cường độ nói")
    speaking_rate: RateType = Field(..., description="Tốc độ nói")
    timbre: TimbreType = Field(..., description="Âm sắc giọng nói")
    hesitation: HesitationType = Field(..., description="Mức độ ngập ngừng, ngắt quãng")
    non_verbal: NonVerbalType = Field(default="không", description="Tín hiệu phi ngôn ngữ đi kèm")


# --- 3. Đầu vào chuẩn gửi cho SLM ---
class DeviceSnapshot(BaseModel):
    room: LocationType
    device: str
    state: str

    @model_validator(mode="after")
    def validate_device_state(self) -> "DeviceSnapshot":
        if self.device not in ROOM_DEVICE_STATES[self.room] or self.state not in ROOM_DEVICE_STATES[self.room][self.device]:
            raise ValueError(f"Thiết bị/trạng thái không hợp lệ: {self.room}/{self.device}:{self.state}")
        return self


class SmartHomeAction(DeviceSnapshot):
    pass


class SmartHomeInput(BaseModel):
    time: str = Field(..., pattern=r"^([01]\d|2[0-3]):[0-5]\d$", description="Giờ chuẩn hóa HH:MM")
    location: LocationType
    presence: PresenceType
    active_devices: list[DeviceStateType] = Field(..., min_length=1, max_length=12)
    environment_sound: EnvSoundType
    utterance: str = Field(..., min_length=1, max_length=250, description="Lời nói chuyển từ STT")
    vocal_acoustics: Optional[VocalAcoustics] = Field(
        default=None,
        description="Đặc trưng ngữ điệu và âm sắc (None khi thiếu dữ liệu hoặc chạy Ablation)",
    )
    device_states: list[DeviceSnapshot] = Field(default_factory=list, max_length=8)

    @field_validator("utterance", mode="before")
    @classmethod
    def strip_utterance(cls, v):
        if isinstance(v, str):
            return " ".join(v.strip().split())
        return v

    @field_validator("active_devices")
    @classmethod
    def validate_active_devices(cls, devices: list[str]) -> list[str]:
        if len(set(devices)) != len(devices):
            raise ValueError("active_devices không được chứa phần tử trùng lặp")
        if "không có thiết bị bật" in devices and len(devices) > 1:
            raise ValueError("'không có thiết bị bật' không thể đi cùng thiết bị khác")
        for group in EXCLUSIVE_GROUPS:
            conflict = group.intersection(devices)
            if len(conflict) > 1:
                raise ValueError(f"Các trạng thái loại trừ nhau trong active_devices: {sorted(conflict)}")
        return devices

    @model_validator(mode="after")
    def validate_device_snapshot(self) -> "SmartHomeInput":
        keys = [(item.room, item.device) for item in self.device_states]
        if len(keys) != len(set(keys)):
            raise ValueError("device_states không được chứa thiết bị trùng lặp")
        if any(item.room != self.location for item in self.device_states):
            raise ValueError("device_states chỉ được chứa thiết bị của location hiện tại")
        return self


# --- 4. Đầu ra chuẩn từ SLM (Schema v3: 10 x 12 = 120 tổ hợp) ---
UserState = Literal[
    "binh_thuong",
    "thoai_mai_vui_ve",
    "met_moi_kiet_suc",
    "buon_ngu_nham_mat",
    "doi_khat_nhu_cau_co_ban",
    "kho_chiu_moi_truong",
    "lo_au_bat_an",
    "buc_boi_cang_thang",
    "khan_cap_nguy_hiem",
    "thieu_thong_tin",
]

ContextLabel = Literal[
    "dieu_khien_truc_tiep",
    "nau_an_an_uong",
    "nghi_ngoi_ngu_nghi",
    "lam_viec_hoc_tap",
    "giai_tri_thu_gian",
    "tiep_khach_sum_hop",
    "dieu_chinh_tien_nghi",
    "roi_phong_di_vang",
    "thuc_day_khoi_dau",
    "canh_bao_an_ninh",
    "su_co_an_toan",
    "thieu_thong_tin",
]


class ArousalValence(BaseModel):
    arousal: Literal["thấp", "trung bình", "cao"]
    valence: Literal["tiêu cực", "trung tính", "tích cực"]


class SmartHomeOutput(BaseModel):
    user_state: UserState
    arousal_valence: ArousalValence
    context_label: ContextLabel
    reason: str = Field(..., min_length=5, max_length=220, description="Giải thích ngắn gọn bằng tiếng Việt")
    smarthome_suggestion: str = Field(..., min_length=3, max_length=180, description="Gợi ý hành động SmartHome")
    actions: list[SmartHomeAction] = Field(default_factory=list, max_length=16)
    guardrail_notes: list[str] = Field(default_factory=list, max_length=12)

    @field_validator("reason", "smarthome_suggestion", mode="before")
    @classmethod
    def strip_text(cls, v):
        if isinstance(v, str):
            return " ".join(v.strip().split())
        return v


# --- 5. Cấu trúc mẫu dữ liệu & Ràng buộc nhất quán nhãn ---
ScenarioType = Literal["dong_nhat", "mau_thuan_ham_y", "thieu_du_kien"]


class DatasetSample(BaseModel):
    id: str
    scenario_type: ScenarioType
    input: SmartHomeInput
    output: SmartHomeOutput

    @model_validator(mode="after")
    def validate_label_consistency(self) -> "DatasetSample":
        st = self.output.user_state
        ctx = self.output.context_label
        aro = self.output.arousal_valence.arousal
        val = self.output.arousal_valence.valence

        if st == "khan_cap_nguy_hiem" and ctx not in {"su_co_an_toan", "canh_bao_an_ninh"}:
            raise ValueError("khan_cap_nguy_hiem phải đi kèm context_label='su_co_an_toan' hoặc 'canh_bao_an_ninh'")
        if st == "thieu_thong_tin" and ctx != "thieu_thong_tin":
            raise ValueError("thieu_thong_tin phải đi kèm context_label='thieu_thong_tin'")
        if st != "thieu_thong_tin" and ctx == "thieu_thong_tin":
            raise ValueError("Chỉ được gán context_label='thieu_thong_tin' khi user_state='thieu_thong_tin'")
        if st == "thoai_mai_vui_ve" and val == "tiêu cực":
            raise ValueError("thoai_mai_vui_ve không thể có valence='tiêu cực'")
        if st == "buon_ngu_nham_mat" and aro == "cao":
            raise ValueError("buon_ngu_nham_mat không thể có arousal='cao'")
        if st in {"met_moi_kiet_suc", "lo_au_bat_an", "buc_boi_cang_thang", "khan_cap_nguy_hiem", "kho_chiu_moi_truong"} and val == "tích cực":
            raise ValueError(f"{st} không thể có valence='tích cực'")
        return self


# --- 6. Hằng số export dùng chung cho bộ sinh dữ liệu & benchmark ---
ALLOWED_LOCATIONS = list(get_args(LocationType))
ALLOWED_PRESENCES = list(get_args(PresenceType))
ALLOWED_DEVICES = list(get_args(DeviceStateType))
ALLOWED_ENV_SOUNDS = list(get_args(EnvSoundType))
ALLOWED_USER_STATES = list(get_args(UserState))
ALLOWED_CONTEXT_LABELS = list(get_args(ContextLabel))
ALLOWED_PITCH = list(get_args(PitchType))
ALLOWED_PITCH_VARS = list(get_args(PitchVarType))
ALLOWED_ENERGIES = list(get_args(EnergyType))
ALLOWED_RATES = list(get_args(RateType))
ALLOWED_TIMBRES = list(get_args(TimbreType))
ALLOWED_HESITATIONS = list(get_args(HesitationType))
ALLOWED_NON_VERBALS = list(get_args(NonVerbalType))
ALLOWED_AROUSALS = list(get_args(ArousalValence.model_fields["arousal"].annotation))
ALLOWED_VALENCES = list(get_args(ArousalValence.model_fields["valence"].annotation))
ALLOWED_SCENARIO_TYPES = list(get_args(ScenarioType))
ALLOWED_ROOM_DEVICE_STATES = [
    {"room": room, "device": device, "state": state}
    for room, devices in ROOM_DEVICE_STATES.items()
    for device, states in devices.items()
    for state in sorted(states)
]
ALLOWED_ACTION_ROOMS = list(ROOM_DEVICE_STATES)
ALLOWED_ACTION_DEVICES = sorted({device for devices in ROOM_DEVICE_STATES.values() for device in devices})
ALLOWED_ACTION_STATES = sorted({state for devices in ROOM_DEVICE_STATES.values() for states in devices.values() for state in states})
ALLOWED_ACTIONS = ALLOWED_ROOM_DEVICE_STATES
