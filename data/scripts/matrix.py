"""Ma trận ngữ cảnh để sinh dữ liệu SmartHome (10 user_state, 12 context_label)."""
from __future__ import annotations

import random
import re
import sys
import unicodedata
from pathlib import Path

PROJECT_ROOT = Path(__file__).resolve().parents[2]
if str(PROJECT_ROOT) not in sys.path:
    sys.path.insert(0, str(PROJECT_ROOT))

from server.schemas import (  # noqa: E402
    ALLOWED_CONTEXT_LABELS,
    ALLOWED_DEVICES,
    ALLOWED_ENV_SOUNDS,
    ALLOWED_LOCATIONS,
    ALLOWED_PRESENCES,
    ALLOWED_USER_STATES,
)

SCENARIO_TYPES = ("dong_nhat", "mau_thuan_ham_y", "thieu_du_kien")
NO_DEVICE = "không có thiết bị bật"

# ---------------------------------------------------------------------------
# Thiết bị theo phòng: mỗi nhóm exclusive chọn đúng 1; optional chọn 0-2
# ---------------------------------------------------------------------------
ROOM_DEVICE_CONFIG: dict[str, dict] = {
    "phòng khách": {
        "exclusive": [[
            "đèn phòng khách: sáng trắng", "đèn phòng khách: vàng ấm",
            "đèn phòng khách: xem phim", "đèn phòng khách: tắt",
        ]],
        "optional": ["điều hòa bật", "quạt bật", "tivi/loa đang bật", "rèm đang mở"],
    },
    "phòng ngủ": {
        "exclusive": [[
            "đèn phòng ngủ: sáng trắng", "đèn phòng ngủ: thư giãn",
            "đèn phòng ngủ: đèn ngủ dịu", "đèn phòng ngủ: tắt",
        ]],
        "optional": ["điều hòa bật", "quạt bật", "tivi/loa đang bật",
                     "máy tính/màn hình bật", "rèm đang mở"],
    },
    "cửa nhà": {
        "exclusive": [["cửa chính đang mở", "cửa chính chưa khóa", "cửa chính đã khóa"]],
        "optional": ["đèn sảnh bật"],
    },
    "phòng bếp": {
        "exclusive": [],
        "optional": ["đèn bếp sáng", "đèn bàn ăn ấm", "quạt hút mùi bật",
                     "bếp/ấm đun đang bật", "quạt bật"],
    },
    "phòng làm việc": {
        "exclusive": [],
        "optional": ["đèn phòng làm việc bật", "đèn bàn làm việc bật",
                     "máy tính/màn hình bật", "điều hòa bật", "quạt bật", "rèm đang mở"],
    },
    "phòng vệ sinh": {
        "exclusive": [],
        "optional": ["đèn phòng vệ sinh bật", "quạt thông gió bật", "bình nóng lạnh bật"],
    },
}

# ---------------------------------------------------------------------------
# Người nói
# ---------------------------------------------------------------------------
ADULTS = ("ở một mình", "có người thân ở cạnh", "có khách/bạn bè")
FAMILY = ("ở một mình", "có người thân ở cạnh")
CHILD = "trẻ nhỏ ở một mình"
ELDER = "người cao tuổi ở một mình"
EVERYONE = ADULTS + (CHILD, ELDER)

ADULT_PERSONAS = [
    "nhân viên văn phòng 28 tuổi, nói giọng trẻ trung",
    "người mẹ 38 tuổi, nói gần gũi",
    "người cha 45 tuổi, nói ngắn gọn",
    "sinh viên 21 tuổi, hay dùng khẩu ngữ",
    "kỹ sư làm việc tại nhà 33 tuổi",
    "chủ cửa hàng 50 tuổi, nói kiểu miền Nam",
    "giáo viên 41 tuổi, nói lịch sự kiểu miền Bắc",
]
CHILD_PERSONAS = ["bé gái 7 tuổi, xưng con", "bé trai 9 tuổi, xưng con"]
ELDER_PERSONAS = ["bà cụ 72 tuổi, xưng bà", "ông cụ 78 tuổi, xưng ông"]

# ---------------------------------------------------------------------------
# Tình huống
# ---------------------------------------------------------------------------
MORNING = ((5, 8),)
DAY = ((8, 17),)
MEAL = ((6, 8), (11, 13), (17, 20))
EVENING = ((17, 22),)
NIGHT = ((21, 26),)       # giờ >= 24 được quy đổi sang rạng sáng
LATE = ((23, 29),)
ANY = ((0, 24),)

QUIET = ("yên tĩnh",)
HOME = ("yên tĩnh", "tiếng quạt/máy móc", "tiếng tivi/nhạc nền")


def S(context, rooms, text, env=HOME, hours=ANY, who=ADULTS, require=(), forbid=()):
    return {
        "context": context, "rooms": (rooms,) if isinstance(rooms, str) else tuple(rooms),
        "text": text, "env": tuple(env), "hours": hours, "who": tuple(who),
        "require": tuple(require), "forbid": tuple(forbid),
    }


STATE_SITUATIONS: dict[str, list[dict]] = {
    "binh_thuong": [
        S("dieu_khien_truc_tiep", ("phòng khách", "phòng ngủ"), "Ra lệnh bật/tắt hoặc đổi chế độ một thiết bị, không kèm cảm xúc", who=EVERYONE),
        S("nau_an_an_uong", "phòng bếp", "Đang nấu bữa ăn thường ngày, cần hỗ trợ thiết bị bếp", ("tiếng sinh hoạt bếp/nước",), MEAL),
        S("lam_viec_hoc_tap", "phòng làm việc", "Chuẩn bị bắt đầu làm việc hoặc học bài như mọi ngày", HOME, DAY, FAMILY),
        S("roi_phong_di_vang", "cửa nhà", "Chuẩn bị đi ra ngoài, dặn tắt thiết bị hoặc khóa cửa", ("yên tĩnh", "tiếng xe cộ ồn ào"), DAY, FAMILY + (ELDER,)),
        S("thuc_day_khoi_dau", "phòng ngủ", "Vừa thức dậy tỉnh táo, muốn bắt đầu ngày mới", QUIET, MORNING, FAMILY + (ELDER,)),
        S("dieu_chinh_tien_nghi", ("phòng khách", "phòng làm việc"), "Muốn chỉnh nhẹ thiết bị theo thói quen, không hề khó chịu"),
    ],
    "thoai_mai_vui_ve": [
        S("giai_tri_thu_gian", "phòng khách", "Đang xem phim hoặc nghe nhạc rất thích thú", ("tiếng tivi/nhạc nền",), EVENING, EVERYONE, ("tivi/loa đang bật",)),
        S("tiep_khach_sum_hop", "phòng khách", "Bạn bè hoặc họ hàng đến chơi, không khí rôm rả", ("tiếng tivi/nhạc nền",), EVENING, ("có khách/bạn bè",)),
        S("tiep_khach_sum_hop", "phòng bếp", "Cả nhà quây quần ăn tiệc mừng", ("tiếng sinh hoạt bếp/nước",), EVENING, ("có người thân ở cạnh", "có khách/bạn bè")),
        S("nau_an_an_uong", "phòng bếp", "Hào hứng thử món mới và khen thơm ngon", ("tiếng sinh hoạt bếp/nước", "tiếng tivi/nhạc nền"), MEAL, FAMILY),
        S("lam_viec_hoc_tap", "phòng làm việc", "Vừa hoàn thành công việc hoặc bài tập sớm, phấn khởi", HOME, DAY, FAMILY + (CHILD,)),
        S("thuc_day_khoi_dau", "phòng ngủ", "Thức dậy sảng khoái vào ngày nghỉ", QUIET, MORNING, FAMILY),
    ],
    "met_moi_kiet_suc": [
        S("dieu_khien_truc_tiep", "cửa nhà", "Vừa về tới cửa sau hai tiếng kẹt xe, chân tay rã rời, nhờ nhà thông minh làm giúp",("tiếng xe cộ ồn ào", "yên tĩnh"), EVENING, FAMILY),
        S("lam_viec_hoc_tap", "phòng làm việc", "Làm việc liên tục quá nhiều giờ, đau mỏi vai gáy, đầu óc quá tải", HOME, ((15, 23),), FAMILY),
        S("nghi_ngoi_ngu_nghi", "phòng khách", "Đau nhức lưng sau cả ngày khuân vác, muốn ngồi nghỉ cho lại sức", HOME, EVENING),
        S("nau_an_an_uong", "phòng bếp", "Đứng bếp quá lâu, mỏi chân đau lưng, không còn sức làm tiếp", ("tiếng sinh hoạt bếp/nước",), MEAL, FAMILY + (ELDER,)),
        S("dieu_khien_truc_tiep", ("phòng khách", "phòng ngủ"), "Cơ thể rã rời sau buổi tập nặng, nhờ nhà thông minh làm giúp một việc", HOME, EVENING, FAMILY),
        S("giai_tri_thu_gian", "phòng khách", "Kiệt sức sau tuần làm thêm giờ, muốn nghe nhạc nhẹ để hồi sức", HOME, EVENING, FAMILY),
    ],
    "buon_ngu_nham_mat": [
        S("nghi_ngoi_ngu_nghi", "phòng ngủ", "Mắt díp lại, chuẩn bị đi ngủ", QUIET + ("tiếng quạt/máy móc",), NIGHT, FAMILY + (CHILD, ELDER)),
        S("nghi_ngoi_ngu_nghi", "phòng khách", "Ngủ gật trên sofa khi đang xem tivi", ("tiếng tivi/nhạc nền",), NIGHT, require=("tivi/loa đang bật",)),
        S("lam_viec_hoc_tap", "phòng làm việc", "Cố làm nốt việc nhưng gà gật liên tục", HOME, LATE, FAMILY),
        S("thuc_day_khoi_dau", "phòng ngủ", "Bị báo thức gọi dậy, mắt chưa mở nổi, còn ngái ngủ", QUIET, MORNING, FAMILY),
        S("dieu_khien_truc_tiep", "phòng ngủ", "Nằm trên giường lơ mơ, nhờ tắt đèn hoặc tivi", QUIET, LATE, FAMILY + (ELDER,)),
    ],
    "doi_khat_nhu_cau_co_ban": [
        S("nau_an_an_uong", "phòng bếp", "Bụng đói cồn cào, muốn nấu hoặc hâm đồ ăn ngay", ("yên tĩnh", "tiếng sinh hoạt bếp/nước"), MEAL, EVERYONE),
        S("nau_an_an_uong", "phòng bếp", "Khát khô cổ, muốn đun nước hoặc lấy nước uống", QUIET, ANY, EVERYONE),
        S("lam_viec_hoc_tap", "phòng làm việc", "Mải làm việc quên ăn, giờ đói và khát", HOME, DAY, FAMILY),
        S("giai_tri_thu_gian", "phòng khách", "Đang xem phim thì thèm đồ ăn vặt, nước uống", ("tiếng tivi/nhạc nền",), EVENING, require=("tivi/loa đang bật",)),
        S("dieu_khien_truc_tiep", "phòng vệ sinh", "Cần đi vệ sinh gấp hoặc cần tắm rửa, nhờ bật thiết bị", QUIET, ANY, EVERYONE),
    ],
    "kho_chiu_moi_truong": [
        S("dieu_chinh_tien_nghi", ("phòng khách", "phòng ngủ", "phòng làm việc"), "Phòng quá nóng, người nhễ nhại mồ hôi", HOME, DAY, EVERYONE, forbid=("điều hòa bật",)),
        S("dieu_chinh_tien_nghi", ("phòng khách", "phòng ngủ", "phòng làm việc"), "Điều hòa để quá thấp, phòng lạnh buốt", HOME, ANY, EVERYONE, ("điều hòa bật",)),
        S("dieu_chinh_tien_nghi", "phòng khách", "Đèn trắng quá chói, nhức mắt", HOME, EVENING, require=("đèn phòng khách: sáng trắng",)),
        S("nghi_ngoi_ngu_nghi", "phòng ngủ", "Muốn nằm nghỉ nhưng đèn quá chói", QUIET, NIGHT, require=("đèn phòng ngủ: sáng trắng",)),
        S("lam_viec_hoc_tap", "phòng làm việc", "Phòng quá tối, không đọc rõ tài liệu", HOME, EVENING, FAMILY + (CHILD,), forbid=("đèn phòng làm việc bật", "đèn bàn làm việc bật")),
        S("dieu_chinh_tien_nghi", "phòng khách", "Không khí ngột ngạt, bí bách vì đông người", ("tiếng tivi/nhạc nền",), EVENING, ("có khách/bạn bè",)),
        S("nau_an_an_uong", "phòng bếp", "Mùi dầu mỡ và khói thức ăn nồng nặc khó thở", ("tiếng sinh hoạt bếp/nước",), MEAL, require=("bếp/ấm đun đang bật",), forbid=("quạt hút mùi bật",)),
        S("dieu_chinh_tien_nghi", "phòng vệ sinh", "Phòng vệ sinh ẩm bí, có mùi khó chịu", QUIET, ANY, EVERYONE, forbid=("quạt thông gió bật",)),
    ],
    "lo_au_bat_an": [
        S("canh_bao_an_ninh", "cửa nhà", "Không chắc đã khóa cửa chưa, thấy bất an", ("yên tĩnh", "tiếng mưa/gió lớn"), NIGHT, EVERYONE),
        S("canh_bao_an_ninh", ("phòng ngủ", "phòng khách"), "Nằm một mình nghe tiếng lạ mơ hồ ngoài sân, sợ hãi", ("tiếng động lạ/cạy cửa", "tiếng mưa/gió lớn"), LATE, ("ở một mình", CHILD, ELDER)),
        S("lam_viec_hoc_tap", "phòng làm việc", "Hồi hộp lo lắng trước buổi thi hoặc buổi thuyết trình", QUIET, ANY, FAMILY),
        S("nghi_ngoi_ngu_nghi", "phòng ngủ", "Trằn trọc vì lo nghĩ, không yên tâm", QUIET + ("tiếng mưa/gió lớn",), LATE, FAMILY + (ELDER,)),
        S("roi_phong_di_vang", "cửa nhà", "Sắp đi xa, lo chưa tắt hết thiết bị và khóa cửa", ("yên tĩnh", "tiếng xe cộ ồn ào"), DAY, FAMILY),
    ],
    "buc_boi_cang_thang": [
        S("dieu_khien_truc_tiep", ("phòng khách", "phòng ngủ"), "Đã ra lệnh nhiều lần mà thiết bị phản hồi chậm hoặc làm sai, phát cáu", HOME),
        S("dieu_chinh_tien_nghi", ("phòng khách", "phòng ngủ"), "Quạt kêu lạch cạch inh tai, bực mình", ("tiếng quạt/máy móc",), require=("quạt bật",)),
        S("lam_viec_hoc_tap", "phòng làm việc", "Đang họp gấp mà xe cộ và hàng xóm ồn ào, bực dọc", ("tiếng xe cộ ồn ào",), DAY, FAMILY),
        S("lam_viec_hoc_tap", "phòng làm việc", "Sếp đổi yêu cầu sát hạn, căng thẳng và mỉa mai", HOME, ((9, 22),), FAMILY),
        S("giai_tri_thu_gian", "phòng khách", "Tivi/loa liên tục mất tiếng đúng đoạn hay, bực bội", ("tiếng tivi/nhạc nền",), EVENING, require=("tivi/loa đang bật",)),
        S("roi_phong_di_vang", "cửa nhà", "Đang vội đi làm mà khóa cửa thông minh không phản hồi", ("tiếng xe cộ ồn ào",), MORNING, FAMILY),
    ],
    "khan_cap_nguy_hiem": [
        S("su_co_an_toan", "phòng vệ sinh", "Trượt ngã đau, không đứng dậy được", ("tiếng va chạm/đổ vỡ", "tiếng sinh hoạt bếp/nước"), ANY, ("ở một mình", ELDER, CHILD)),
        S("su_co_an_toan", "phòng bếp", "Bếp bốc khói hoặc cháy, cần ngắt thiết bị và báo động", ("tiếng va chạm/đổ vỡ", "tiếng sinh hoạt bếp/nước"), MEAL, EVERYONE, ("bếp/ấm đun đang bật",)),
        S("su_co_an_toan", ("phòng ngủ", "phòng khách"), "Đột ngột tức ngực khó thở, cần gọi người thân", QUIET, ANY, ("ở một mình", ELDER)),
        S("canh_bao_an_ninh", "cửa nhà", "Có người lạ đang cạy cửa đột nhập", ("tiếng động lạ/cạy cửa",), LATE, EVERYONE, forbid=("cửa chính đang mở",)),
        S("canh_bao_an_ninh", "phòng ngủ", "Nghe kính vỡ và bước chân kẻ lạ trong nhà", ("tiếng va chạm/đổ vỡ", "tiếng bước chân vội"), LATE, ("ở một mình", CHILD, ELDER)),
    ],
    "thieu_thong_tin": [
        S("thieu_thong_tin", loc, text, ("không rõ", "yên tĩnh", "tiếng tivi/nhạc nền"), ANY, EVERYONE)
        for loc in ALLOWED_LOCATIONS
        for text in (
            "Nói một câu cụt, dùng đại từ mơ hồ (cái đó, chỗ kia), không rõ muốn gì",
            "STT chỉ bắt được một đoạn câu dở dang, không đoán được ý định",
            "Đang nói chuyện với người khác, câu lọt vào mic không phải yêu cầu rõ ràng",
            "Lẩm bẩm một mình, không đủ thông tin để suy ra trạng thái",
        )
    ],
}

# ---------------------------------------------------------------------------
# Phong cách nói
# ---------------------------------------------------------------------------
STATE_SPEECH_STYLES: dict[str, list[str]] = {
    "binh_thuong": ["câu lệnh gọn, trung tính", "câu hỏi hoặc nhờ vả bình thản"],
    "thoai_mai_vui_ve": ["hào hứng, có từ cảm thán vui", "thư thả, khen ngợi"],
    "met_moi_kiet_suc": [
        "than về cơ bắp, vai gáy, lưng, chân tay rã rời",
        "than quá tải vì công việc hoặc kẹt xe, câu kéo dài, đuối sức",
    ],
    "buon_ngu_nham_mat": ["lè nhè, kéo dài, nhắc đến ngủ hoặc díp mắt", "câu ngắn, lơ mơ"],
    "doi_khat_nhu_cau_co_ban": ["nói thẳng là đói, khát hoặc cần dùng ngay", "hỏi hoặc nhờ chuẩn bị thứ cơ thể đang cần"],
    "kho_chiu_moi_truong": [
        "nêu rõ cảm giác thể chất: nóng, lạnh, chói, tối, bí, nặng mùi",
        "yêu cầu chỉnh ngay nhiệt độ, ánh sáng hoặc không khí",
    ],
    "buc_boi_cang_thang": [
        "gắt gỏng, trách móc thiết bị hoặc tiếng ồn",
        "mỉa mai, hỏi vặn, nhấn mạnh sự bực dọc",
    ],
    "khan_cap_nguy_hiem": ["kêu cứu ngắn, gấp, lặp từ", "hô lệnh khẩn cấp, hoảng hốt"],
    "lo_au_bat_an": ["hỏi đi hỏi lại để chắc chắn", "ngập ngừng, rào đón, sợ có chuyện"],
    "thieu_thong_tin": ["câu cụt, mơ hồ, không bộc lộ cảm xúc"],
}

MASKED_SPEECH_STYLES: dict[str, str] = {
    "binh_thuong": "lời nghe như than thở hoặc đùa quá lên, nhưng giọng hoàn toàn bình thản",
    "thoai_mai_vui_ve": "giả vờ chê hoặc nói ngược, nhưng giọng cười vui",
    "met_moi_kiet_suc": "bảo mình vẫn ổn, vẫn làm được, nhưng hơi thở và giọng lộ rõ đã kiệt sức",
    "buon_ngu_nham_mat": "bảo mình còn tỉnh, xem thêm chút nữa, nhưng giọng lơ mơ díu lại",
    "doi_khat_nhu_cau_co_ban": "nói vòng vo, lịch sự về nhu cầu của mình thay vì nói thẳng",
    "kho_chiu_moi_truong": "khen ngược về môi trường (ví dụ khen phòng 'mát mẻ ghê' khi đang nóng)",
    "buc_boi_cang_thang": "lịch sự hoặc cảm ơn kiểu mỉa mai, giọng căng và gắt",
    "khan_cap_nguy_hiem": "trấn an 'không sao đâu' nhưng giọng và âm thanh cho thấy đang nguy hiểm",
    "lo_au_bat_an": "tỏ ra bình thường, hỏi bâng quơ, nhưng giọng run và ngập ngừng",
    "thieu_thong_tin": "câu mơ hồ",
}

# ---------------------------------------------------------------------------
# Khóa âm học cho 3 lớp dễ nhầm (phần tử đầu là giá trị mặc định)
# ---------------------------------------------------------------------------
ACOUSTIC_LOCKS: dict[str, dict[str, tuple[str, ...]]] = {
    "met_moi_kiet_suc": {
        "energy": ("nhỏ/yếu",),
        "speaking_rate": ("chậm",),
        "timbre": ("khàn/hụt hơi",),
        "non_verbal": ("thở dài",),
    },
    "kho_chiu_moi_truong": {
        "timbre": ("trong rõ", "gắt/căng"),
        "energy": ("vừa phải", "to/mạnh"),
        "speaking_rate": ("bình thường", "nhanh/dồn dập"),
        "non_verbal": ("không", "ho/hắng giọng"),
    },
    "buc_boi_cang_thang": {
        "timbre": ("gắt/căng",),
        "pitch_variation": ("biến thiên mạnh",),
        "energy": ("vừa phải", "to/mạnh"),
        "speaking_rate": ("nhanh/dồn dập", "bình thường"),
        "non_verbal": ("không", "ho/hắng giọng"),
    },
}

# Từ cấm trong lời thoại
_BANNED = {
    "met_moi_kiet_suc": re.compile(r"\b(buồn ngủ|ngáp|đi ngủ|nóng|lạnh|chói|tối)\b"),
    "buc_boi_cang_thang": re.compile(r"\b(buồn ngủ|ngáp|đi ngủ|ngả lưng)\b"),
}
# "tối" chỉ thời gian và tên thiết bị không bị tính là vi phạm
_HARMLESS = re.compile(r"bình nóng lạnh|\b(buổi|bữa|cơm|ăn) tối\b|\btối (nay|qua|mai|ưu)\b")


def find_banned_word(state: str, utterance: str) -> str | None:
    pattern = _BANNED.get(state)
    if pattern is None:
        return None
    text = _HARMLESS.sub(" ", unicodedata.normalize("NFC", utterance).lower())
    match = pattern.search(text)
    return match.group(0) if match else None


# ---------------------------------------------------------------------------
# Lấy mẫu
# ---------------------------------------------------------------------------
def _sample_time(hours: tuple) -> str:
    start, end = random.choice(hours)
    return f"{random.randrange(start, end) % 24:02d}:{random.randrange(60):02d}"


def _sample_devices(location: str, require: tuple, forbid: tuple) -> list[str]:
    config = ROOM_DEVICE_CONFIG[location]
    devices: list[str] = []
    for group in config["exclusive"]:
        forced = [d for d in require if d in group]
        devices.append(forced[0] if forced else random.choice([d for d in group if d not in forbid]))
    devices += [d for d in require if d in config["optional"]]
    pool = [d for d in config["optional"] if d not in devices and d not in forbid]
    extra = min(random.randint(0, 2), len(pool), 4 - len(devices))
    devices += random.sample(pool, max(extra, 0))
    return devices or [NO_DEVICE]


def sample_seed_context(target_state: str, scenario_type: str) -> dict:
    if target_state not in STATE_SITUATIONS:
        raise ValueError(f"user_state không hợp lệ: {target_state}")
    if target_state == "thieu_thong_tin":
        scenario_type = "thieu_du_kien"
    if scenario_type not in SCENARIO_TYPES:
        raise ValueError(f"scenario_type không hợp lệ: {scenario_type}")

    situation = random.choice(STATE_SITUATIONS[target_state])
    location = random.choice(situation["rooms"])
    presence = random.choice(situation["who"])
    personas = {CHILD: CHILD_PERSONAS, ELDER: ELDER_PERSONAS}.get(presence, ADULT_PERSONAS)

    if scenario_type == "mau_thuan_ham_y":
        style = MASKED_SPEECH_STYLES[target_state]
    else:
        style = random.choice(STATE_SPEECH_STYLES[target_state])
        if scenario_type == "thieu_du_kien" and target_state != "thieu_thong_tin":
            style += "; câu rất ngắn, thiếu chi tiết"

    return {
        "time": _sample_time(situation["hours"]),
        "location": location,
        "presence": presence,
        "active_devices": _sample_devices(location, situation["require"], situation["forbid"]),
        "environment_sound": random.choice(situation["env"]),
        "persona": random.choice(personas),
        "target_context": situation["context"],
        "situation": situation["text"],
        "speech_style": style,
        "scenario_type": scenario_type,
    }


def _self_check() -> None:
    assert set(STATE_SITUATIONS) == set(ALLOWED_USER_STATES), "Thiếu/thừa user_state"
    assert set(ROOM_DEVICE_CONFIG) == set(ALLOWED_LOCATIONS), "Thiếu/thừa phòng"
    used_contexts = set()
    for config in ROOM_DEVICE_CONFIG.values():
        for device in [d for g in config["exclusive"] for d in g] + config["optional"]:
            assert device in ALLOWED_DEVICES, f"Thiết bị lạ: {device}"
    for state, situations in STATE_SITUATIONS.items():
        for s in situations:
            used_contexts.add(s["context"])
            assert set(s["env"]) <= set(ALLOWED_ENV_SOUNDS), (state, s["text"])
            assert set(s["who"]) <= set(ALLOWED_PRESENCES), (state, s["text"])
            for room in s["rooms"]:
                config = ROOM_DEVICE_CONFIG[room]
                available = {d for g in config["exclusive"] for d in g} | set(config["optional"])
                assert set(s["require"]) <= available, (state, room, s["require"])
    assert used_contexts == set(ALLOWED_CONTEXT_LABELS), "Chưa phủ đủ context_label"


_self_check()

if __name__ == "__main__":
    import json

    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8")
    for name in ALLOWED_USER_STATES:
        print(name, json.dumps(sample_seed_context(name, "dong_nhat"), ensure_ascii=False))
