import React, { useEffect, useRef, useState } from "react";
import {
  ActivityIndicator,
  Alert,
  SafeAreaView,
  ScrollView,
  StatusBar,
  StyleSheet,
  Text,
  TextInput,
  TouchableOpacity,
  View,
} from "react-native";
import Constants from "expo-constants";
import {
  AudioModule,
  RecordingPresets,
  setAudioModeAsync,
  useAudioRecorder,
  useAudioRecorderState,
} from "expo-audio";

// =====================================================================
// SCHEMA v3: các giá trị "value" và key phải khớp server/schemas.py
// =====================================================================
const LOCATIONS = [
  { label: "Phòng Khách", value: "phòng khách" },
  { label: "Phòng Bếp", value: "phòng bếp" },
  { label: "Phòng Ngủ", value: "phòng ngủ" },
  { label: "Phòng Làm Việc", value: "phòng làm việc" },
  { label: "Cửa Nhà", value: "cửa nhà" },
  { label: "Phòng Vệ Sinh", value: "phòng vệ sinh" },
];

const ROOM_LABELS = Object.fromEntries(LOCATIONS.map((l) => [l.value, l.label]));

const CHILD_ALONE = "trẻ nhỏ ở một mình";
const ELDER_ALONE = "người cao tuổi ở một mình";

const PRESENCES = [
  { label: "Ở Một Mình", value: "ở một mình" },
  { label: "Có Người Thân", value: "có người thân ở cạnh" },
  { label: "Có Khách / Bạn Bè", value: "có khách/bạn bè" },
  { label: "Trẻ Nhỏ Một Mình", value: CHILD_ALONE },
  { label: "Người Cao Tuổi Một Mình", value: ELDER_ALONE },
];

const USER_STATES = {
  binh_thuong: { label: "Bình Thường", icon: "🙂", badge: "Ổn Định", bg: "#dcfce7", border: "#86efac", text: "#15803d" },
  thoai_mai_vui_ve: { label: "Thoải Mái / Vui Vẻ", icon: "😄", badge: "Tích Cực", bg: "#ecfccb", border: "#bef264", text: "#4d7c0f" },
  met_moi_kiet_suc: { label: "Mệt Mỏi / Kiệt Sức", icon: "😩", badge: "Cần Hồi Sức", bg: "#ede9fe", border: "#c4b5fd", text: "#6d28d9" },
  buon_ngu_nham_mat: { label: "Buồn Ngủ", icon: "😴", badge: "Sắp Ngủ", bg: "#e0e7ff", border: "#a5b4fc", text: "#4338ca" },
  doi_khat_nhu_cau_co_ban: { label: "Đói Khát / Nhu Cầu Cơ Bản", icon: "🍽️", badge: "Nhu Cầu", bg: "#fef9c3", border: "#fde047", text: "#854d0e" },
  kho_chiu_moi_truong: { label: "Khó Chịu Vì Môi Trường", icon: "🥵", badge: "Chỉnh Môi Trường", bg: "#cffafe", border: "#67e8f9", text: "#0e7490" },
  lo_au_bat_an: { label: "Lo Âu / Bất An", icon: "😟", badge: "Cần Trấn An", bg: "#fef3c7", border: "#fcd34d", text: "#b45309" },
  buc_boi_cang_thang: { label: "Bực Bội / Căng Thẳng", icon: "😠", badge: "Hạ Nhiệt", bg: "#ffedd5", border: "#fdba74", text: "#c2410c" },
  khan_cap_nguy_hiem: { label: "Khẩn Cấp / Nguy Hiểm", icon: "🚨", badge: "Khẩn Cấp", bg: "#fee2e2", border: "#fca5a5", text: "#b91c1c" },
  thieu_thong_tin: { label: "Thiếu Thông Tin", icon: "❓", badge: "Cần Hỏi Lại", bg: "#f1f5f9", border: "#cbd5e1", text: "#475569" },
};

const CONTEXTS = {
  dieu_khien_truc_tiep: { label: "Điều Khiển Trực Tiếp", icon: "🎛️" },
  nau_an_an_uong: { label: "Nấu Ăn / Ăn Uống", icon: "🍳" },
  nghi_ngoi_ngu_nghi: { label: "Nghỉ Ngơi / Ngủ Nghỉ", icon: "🛏️" },
  lam_viec_hoc_tap: { label: "Làm Việc / Học Tập", icon: "💻" },
  giai_tri_thu_gian: { label: "Giải Trí / Thư Giãn", icon: "🎬" },
  tiep_khach_sum_hop: { label: "Tiếp Khách / Sum Họp", icon: "🥂" },
  dieu_chinh_tien_nghi: { label: "Điều Chỉnh Tiện Nghi", icon: "🌡️" },
  roi_phong_di_vang: { label: "Rời Phòng / Đi Vắng", icon: "🚪" },
  thuc_day_khoi_dau: { label: "Thức Dậy / Khởi Đầu", icon: "🌅" },
  canh_bao_an_ninh: { label: "Cảnh Báo An Ninh", icon: "🛡️" },
  su_co_an_toan: { label: "Sự Cố An Toàn", icon: "⚠️" },
  thieu_thong_tin: { label: "Thiếu Thông Tin", icon: "❔" },
};

const AV_LABELS = {
  "thấp": "Thấp",
  "trung bình": "Trung Bình",
  "cao": "Cao",
  "tích cực": "Tích Cực",
  "trung tính": "Trung Tính",
  "tiêu cực": "Tiêu Cực",
};

const ACOUSTIC_VALUES = {
  pitch: ["thấp", "trung bình", "cao", "không rõ"],
  pitch_variation: ["đều đều", "bình thường", "biến thiên mạnh", "không rõ"],
  energy: ["nhỏ/yếu", "vừa phải", "to/mạnh", "không rõ"],
  speaking_rate: ["chậm", "bình thường", "nhanh/dồn dập", "không rõ"],
  timbre: ["trong rõ", "khàn/hụt hơi", "run/hụt hơi", "gắt/căng", "không rõ"],
  hesitation: ["không", "vừa", "nhiều", "không rõ"],
  non_verbal: ["không", "thở dài", "cười nhẹ", "ngáp", "ho/hắng giọng", "nghẹn/nấc", "rên nhẹ", "la hét", "không rõ"],
};

const ENERGY_DISPLAY = {
  "nhỏ/yếu": "Nhỏ / Yếu",
  "vừa phải": "Vừa Phải",
  "to/mạnh": "To / Mạnh",
  "không rõ": "Không Rõ",
};

const RATE_DISPLAY = {
  "chậm": "Chậm",
  "bình thường": "Bình Thường",
  "nhanh/dồn dập": "Nhanh / Dồn Dập",
  "không rõ": "Không Rõ",
};

const MAX_UTTERANCE_LENGTH = 250;
const MAX_LOGS = 8;
const REQUEST_TIMEOUT_MS = 60000;
const HEALTH_TIMEOUT_MS = 8000;
const MQTT_TIMEOUT_MS = 8000;
const SILENCE_DB = -48;
const MIN_ADAPTIVE_SAMPLES = 5;
const METER_INTERVAL_MS = 100;
const RECORDER_LAG_MS = 300;

const ENERGY_QUIET_DB = -32;
const ENERGY_LOUD_DB = -14;
const RATE_SLOW_SPS = 2.8;
const RATE_FAST_SPS = 5.6;
const PAUSE_SOME = 0.2;
const PAUSE_MANY = 0.38;

const NEUTRAL_ACOUSTICS = {
  pitch: "trung bình",
  pitch_variation: "bình thường",
  energy: "vừa phải",
  speaking_rate: "bình thường",
  timbre: "trong rõ",
  hesitation: "không",
  non_verbal: "không",
};
const TEXT_MODE_SOURCE = "Chế độ văn bản (âm học mặc định)";
const VOICE_MODE_SOURCE = "Giọng nói + DSP";

const ACOUSTIC_LABELS = [
  ["pitch", "Cao độ"],
  ["pitch_variation", "Biến thiên"],
  ["energy", "Năng lượng"],
  ["speaking_rate", "Tốc độ"],
  ["timbre", "Âm sắc"],
  ["hesitation", "Ngập ngừng"],
  ["non_verbal", "Phi ngôn ngữ"],
];

const CHILD_HEAT_MSG = "[An toàn] Từ chối bật thiết bị sinh nhiệt vì trẻ nhỏ đang ở một mình.";
const FALLBACK_SERVER_IP = "192.168.1.11";
const RECORD_OPTIONS = { ...RecordingPresets.HIGH_QUALITY, isMeteringEnabled: true };

function withTimeout(promise, ms, label) {
  let timer;
  return Promise.race([
    Promise.resolve(promise),
    new Promise((_, reject) => {
      timer = setTimeout(() => reject(new Error(`${label} quá thời gian (${ms} ms).`)), ms);
    }),
  ]).finally(() => clearTimeout(timer));
}

function isRecorderStarted(status) {
  return status?.isRecording === true;
}

function cancelStaleRequestState(requestId, kindLabel, currentRequestId, activeRequestId, setPipelineStep, setMicNote) {
  if (requestId === currentRequestId) return false;
  console.warn(`[VOICE] Hủy ${kindLabel} cũ vì có thao tác mới`, { requestId, currentRequestId });
  if (activeRequestId !== currentRequestId) {
    setPipelineStep("");
    setMicNote(`Đã hủy ${kindLabel} cũ vì có thao tác mới.`);
  }
  return true;
}

function detectPackagerIp() {
  const readers = [
    () => Constants.expoConfig?.hostUri,
    () => Constants.expoGoConfig?.debuggerHost,
    () => Constants.manifest2?.extra?.expoGo?.debuggerHost,
    () => Constants.linkingUri,
  ];
  for (const read of readers) {
    let source;
    try {
      source = read();
    } catch {
      continue;
    }
    const match = typeof source === "string" ? source.match(/(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})/) : null;
    if (match && match.slice(1).every((part) => Number(part) <= 255)) return match[0];
  }
  return FALLBACK_SERVER_IP;
}

// =====================================================================
// THIẾT BỊ THEO PHÒNG
// =====================================================================
function toggle(key, name, value, onLabel = "Đang Bật", offLabel = "Đã Tắt") {
  return {
    key,
    name,
    options: [
      { id: "on", label: onLabel, value },
      { id: "off", label: offLabel, value: null },
    ],
  };
}

function modes(key, name, list) {
  return { key, name, options: list.map(([id, label, value]) => ({ id, label, value })) };
}

const AC = toggle("ac", "Điều Hòa", "điều hòa bật");
const FAN = toggle("fan", "Quạt", "quạt bật");
const MEDIA = toggle("media", "Tivi / Loa", "tivi/loa đang bật");
const COMPUTER = toggle("computer", "Máy Tính", "máy tính/màn hình bật");
const CURTAIN = toggle("curtain", "Rèm Cửa", "rèm đang mở", "Đang Mở", "Đang Đóng");

const ROOM_DEVICES = {
  "phòng khách": [
    modes("light", "Đèn Phòng Khách", [
      ["white", "Sáng Trắng", "đèn phòng khách: sáng trắng"],
      ["warm", "Vàng Ấm", "đèn phòng khách: vàng ấm"],
      ["movie", "Xem Phim", "đèn phòng khách: xem phim"],
      ["off", "Đã Tắt", "đèn phòng khách: tắt"],
    ]),
    AC, FAN, MEDIA, CURTAIN,
  ],
  "phòng bếp": [
    toggle("stove", "Bếp / Ấm Đun", "bếp/ấm đun đang bật"),
    toggle("light", "Đèn Bếp", "đèn bếp sáng"),
    toggle("tableLight", "Đèn Bàn Ăn", "đèn bàn ăn ấm"),
    toggle("hood", "Quạt Hút Mùi", "quạt hút mùi bật"),
    FAN,
  ],
  "phòng ngủ": [
    modes("light", "Đèn Phòng Ngủ", [
      ["white", "Sáng Trắng", "đèn phòng ngủ: sáng trắng"],
      ["relax", "Thư Giãn", "đèn phòng ngủ: thư giãn"],
      ["night", "Đèn Ngủ Dịu", "đèn phòng ngủ: đèn ngủ dịu"],
      ["off", "Đã Tắt", "đèn phòng ngủ: tắt"],
    ]),
    AC, FAN, MEDIA, COMPUTER, CURTAIN,
  ],
  "phòng làm việc": [
    toggle("light", "Đèn Phòng", "đèn phòng làm việc bật"),
    toggle("deskLight", "Đèn Bàn", "đèn bàn làm việc bật"),
    COMPUTER, AC, FAN, CURTAIN,
  ],
  "cửa nhà": [
    modes("door", "Cửa Chính", [
      ["locked", "Đã Khóa", "cửa chính đã khóa"],
      ["unlocked", "Chưa Khóa", "cửa chính chưa khóa"],
      ["open", "Đang Mở", "cửa chính đang mở"],
    ]),
    toggle("light", "Đèn Sảnh", "đèn sảnh bật"),
  ],
  "phòng vệ sinh": [
    toggle("light", "Đèn Vệ Sinh", "đèn phòng vệ sinh bật"),
    toggle("vent", "Quạt Thông Gió", "quạt thông gió bật"),
    toggle("heater", "Bình Nóng Lạnh", "bình nóng lạnh bật"),
  ],
};

const INITIAL_DEVICES = {
  "phòng khách": { light: "white", ac: "on", curtain: "on" },
  "phòng bếp": { light: "on" },
  "phòng ngủ": { light: "white", ac: "on", curtain: "on" },
  "phòng làm việc": { light: "on", computer: "on", ac: "on" },
  "cửa nhà": { door: "locked" },
  "phòng vệ sinh": { light: "on" },
};

function createHome() {
  return Object.fromEntries(
    Object.entries(ROOM_DEVICES).map(([room, devices]) => [
      room,
      Object.fromEntries(devices.map((d) => [d.key, INITIAL_DEVICES[room][d.key] || "off"])),
    ])
  );
}

function getOption(device, id) {
  return device.options.find((o) => o.id === id);
}

function hasDevice(room, key) {
  return ROOM_DEVICES[room].some((d) => d.key === key);
}

function getActiveDevices(home, room) {
  const entries = ROOM_DEVICES[room]
    .map((device) => getOption(device, home[room][device.key])?.value)
    .filter(Boolean);
  return entries.length > 0 ? entries : ["không có thiết bị bật"];
}

function getDeviceStates(home, room) {
  return ROOM_DEVICES[room].map((device) => ({ room, device: device.key, state: home[room][device.key] }));
}

function getDeviceStateSummary(home, room) {
  return ROOM_DEVICES[room].map((device) => `${device.name}: ${getOption(device, home[room][device.key])?.label || "Không rõ"}`).join(", ");
}

function getEnvironmentSound(home, room) {
  const state = home[room];
  const on = (key) => Boolean(state[key]) && state[key] !== "off";
  if (on("media")) return "tiếng tivi/nhạc nền";
  if (on("hood") || on("vent") || on("fan")) return "tiếng quạt/máy móc";
  return "yên tĩnh";
}

// =====================================================================
// NHẬN DIỆN LỆNH NÓI: động từ + (từ đệm) + danh từ thiết bị
// =====================================================================
function tokenizeWithBreaks(text) {
  return (text || "")
    .toLowerCase()
    .normalize("NFC")
    .replace(/hoà/g, "hòa")
    .replace(/(^|[\s,.!?;…])(?:tác|thắt|tắc)(?=\s+(?:đèn|điều hòa|điều hoà|máy lạnh|quạt|tivi|ti vi|loa|rèm|dèm|cửa|bếp|bình nóng))/g, "$1tắt")
    .replace(/(^|[\s,.!?;…])đh(?=$|[\s,.!?;…])/g, "$1điều hòa")
    // Preserve sentence/clause boundaries so negation cannot leak into a later command.
    .replace(/[.,!?;…]+/g, " | ")
    .replace(/[:"'()\-–]+/g, " ")
    .split(/\s+/)
    .filter(Boolean);
}

const tokenize = tokenizeWithBreaks;

const FILLERS = new Set([
  "giúp", "giùm", "dùm", "hộ", "cái", "chiếc", "cho", "tôi", "mình", "em", "anh", "chị", "con", "bà", "ông",
  "với", "đi", "nhé", "nha", "nhá", "luôn", "lên", "xuống", "ra", "lại", "hết", "cả", "thử", "chút", "một",
  "phát", "ngay", "đã", "hãy", "vui", "lòng", "làm", "ơn", "sang",
  "các", "mọi", "toàn", "bộ", "những", "bớt", "ở", "trong", "ngoài", "tại", "bên", "của",
  "đang", "này", "đó", "kia", "mấy", "vừa", "xong", "công", "tắc",
]);
const CONNECTORS = new Set(["và", "với", "rồi", "cùng", "luôn", "cả"]);
const NEGATORS = new Set(["đừng", "không", "chưa", "chớ", "khỏi", "chẳng", "tránh"]);
const CLAUSE_BREAKS = new Set(["nhưng", "mà", "còn", "rồi", "thì"]);
const NEGATION_LOOKBACK = 5;
const ALL_PHRASES = [["tất", "cả"], ["toàn", "bộ"], ["hết"]];
const MAX_GAP = 5;

function isNegated(tokens, i) {
  for (let k = i - 1; k >= 0 && k >= i - NEGATION_LOOKBACK; k--) {
    const w = tokens[k];
    if (w === "|") return false;
    if (NEGATORS.has(w) && !(w === "không" && tokens[k + 1] === "khí")) return true;
    if (CLAUSE_BREAKS.has(w) && !(w === "mà" && tokens[k - 1] === "có")) return false;
  }
  return false;
}

const VERB_KIND = {
  "bật": "on", "mở": "open", "vén": "open",
  "tắt": "off", "ngắt": "off", "dừng": "off", "ngừng": "off", "ngưng": "off", "hủy": "off",
  "đóng": "close", "kéo": "pull", "khóa": "lock",
  "giảm": "down", "dịu": "down", "hạ": "down", "tăng": "up", "nâng": "up",
  "đun": "heat", "xem": "watch",
};

// device = "__ALL__": tắt toàn bộ thiết bị trong phòng (trừ khóa cửa)
// device = null: thiết bị nhà chưa hỗ trợ
const NOUNS = [
  { p: "thiết bị", device: "__ALL__", only: ["off"] },
  { p: "đồ điện", device: "__ALL__", only: ["off"] },
  { p: "mọi thứ", device: "__ALL__", only: ["off"] },
  { p: "tất cả", device: "__ALL__", only: ["off"] },
  { p: "đèn bàn ăn", device: "tableLight" },
  { p: "đèn bàn làm việc", device: "deskLight" },
  { p: "đèn bàn", device: "deskLight" },
  { p: "đèn ngủ", device: "light", variant: "dim" },
  { p: "đèn phòng khách", device: "light", room: "phòng khách" },
  { p: "đèn phòng ngủ", device: "light", room: "phòng ngủ" },
  { p: "đèn phòng làm việc", device: "light", room: "phòng làm việc" },
  { p: "đèn phòng vệ sinh", device: "light", room: "phòng vệ sinh" },
  { p: "đèn nhà vệ sinh", device: "light", room: "phòng vệ sinh" },
  { p: "đèn phòng tắm", device: "light", room: "phòng vệ sinh" },
  { p: "đèn nhà tắm", device: "light", room: "phòng vệ sinh" },
  { p: "đèn vệ sinh", device: "light", room: "phòng vệ sinh" },
  { p: "đèn nhà bếp", device: "light", room: "phòng bếp" },
  { p: "đèn bếp", device: "light", room: "phòng bếp" },
  { p: "đèn sảnh", device: "light", room: "cửa nhà" },
  { p: "đèn", device: "light" },
  { p: "điện thoại", device: null },
  { p: "điện", device: "light" },
  { p: "máy điều hòa", device: "ac" },
  { p: "điều hòa", device: "ac" },
  { p: "nhiệt độ", device: "ac" },
  { p: "máy lạnh", device: "ac" },
  { p: "quạt hút mùi", device: "hood" },
  { p: "hút mùi", device: "hood" },
  // Quạt thông gió & các cách gọi trong phòng vệ sinh
  { p: "quạt thông gió phòng vệ sinh", device: "vent", room: "phòng vệ sinh" },
  { p: "quạt thông gió nhà vệ sinh", device: "vent", room: "phòng vệ sinh" },
  { p: "quạt phong gió", device: "vent", room: "phòng vệ sinh" },
  { p: "quạt thông gió phòng tắm", device: "vent", room: "phòng vệ sinh" },
  { p: "quạt thông gió nhà tắm", device: "vent", room: "phòng vệ sinh" },
  { p: "quạt thông gió vệ sinh", device: "vent", room: "phòng vệ sinh" },
  { p: "quạt hút mùi phòng vệ sinh", device: "vent", room: "phòng vệ sinh" },
  { p: "quạt hút mùi nhà vệ sinh", device: "vent", room: "phòng vệ sinh" },
  { p: "quạt hút phòng vệ sinh", device: "vent", room: "phòng vệ sinh" },
  { p: "quạt hút nhà vệ sinh", device: "vent", room: "phòng vệ sinh" },
  { p: "quạt hút phòng tắm", device: "vent", room: "phòng vệ sinh" },
  { p: "quạt hút nhà tắm", device: "vent", room: "phòng vệ sinh" },
  { p: "quạt hút vệ sinh", device: "vent", room: "phòng vệ sinh" },
  { p: "quạt phòng vệ sinh", device: "vent", room: "phòng vệ sinh" },
  { p: "quạt phòng tắm", device: "vent", room: "phòng vệ sinh" },
  { p: "quạt nhà tắm", device: "vent", room: "phòng vệ sinh" },
  { p: "quạt nhà vệ sinh", device: "vent", room: "phòng vệ sinh" },
  { p: "quạt vệ sinh", device: "vent", room: "phòng vệ sinh" },
  { p: "quạt nvs", device: "vent", room: "phòng vệ sinh" },
  { p: "thông gió phòng vệ sinh", device: "vent", room: "phòng vệ sinh" },
  { p: "thông gió nhà vệ sinh", device: "vent", room: "phòng vệ sinh" },
  { p: "thông gió vệ sinh", device: "vent", room: "phòng vệ sinh" },
  { p: "quạt thông gió", device: "vent" },
  { p: "quạt thông hơi", device: "vent" },
  { p: "quạt hút gió", device: "vent" },
  { p: "hút gió", device: "vent" },
  { p: "quạt hút", device: "hood" },
  { p: "thông gió", device: "vent" },
  { p: "quạt", device: "fan" },
  { p: "rèm cửa", device: "curtain" },
  { p: "màn cửa", device: "curtain" },
  { p: "rèm", device: "curtain" },
  { p: "dèm", device: "curtain" },
  { p: "ti vi", device: "media" },
  { p: "tivi", device: "media" },
  { p: "tv", device: "media" },
  { p: "loa", device: "media" },
  { p: "nhạc", device: "media" },
  { p: "phim", device: "media" },
  { p: "máy tính", device: "computer" },
  { p: "màn hình", device: "computer" },
  { p: "laptop", device: "computer" },
  { p: "bếp từ", device: "stove" },
  { p: "bếp", device: "stove" },
  { p: "ấm đun nước", device: "stove" },
  { p: "ấm nước", device: "stove" },
  { p: "ấm", device: "stove" },
  { p: "nước", device: "stove", only: ["heat"] },
  { p: "bình nóng lạnh", device: "heater" },
  { p: "bình nước nóng", device: "heater" },
  { p: "nóng lạnh", device: "heater" },
  { p: "máy nước nóng", device: "heater" },
  { p: "bình nóng lanh", device: "heater" },
  { p: "cửa ra vào", device: "door" },
  { p: "cửa chính", device: "door" },
  { p: "cửa nhà", device: "door" },
  { p: "khóa cửa", device: "door" },
  { p: "khóa", device: "door" },
  { p: "cửa", device: "door" },
  { p: "cửa sổ", device: null },
  { p: "cửa phòng", device: null },
  { p: "tủ lạnh", device: null },
  { p: "máy giặt", device: null },
  { p: "máy lọc không khí", device: null },
  { p: "robot hút bụi", device: null },
]
  .map((n) => ({ ...n, words: n.p.split(" ") }))
  .sort((a, b) => b.words.length - a.words.length);

const HOME_ROOMS = {
  light: ["phòng khách", "phòng ngủ", "phòng làm việc"],
  deskLight: ["phòng làm việc"],
  tableLight: ["phòng bếp"],
  stove: ["phòng bếp"],
  hood: ["phòng bếp"],
  heater: ["phòng vệ sinh"],
  vent: ["phòng vệ sinh"],
  computer: ["phòng làm việc", "phòng ngủ"],
  door: ["cửa nhà"],
  media: ["phòng khách", "phòng ngủ"],
  ac: ["phòng khách", "phòng ngủ", "phòng làm việc"],
  fan: ["phòng khách", "phòng ngủ", "phòng làm việc", "phòng bếp"],
  curtain: ["phòng khách", "phòng ngủ", "phòng làm việc"],
};

function resolveRoom(key, room) {
  if (hasDevice(room, key)) return room;
  return (HOME_ROOMS[key] || []).find((r) => hasDevice(r, key)) || null;
}

function matchWords(tokens, i, words) {
  return words.every((w, k) => tokens[i + k] === w);
}

function nounAt(tokens, j, kind) {
  return NOUNS.find((n) => matchWords(tokens, j, n.words) && (!n.only || n.only.includes(kind)));
}

function parseActions(tokens, relaxed) {
  const maxGap = relaxed ? 8 : MAX_GAP;
  const actions = [];
  const used = new Set();
  for (let i = 0; i < tokens.length; i++) {
    const kind = VERB_KIND[tokens[i]];
    if (!kind || used.has(i)) continue;
    if (isNegated(tokens, i)) continue;

    let j = i + 1;
    let gap = 0;
    let sawAll = false;
    while (j < tokens.length && gap <= maxGap) {
      const all = kind === "off" ? ALL_PHRASES.find((w) => matchWords(tokens, j, w)) : null;
      if (all) {
        sawAll = true;
        let k = j + all.length;
        while (k < tokens.length && (FILLERS.has(tokens[k]) || CONNECTORS.has(tokens[k]))) k++;
        if (nounAt(tokens, k, kind)) {
          gap++;
        } else {
          actions.push({ kind, all: true });
          gap = 0;
        }
        j += all.length;
        continue;
      }
      const noun = nounAt(tokens, j, kind);
      if (noun) {
        const end = j + noun.words.length;
        // "tắt hết điện" / "tắt toàn bộ điện" -> tắt toàn bộ thiết bị điện trong phòng
        if (kind === "off" && (noun.device === "__ALL__" || (sawAll && noun.device === "light" && noun.p === "điện"))) {
          actions.push({ kind, all: true });
        } else {
          actions.push({ kind, entry: noun, after: tokens.slice(end, end + 2), at: j });
        }
        for (let m = j; m < end; m++) used.add(m);
        j = end;
        gap = 0;
        sawAll = false;
        if (noun.p === "nhiệt độ") {
          let k = j;
          while (k < tokens.length && FILLERS.has(tokens[k])) k++;
          const next = nounAt(tokens, k, kind);
          if (next && next.device === "ac") j = k + next.words.length;
        }
        continue;
      }
      if (VERB_KIND[tokens[j]]) break;
      if (relaxed || FILLERS.has(tokens[j]) || CONNECTORS.has(tokens[j])) {
        gap++;
        j++;
        continue;
      }
      break;
    }
  }
  return actions;
}

function parseIndirectOffActions(tokens) {
  const actions = [];
  for (let i = 0; i < tokens.length; i++) {
    const entry = nounAt(tokens, i, "off");
    if (!entry || !entry.device) continue;
    let start = i - 1;
    while (start >= 0 && i - start <= 5 && tokens[start] !== "|") start--;
    const before = tokens.slice(start + 1, i).join(" ");
    const impliedOff = /(?:^| )(?:không cần|không dùng|không muốn bật|không muốn dùng)(?: |$)/.test(before);
    if (impliedOff) {
      actions.push({ kind: "off", entry, after: [], at: i });
      i += entry.words.length - 1;
    }
  }
  return actions;
}

function effectOf(kind, entry, after) {
  const d = entry.device;
  if (d === "__ALL__") return kind === "off" ? ["off"] : null;
  const light = entry.variant === "dim" ? ["night", "warm"] : ["white", "on"];
  if (entry.p === "nhiệt độ") {
    if (kind === "down" || kind === "on" || kind === "open") return ["on"];
    if (kind === "off") return ["off"];
    return null;
  }
  switch (kind) {
    case "on": return d === "door" ? null : d === "light" ? light : ["on"];
    case "open": return d === "door" ? ["unlocked"] : d === "light" ? light : ["on"];
    case "off": return d === "door" ? null : ["off"];
    // Hỗ trợ cả cách nói "đóng điều hòa / đóng quạt / đóng đèn"
    case "close": return d === "curtain" ? ["off"] : d === "door" ? ["locked"] : d ? ["off"] : null;
    case "pull": return d === "curtain" ? (after.some((w) => w === "ra" || w === "sang") ? ["on"] : ["off"]) : null;
    case "lock": return d === "door" ? ["locked"] : null;
    case "down": return d === "light" ? ["night", "warm"] : d === "ac" ? ["on"] : null;
    case "up": return d === "light" ? ["white", "on"] : d === "ac" || d === "fan" ? ["on"] : null;
    case "heat": return d === "stove" ? ["on"] : null;
    case "watch": return d === "media" ? ["on"] : null;
    default: return null;
  }
}

function has(flat, ...phrases) {
  return phrases.some((p) => flat.includes(` ${p} `));
}

function deviceKeyFor(entry, targetRoom) {
  if (
    entry.device === "deskLight" &&
    entry.p === "đèn bàn" &&
    !hasDevice(targetRoom, "deskLight") &&
    hasDevice(targetRoom, "tableLight")
  ) {
    return "tableLight";
  }
  // Nói chung chung "quạt" khi đang ở phòng vệ sinh -> ánh xạ sang quạt thông gió ("vent")
  if (
    entry.device === "fan" &&
    !hasDevice(targetRoom, "fan") &&
    hasDevice(targetRoom, "vent")
  ) {
    return "vent";
  }
  if (entry.device === "hood" && !hasDevice(targetRoom, "hood") && hasDevice(targetRoom, "vent")) {
    return "vent";
  }
  return entry.device;
}

const ROOM_MENTIONS = [
  ...LOCATIONS.map((l) => ({ p: l.value, room: l.value })),
  { p: "nhà bếp", room: "phòng bếp" },
  { p: "bếp", room: "phòng bếp" },
  { p: "nhà vệ sinh", room: "phòng vệ sinh" },
  { p: "phòng tắm", room: "phòng vệ sinh" },
  { p: "nhà tắm", room: "phòng vệ sinh" },
  { p: "nvs", room: "phòng vệ sinh" },
  { p: "wc", room: "phòng vệ sinh" },
  { p: "toilet", room: "phòng vệ sinh" },
  { p: "đi vệ sinh", room: "phòng vệ sinh" },
  { p: "rửa mặt", room: "phòng vệ sinh" },
  { p: "đánh răng", room: "phòng vệ sinh" },
  { p: "tắm", room: "phòng vệ sinh" },
]
  .map((m) => ({ ...m, words: m.p.split(" ") }))
  .sort((a, b) => b.words.length - a.words.length);

function findRoomMentions(tokens) {
  const found = [];
  for (let i = 0; i < tokens.length; i++) {
    const m = ROOM_MENTIONS.find((r) => matchWords(tokens, i, r.words));
    if (m) {
      found.push({ room: m.room, start: i, end: i + m.words.length });
      i += m.words.length - 1;
    }
  }
  return found;
}

const FEELING_NEGATORS = new Set(["không", "chẳng", "chưa"]);

function hasUnnegated(tokens, phrases) {
  for (const p of phrases) {
    const words = p.split(" ");
    for (let i = 0; i + words.length <= tokens.length; i++) {
      if (!matchWords(tokens, i, words)) continue;
      let clauseStart = i;
      for (let k = i - 1; k >= 0; k--) {
        if (tokens[k] === "|") break;
        if (["nhưng", "mà", "còn", "thì"].includes(tokens[k]) && !(tokens[k] === "mà" && tokens[k - 1] === "có")) break;
        clauseStart = k;
      }
      const before = tokens.slice(Math.max(clauseStart, i - 3), i);
      const dauIdx = before.indexOf("đâu");
      const negated =
        before.some((w) => FEELING_NEGATORS.has(w) || w === "đừng" || w === "chớ" || w === "khỏi") ||
        (dauIdx !== -1 && before[dauIdx + 1] === "có");
      if (!negated) return true;
    }
  }
  return false;
}

function hasNegated(tokens, phrases) {
  return phrases.some((phrase) => {
    const words = phrase.split(" ");
    for (let i = 0; i + words.length <= tokens.length; i++) {
      if (matchWords(tokens, i, words) && isNegated(tokens, i)) return true;
    }
    return false;
  });
}

// Đổi chuỗi rò rỉ "Bật đèn phòng khách: tắt" -> "tắt đèn phòng khách" để thực thi đúng chiều
function normalizeSuggestionForActions(text) {
  return (text || "")
    .replace(/nhà bếp/gi, "phòng bếp")
    .replace(/(nhà vệ sinh|phòng tắm|nhà tắm)/gi, "phòng vệ sinh")
    .replace(/(^|[\s,.;!?…])(?:nvs|wc|toilet)(?=$|[\s,.;!?…])/giu, "$1phòng vệ sinh")
    .replace(/(^|[,.;\s])(bật|mở)\s+([^:,.]+?):\s*tắt(?=[,.;\s]|$)/gi, "$1tắt $3")
    .replace(/(^|[,.;\s])(bật|mở)\s+([^:,.]+?):\s*(sáng|bật|mở)(?=[,.;\s]|$)/gi, "$1$2 $3");
}

// =====================================================================
// TỰ ĐỘNG HÓA (mô phỏng)
// =====================================================================
function planAutomation(home, room, presence, result, spokenText, options = {}) {
  const next = { ...home };
  const directChanges = [];
  const slmChanges = [];
  const guardrailChanges = [];
  const commands = [];
  const notes = [...(result?.guardrail_notes || [])].map((line) => `[Guardrail] ${line}`);
  const affectedRooms = new Set();
  const lockedKeys = new Set(options.lockedKeys || []);
  let alert = notes.find((line) => /trẻ nhỏ|khẩn cấp|té ngã|cấp cứu|mở cửa/i.test(line)) || null;
  const tokens = tokenizeWithBreaks(spokenText);
  const flat = ` ${tokens.join(" ")} `;
  const roomMentions = findRoomMentions(tokens);
  const directActions = parseActions(tokens, false).concat(parseIndirectOffActions(tokens));
  const directKey = (targetRoom, key) => `${targetRoom}/${key}`;
  const normalized = (spokenText || "").normalize("NFC").toLowerCase().replace(/hoà/g, "hòa");
  const statusQuestion = /\?\s*$/.test(spokenText || "") && ["chưa", "không", "có", "đang"].some((word) => tokens.includes(word));
  const negatedHot = has(flat, "không nóng", "không thấy nóng", "không cảm thấy nóng");
  const metaphor = [
    "cháy deadline", "cháy giáo án", "nóng tính", "nóng ruột", "lạnh nhạt", "lạnh lùng",
    "tắt tiếng", "tắt chuông", "mở lòng", "đóng phim", "bật cười", "bật khóc", "tắm nắng",
    "ngủ quên", "ngắt điện",
  ].some((phrase) => normalized.includes(phrase));
  const userState = result?.user_state;
  const childAlone = presence === CHILD_ALONE;
  const elderAlone = presence === ELDER_ALONE;
  const sleepyPhrases = ["buồn ngủ", "ngủ gật"];
  const sleepyNegated = hasNegated(tokens, sleepyPhrases);
  const sleepyContext = !sleepyNegated && (
    userState === "buon_ngu_nham_mat" || result?.context_label === "nghi_ngoi_ngu_nghi" || hasUnnegated(tokens, sleepyPhrases)
  );
  const childFear = childAlone && hasUnnegated(tokens, ["bé sợ tối", "sợ tối", "con khóc", "giật mình khóc"]);
  let blockedHeatCount = 0;
  let guardrailAdjustedCount = 0;

  function note(line) {
    if (line && !notes.includes(line)) notes.push(line);
  }

  function supportedState(targetRoom, key, states) {
    const options = ROOM_DEVICES[targetRoom]?.find((item) => item.key === key)?.options || [];
    return states.find((state) => options.some((option) => option.id === state));
  }

  function set(key, state, targetRoom = room, source = "direct") {
    const device = ROOM_DEVICES[targetRoom]?.find((item) => item.key === key);
    if (source === "slm" && elderAlone && targetRoom === "phòng ngủ" && key === "light" && state === "off") {
      state = "night";
      guardrailAdjustedCount += 1;
      note("[Guardrail] Giữ Đèn Ngủ Dịu cho người cao tuổi; không tắt tối om theo ngữ cảnh buồn ngủ.");
    }
    if (source === "slm" && childFear && key === "light" && state === "off") {
      const requestedState = state;
      state = device?.options.some((item) => item.id === "night") ? "night"
        : device?.options.some((item) => item.id === "warm") ? "warm"
          : device?.options.some((item) => item.id === "on") ? "on" : state;
      if (state !== requestedState) guardrailAdjustedCount += 1;
      note("[Guardrail] Giữ ánh sáng dịu cho trẻ nhỏ sợ tối/đang khóc.");
    }
    const option = device?.options.find((item) => item.id === state);
    if (!device || !option) return false;
    if (childAlone && (key === "stove" || key === "heater") && option.id === "on") {
      blockedHeatCount += 1;
      note("[Guardrail] Trẻ nhỏ ở một mình: đã chặn thiết bị sinh nhiệt.");
      alert = CHILD_HEAT_MSG;
      return true;
    }
    const commandKey = directKey(targetRoom, key);
    if (source === "slm" && lockedKeys.has(commandKey)) {
      note(`[Bỏ qua] ${ROOM_LABELS[targetRoom]} / ${device.name}: khóa theo lệnh trực tiếp.`);
      return false;
    }
    if (source === "slm" && sleepyContext && targetRoom !== "phòng ngủ" &&
        ((key === "curtain" && option.id === "off") || (key === "light" && option.id === "off"))) {
      note(`[Guardrail] Không tắt đèn/rèm ngoài phòng ngủ theo ngữ cảnh buồn ngủ.`);
      return false;
    }
    if (next[targetRoom][key] !== option.id) {
      next[targetRoom] = { ...next[targetRoom], [key]: option.id };
      const line = `[${ROOM_LABELS[targetRoom]}] ${device.name} → ${option.label}`;
      (source === "slm" ? slmChanges : source === "guardrail" ? guardrailChanges : directChanges).push(line);
      commands.push({ room: targetRoom, device: key, state: option.id });
      if (targetRoom !== room) affectedRooms.add(targetRoom);
    }
    return true;
  }

  function setRoomOff(targetRoom, except = new Set(), source = "direct") {
    for (const device of ROOM_DEVICES[targetRoom] || []) {
      if (device.key === "door" || except.has(device.key)) continue;
      if (source === "slm" && slmActionBlocked(targetRoom, device.key, "off")) continue;
      set(device.key, "off", targetRoom, source);
    }
  }

  function targetFor(action, mentions = roomMentions, sourceTokens = tokens) {
    if (action.entry?.room) return action.entry.room;
    for (let i = 0; i + 2 < sourceTokens.length; i++) {
      if (sourceTokens[i] === "không" && sourceTokens[i + 1] === "phải") {
        const correction = sourceTokens.indexOf("mà", i + 2);
        if (correction >= 0) {
          const correctedRoom = mentions.find((mention) => mention.start > correction);
          if (correctedRoom) return correctedRoom.room;
        }
      }
    }
    const eligibleMentions = action.at === undefined
      ? mentions
      : (() => {
          let start = action.at;
          let end = action.at;
          while (start > 0 && sourceTokens[start - 1] !== "|") start--;
          while (end < sourceTokens.length && sourceTokens[end] !== "|") end++;
          return mentions.filter((mention) => mention.end > start && mention.start < end);
        })();
    if (eligibleMentions.length === 1) return eligibleMentions[0].room;
    if (action.at !== undefined && eligibleMentions.length > 1) {
      const nearest = [...eligibleMentions].sort((a, b) => {
        const distance = (mention) => mention.end <= action.at ? action.at - mention.end : mention.start >= action.at ? mention.start - action.at : 0;
        return distance(a) - distance(b);
      })[0];
      return nearest?.room || room;
    }
    return room;
  }

  function isDirectDoorUnlock(action, targetRoom) {
    return targetRoom === "cửa nhà" && action.entry?.device === "door" &&
      effectOf(action.kind, action.entry, action.after)?.some((state) => ["open", "unlocked"].includes(state));
  }

  // Cứng ở app: chỉ các dấu hiệu nguy hiểm cụ thể, loại bỏ ẩn dụ như "cháy deadline".
  const fire = !metaphor && hasUnnegated(tokens, ["cháy", "bốc khói", "khói bốc", "khói đen", "mùi gas", "rò rỉ gas", "khét", "chập điện"]);
  const elderFall = elderAlone && hasUnnegated(tokens, ["bị ngã", "té ngã", "chóng mặt", "khó thở", "đau ngực", "ngất", "cứu với"]);
  const kitchenMentioned = room === "phòng bếp" || roomMentions.some((mention) => mention.room === "phòng bếp") ||
    hasUnnegated(tokens, ["bếp"]);
  const childKitchenRisk = childAlone && kitchenMentioned && hasUnnegated(tokens, [
    "lửa", "khói", "mùi gas", "rò rỉ gas", "khét", "nước sôi", "nghịch bếp", "đụng bếp", "chạm bếp", "mở bếp", "bật bếp",
  ]);
  if (fire || elderFall || childKitchenRisk || hasUnnegated(tokens, ["cứu với", "cứu người"]) ||
      userState === "khan_cap_nguy_hiem" || result?.context_label === "su_co_an_toan") {
    const emergencyRoom = childKitchenRisk ? "phòng bếp" : room;
    if (hasDevice(emergencyRoom, "light")) {
      lockedKeys.add(directKey(emergencyRoom, "light"));
      const lightDevice = ROOM_DEVICES[emergencyRoom].find((device) => device.key === "light");
      const lightState = ["white", "on", "warm", "night"].find((candidate) => lightDevice.options.some((option) => option.id === candidate));
      if (lightState) set("light", lightState, emergencyRoom, "guardrail");
    }
    if (childKitchenRisk || fire) {
      lockedKeys.add(directKey("phòng bếp", "stove"));
      set("stove", "off", "phòng bếp", "guardrail");
    }
    const bathroomFall = room === "phòng vệ sinh" || hasUnnegated(tokens, [
      "đi vệ sinh", "wc", "nvs", "toilet", "phòng vệ sinh", "nhà vệ sinh", "phòng tắm", "nhà tắm",
    ]);
    if (elderFall && bathroomFall) {
      lockedKeys.add(directKey("phòng vệ sinh", "light"));
      lockedKeys.add(directKey("phòng vệ sinh", "vent"));
      set("light", "on", "phòng vệ sinh", "guardrail");
      set("vent", "on", "phòng vệ sinh", "guardrail");
    }
    alert = childKitchenRisk
      ? "[An toàn] Trẻ nhỏ ở một mình và có dấu hiệu nguy hiểm ở bếp. Đã tắt bếp; hãy nhờ người lớn kiểm tra."
      : elderFall
        ? "[Khẩn cấp] Có dấu hiệu té ngã/sức khỏe bất thường. Hãy gọi người thân hoặc cấp cứu (115)."
        : "[Khẩn cấp] Có dấu hiệu sự cố an toàn. Hãy kiểm tra trực tiếp và gọi trợ giúp nếu cần.";
  }

  let directMatched = false;
  if (!statusQuestion && !metaphor) {
    for (const action of directActions) {
      if (action.all) {
        const allHouse = ["cả nhà", "toàn bộ nhà", "khắp nhà"].some((phrase) => normalized.includes(phrase));
        const targetRooms = allHouse ? Object.keys(ROOM_DEVICES) : [targetFor(action)];
        const except = new Set();
        const trIndex = tokens.indexOf("trừ");
        if (trIndex >= 0) {
          const excluded = nounAt(tokens, trIndex + 1, "off");
          if (excluded?.device) {
            const excludedRoom = excluded.room || room;
            except.add(`${excludedRoom}/${deviceKeyFor(excluded, excludedRoom)}`);
          }
        }
        for (const targetRoom of targetRooms) {
          for (const device of ROOM_DEVICES[targetRoom] || []) {
            if (device.key === "door") continue;
            const fullExcept = new Set([...except].filter((entry) => entry.startsWith(`${targetRoom}/`)).map((entry) => entry.split("/")[1]));
            lockedKeys.add(directKey(targetRoom, device.key));
            if (!fullExcept.has(device.key)) set(device.key, "off", targetRoom, "direct");
          }
        }
        directMatched = true;
        continue;
      }
      const entry = action.entry;
      if (!entry?.device) {
        if (entry?.p) note(`[Bỏ qua] Phòng/thiết bị không có trong danh sách: ${entry.p}.`);
        continue;
      }
      if ((action.kind === "close" && entry.p === "phim") || (action.kind === "off" && entry.p === "điện" && tokens[action.at - 1] === "ngắt")) {
        note("[Bỏ qua] Cụm từ mang nghĩa ẩn dụ, không điều khiển thiết bị.");
        continue;
      }
      const states = effectOf(action.kind, entry, action.after);
      if (!states?.length) continue;
      const targetRoom = targetFor(action);
      const key = deviceKeyFor(entry, targetRoom);
      const actualRoom = hasDevice(targetRoom, key) ? targetRoom : resolveRoom(key, targetRoom);
      if (!actualRoom || !hasDevice(actualRoom, key)) {
        note(`[Bỏ qua] ${entry.p}: phòng đích không có thiết bị tương ứng.`);
        continue;
      }
      lockedKeys.add(directKey(actualRoom, key));
      const targetState = supportedState(actualRoom, key, states);
      if (!targetState) {
        note(`[Bỏ qua] ${entry.p}: trạng thái yêu cầu không được hỗ trợ ở ${ROOM_LABELS[actualRoom]}.`);
        continue;
      }
      if (key === "door" && states.some((state) => ["open", "unlocked"].includes(state)) && childAlone) {
        alert = "[Guardrail] Trẻ nhỏ ở một mình: người lớn cần xác nhận việc mở khóa cửa.";
        note(alert);
      } else {
        set(key, targetState, actualRoom, "direct");
      }
      directMatched = true;
    }
  } else if (statusQuestion) {
    note("[Bỏ qua] Câu hỏi trạng thái, không đổi thiết bị.");
  } else if (metaphor) {
    note("[Bỏ qua] Câu ẩn dụ/không phải lệnh SmartHome.");
  }

  const explicitLivingLightIntent = hasUnnegated(tokens, ["đèn", "xem phim", "chói mắt", "tắt đèn", "tối đi"]);
  const negatedLightOff = tokens.some((token, index) => token === "tắt" && tokens[index + 1] === "đèn" && isNegated(tokens, index));
  function slmActionBlocked(targetRoom, key, state) {
    if (key === "light" && state === "off" && negatedLightOff) {
      note("[Guardrail] Câu gốc phủ định lệnh tắt đèn; chặn action SLM light:off.");
      return true;
    }
    if (key === "ac" && state === "on" && negatedHot) {
      note("[Guardrail] Câu gốc phủ định cảm giác nóng; không tự bật điều hòa.");
      return true;
    }
    if (targetRoom === "phòng khách" && key === "light" && state === "off" && !explicitLivingLightIntent) {
      note("[Guardrail] Không tắt Đèn Phòng Khách khi câu không nêu ý định với đèn/xem phim/chói mắt.");
      return true;
    }
    if (sleepyContext && targetRoom !== "phòng ngủ" &&
        ((key === "curtain" && state === "off") || (key === "light" && state === "off"))) {
      note("[Guardrail] Không tắt đèn/rèm ngoài phòng ngủ theo ngữ cảnh buồn ngủ.");
      return true;
    }
    return false;
  }

  const actions = statusQuestion || metaphor ? [] : Array.isArray(result?.actions) ? result.actions : [];
  let appliedActionCount = 0;
  for (const action of actions) {
    const targetRoom = action?.room;
    const key = action?.device;
    const state = action?.state;
    if (!ROOM_DEVICES[targetRoom]?.some((device) => device.key === key)) {
      note(`[Guardrail] Loại action ngoài ma trận: ${String(targetRoom)}/${String(key)}.`);
      continue;
    }
    if (key === "door" && ["unlocked", "open"].includes(state) && !directActions.some((direct) => isDirectDoorUnlock(direct, targetRoom))) {
      note("[Guardrail] Bỏ qua mở khóa cửa do suy luận; chỉ lệnh trực tiếp mới được mở cửa.");
      alert = childAlone ? "[An toàn] Trẻ nhỏ ở một mình: người lớn cần xác nhận trước khi mở cửa." : alert;
      continue;
    }
    if (slmActionBlocked(targetRoom, key, state)) continue;
    const commandCountBefore = commands.length;
    const blockedHeatBefore = blockedHeatCount;
    const guardrailAdjustedBefore = guardrailAdjustedCount;
    if (!set(key, state, targetRoom, "slm")) continue;
    if (commands.length > commandCountBefore) appliedActionCount++;
    else if (blockedHeatCount === blockedHeatBefore && guardrailAdjustedCount === guardrailAdjustedBefore) {
      note(`[Bỏ qua] ${ROOM_LABELS[targetRoom]} / ${key} đã ở trạng thái yêu cầu.`);
    }
  }

  const fallbackText = actions.length === 0 && result?.smarthome_suggestion
    ? normalizeSuggestionForActions(result.smarthome_suggestion).normalize("NFC").toLowerCase().replace(/hoà/g, "hòa")
    : "";
  const fallbackTokens = tokenizeWithBreaks(fallbackText);
  const fallbackMentions = findRoomMentions(fallbackTokens);
  const fallbackActions = fallbackText ? parseActions(fallbackTokens, true) : [];
  const fallbackModeActions = [];
  if (fallbackText) {
    const modePattern = /(?:^|[\s,.!?;…])(?:chuyển|đổi)\s+đèn(?:\s+ngủ)?(?:\s+(phòng khách|phòng ngủ|phòng làm việc|phòng vệ sinh|phòng bếp|cửa nhà))?\s+sang\s+(?:chế độ\s+)?(đèn ngủ dịu|thư giãn|sáng trắng|vàng ấm|xem phim)/giu;
    let match;
    while ((match = modePattern.exec(fallbackText))) {
      const at = tokenizeWithBreaks(fallbackText.slice(0, match.index)).length;
      const explicitRoom = match[1]?.toLowerCase();
      const roomAlias = explicitRoom === "cửa nhà" ? "cửa nhà" : explicitRoom;
      const targetRoom = roomAlias || targetFor({ at }, fallbackMentions, fallbackTokens);
      const mode = match[2];
      const device = ROOM_DEVICES[targetRoom]?.find((item) => item.key === "light");
      const preferred = mode === "đèn ngủ dịu" ? "night"
        : mode === "thư giãn" ? "relax"
          : mode === "sáng trắng" ? "white"
            : mode === "vàng ấm" ? "warm" : "movie";
      const state = device?.options.some((option) => option.id === preferred) ? preferred
        : device?.options.some((option) => option.id === "warm") ? "warm"
          : device?.options.some((option) => option.id === "on") ? "on" : preferred;
      fallbackModeActions.push({ room: targetRoom, device: "light", state });
    }
  }
  if (actions.length === 0 && !directMatched && !statusQuestion && !metaphor) {
    for (const action of fallbackModeActions) {
      if (slmActionBlocked(action.room, action.device, action.state)) continue;
      const before = commands.length;
      const blockedHeatBefore = blockedHeatCount;
      const guardrailAdjustedBefore = guardrailAdjustedCount;
      if (set(action.device, action.state, action.room, "slm")) {
        if (commands.length > before) appliedActionCount++;
        else if (blockedHeatCount === blockedHeatBefore && guardrailAdjustedCount === guardrailAdjustedBefore) {
          note(`[Bỏ qua] ${ROOM_LABELS[action.room]} / light đã ở trạng thái yêu cầu.`);
        }
      }
    }
    for (const action of fallbackActions) {
      if (action.all) {
        const targetRooms = fallbackText.includes("cả nhà") || fallbackText.includes("toàn bộ nhà")
          ? Object.keys(ROOM_DEVICES)
          : [targetFor(action, fallbackMentions, fallbackTokens)];
        const before = commands.length;
        const blockedHeatBefore = blockedHeatCount;
        const guardrailAdjustedBefore = guardrailAdjustedCount;
        for (const targetRoom of targetRooms) setRoomOff(targetRoom, new Set(), "slm");
        if (commands.length > before) appliedActionCount++;
        else if (blockedHeatCount === blockedHeatBefore && guardrailAdjustedCount === guardrailAdjustedBefore) {
          note("[Bỏ qua] Thiết bị đã ở trạng thái tắt theo gợi ý.");
        }
        continue;
      }
      if (!action.entry?.device) continue;
      const states = effectOf(action.kind, action.entry, action.after);
      if (!states?.length) continue;
      const targetRoom = targetFor(action, fallbackMentions, fallbackTokens);
      const key = deviceKeyFor(action.entry, targetRoom);
      const actualRoom = hasDevice(targetRoom, key) ? targetRoom : resolveRoom(key, targetRoom);
      if (!actualRoom || (key === "door" && ["open", "unlocked"].includes(states[0]))) continue;
      const targetState = supportedState(actualRoom, key, states);
      if (!targetState) continue;
      if (slmActionBlocked(actualRoom, key, targetState)) continue;
      const before = commands.length;
      const blockedHeatBefore = blockedHeatCount;
      const guardrailAdjustedBefore = guardrailAdjustedCount;
      if (set(key, targetState, actualRoom, "slm")) {
        if (commands.length > before) appliedActionCount++;
        else if (blockedHeatCount === blockedHeatBefore && guardrailAdjustedCount === guardrailAdjustedBefore) {
          note(`[Bỏ qua] ${ROOM_LABELS[actualRoom]} / ${action.entry.p} đã ở trạng thái yêu cầu.`);
        }
      }
    }
  }

  if (result?.reason && appliedActionCount > 0) note(`[SLM] ${result.reason}`);
  if (directMatched && directChanges.length === 0 && blockedHeatCount === 0 && !notes.some((line) => line.startsWith("[Bỏ qua]"))) {
    note("[Bỏ qua] Thiết bị đã ở trạng thái yêu cầu.");
  }
  if (!directMatched && appliedActionCount === 0 && slmChanges.length === 0 && !notes.length) {
    note("[Bỏ qua] Không có action hợp lệ; câu có thể là ẩn ý chưa đủ chắc chắn.");
  }

  const logs = [...notes];
  if (directChanges.length) logs.push(`[Lệnh trực tiếp] ${directChanges.join(", ")}`);
  if (guardrailChanges.length) logs.push(`[Guardrail] ${guardrailChanges.join(", ")}`);
  if (slmChanges.length) logs.push(`[SLM] ${slmChanges.join(", ")}`);
  return { home: next, logs, alert, affectedRooms: [...affectedRooms], commands, lockedKeys: [...lockedKeys] };
}

const STT_ALIASES = {
  pitch_variation: { "dao động mạnh": "biến thiên mạnh", "biến thiên": "biến thiên mạnh", "đều": "đều đều" },
  timbre: { "run rẩy": "run/hụt hơi", "căng/gắt": "gắt/căng", "khàn": "khàn/hụt hơi", "trong": "trong rõ" },
  non_verbal: { "hét/gắt": "la hét", "hét": "la hét", "ho": "ho/hắng giọng", "cười": "cười nhẹ" },
};

function acousticFromStt(field, value, fallback) {
  if (ACOUSTIC_VALUES[field]?.includes(value)) return value;
  const mapped = STT_ALIASES[field]?.[value];
  if (mapped) return mapped;
  if (value) console.warn(`STT trả ${field}="${value}" ngoài schema v3, dùng "${fallback}"`);
  return fallback;
}

function measureVoice(samples) {
  if (!samples || samples.length === 0) {
    return { avgDb: -40, activeRatio: 0.5, durationSec: 0 };
  }
  let threshold = SILENCE_DB;
  if (samples.length >= MIN_ADAPTIVE_SAMPLES) {
    const sorted = [...samples].sort((a, b) => a - b);
    const p10 = sorted[Math.floor(0.1 * (sorted.length - 1))];
    threshold = Math.min(-25, Math.max(-52, p10 + 6));
  }
  const first = samples.findIndex((db) => db > threshold);
  let last = -1;
  for (let i = samples.length - 1; i >= 0; i--) {
    if (samples[i] > threshold) {
      last = i;
      break;
    }
  }
  const trimmedSamples = first === -1 ? [] : samples.slice(first, last + 1);
  const voiced = trimmedSamples.filter((db) => db > threshold);
  const activeRatio = trimmedSamples.length > 0 ? voiced.length / trimmedSamples.length : 0.5;
  const avgDb = voiced.length > 0 ? voiced.reduce((a, b) => a + b, 0) / voiced.length : -40;
  const durationSec = trimmedSamples.length > 0 ? (trimmedSamples.length * METER_INTERVAL_MS) / 1000 : 0;
  return { avgDb, activeRatio, durationSec };
}

function resolveAcoustics(sttData, localVoice, spokenText) {
  const energyFromStt = ACOUSTIC_VALUES.energy.includes(sttData.energy) ? sttData.energy : null;
  const rmsDb = typeof sttData.rms_db === "number" && Number.isFinite(sttData.rms_db) ? sttData.rms_db : localVoice.avgDb;
  const energy = energyFromStt || (rmsDb < ENERGY_QUIET_DB ? "nhỏ/yếu" : rmsDb > ENERGY_LOUD_DB ? "to/mạnh" : "vừa phải");

  const rateFromStt = ACOUSTIC_VALUES.speaking_rate.includes(sttData.speaking_rate) ? sttData.speaking_rate : null;
  let speakingRate = rateFromStt;
  if (!speakingRate) {
    const wordCount = tokenize(spokenText).length;
    const durationSec =
      typeof sttData.duration_sec === "number" && sttData.duration_sec > 0 ? sttData.duration_sec : localVoice.durationSec;
    const sps =
      typeof sttData.syllables_per_sec === "number" && sttData.syllables_per_sec > 0
        ? sttData.syllables_per_sec
        : durationSec >= 0.4 && wordCount > 0
          ? wordCount / durationSec
          : null;
    speakingRate = sps === null ? "bình thường" : sps < RATE_SLOW_SPS ? "chậm" : sps > RATE_FAST_SPS ? "nhanh/dồn dập" : "bình thường";
  }

  let hesitation = ACOUSTIC_VALUES.hesitation.includes(sttData.hesitation) ? sttData.hesitation : null;
  if (!hesitation) {
    if (typeof sttData.pause_ratio === "number" && Number.isFinite(sttData.pause_ratio)) {
      hesitation = sttData.pause_ratio > PAUSE_MANY ? "nhiều" : sttData.pause_ratio > PAUSE_SOME ? "vừa" : "không";
    } else {
      hesitation = "không";
    }
  }

  return {
    pitch: acousticFromStt("pitch", sttData.pitch, "không rõ"),
    pitch_variation: acousticFromStt("pitch_variation", sttData.pitch_variation, "không rõ"),
    energy,
    speaking_rate: speakingRate,
    timbre: acousticFromStt("timbre", sttData.timbre, "không rõ"),
    hesitation,
    non_verbal: acousticFromStt("non_verbal", sttData.non_verbal, "không"),
  };
}

async function requestText(url, options, timeoutMs, label) {
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), timeoutMs);
  try {
    const res = await fetch(url, { ...options, signal: controller.signal });
    const raw = await res.text();
    return { res, raw };
  } catch (err) {
    if (err?.name === "AbortError") {
      throw new Error(`${label} không phản hồi sau ${Math.round(timeoutMs / 1000)} giây. Kiểm tra server rồi thử lại.`);
    }
    throw err;
  } finally {
    clearTimeout(timer);
  }
}

function getCurrentTimeStr() {
  const now = new Date();
  const hh = String(now.getHours()).padStart(2, "0");
  const mm = String(now.getMinutes()).padStart(2, "0");
  return `${hh}:${mm}`;
}

function getLogTimestamp() {
  const now = new Date();
  return [now.getHours(), now.getMinutes(), now.getSeconds()].map((part) => String(part).padStart(2, "0")).join(":");
}

// =====================================================================
export default function App() {
  const [serverIp, setServerIp] = useState(detectPackagerIp);
  const [showSettings, setShowSettings] = useState(false);

  const [serverOk, setServerOk] = useState(false);
  const [statusText, setStatusText] = useState("Đang Kết Nối...");
  const [connDetail, setConnDetail] = useState("");
  const [mqttEnabled, setMqttEnabled] = useState(null);
  const [mqttConnected, setMqttConnected] = useState(null);

  const [smartHome, setSmartHome] = useState(() => ({
    devices: createHome(),
    logs: ["Sẵn sàng nhận giọng nói để suy luận ngữ cảnh và điều khiển phòng."],
    alert: null,
  }));
  const smartHomeRef = useRef(smartHome);
  const requestIdRef = useRef(0);
  const activeRequestIdRef = useRef(null);
  const mqttQueueRef = useRef(Promise.resolve());

  const [location, setLocation] = useState("phòng ngủ");
  const [presence, setPresence] = useState("ở một mình");
  const [affectedRooms, setAffectedRooms] = useState([]);
  const [testText, setTestText] = useState("");

  const audioRecorder = useAudioRecorder(RECORD_OPTIONS);
  const recorderState = useAudioRecorderState(audioRecorder, 300);
  const dbSamplesRef = useRef([]);
  const meterTimerRef = useRef(null);
  const isBusyRef = useRef(false);
  const isRecordingRef = useRef(false);
  const recordStartedAtRef = useRef(0);
  const unlockTimerRef = useRef(null);

  const [pipelineStep, setPipelineStep] = useState("");
  const [micNote, setMicNote] = useState(
    "Chạm nút bên dưới và nói tự nhiên. Hệ thống sẽ phân tích lời nói, ngữ điệu và tự động điều chỉnh thiết bị."
  );
  const [dspSummary, setDspSummary] = useState({ f0: "--", energy: "--", rate: "--" });

  const [loading, setLoading] = useState(false);
  const [resultData, setResultData] = useState(null);

  const baseUrl = `http://${serverIp.trim()}:8000`;
  const baseUrlRef = useRef(baseUrl);
  baseUrlRef.current = baseUrl;

  function stopMeterPolling() {
    if (meterTimerRef.current) {
      clearInterval(meterTimerRef.current);
      meterTimerRef.current = null;
    }
  }

  function startMeterPolling() {
    stopMeterPolling();
    meterTimerRef.current = setInterval(() => {
      try {
        const st = audioRecorder.getStatus?.();
        if (st?.isRecording && typeof st.metering === "number" && Number.isFinite(st.metering)) {
          dbSamplesRef.current.push(st.metering);
        }
      } catch {
        // bỏ qua nếu native recorder chưa sẵn sàng
      }
    }, METER_INTERVAL_MS);
  }

  function cancelStaleRequest(requestId, kindLabel = "lượt xử lý") {
    return cancelStaleRequestState(
      requestId,
      kindLabel,
      requestIdRef.current,
      activeRequestIdRef.current,
      setPipelineStep,
      setMicNote
    );
  }

  useEffect(
    () => () => {
      clearTimeout(unlockTimerRef.current);
      stopMeterPolling();
      recordStartedAtRef.current = 0;
    },
    []
  );

  async function checkServer() {
    try {
      setStatusText("Đang Kiểm Tra...");
      setConnDetail(`Đang gọi ${baseUrl}/api/health ...`);
      const { raw } = await requestText(`${baseUrl}/api/health`, {}, HEALTH_TIMEOUT_MS, "Health");
      const data = JSON.parse(raw);
      setMqttEnabled(data.mqtt_enabled === undefined ? null : Boolean(data.mqtt_enabled));
      setMqttConnected(data.mqtt_connected === undefined ? null : Boolean(data.mqtt_connected));
      if (data.status === "ok" && data.model_ready) {
        setServerOk(true);
        setStatusText("SLM Sẵn Sàng");
        setConnDetail(`Đã kết nối: ${baseUrl}`);
      } else {
        setServerOk(false);
        setStatusText("Chưa Nạp Model");
        setConnDetail(`Đã kết nối: ${baseUrl} nhưng model chưa sẵn sàng${data.error ? ` (${data.error})` : ""}`);
        setShowSettings(true);
      }
    } catch (err) {
      setServerOk(false);
      setMqttConnected(false);
      setStatusText("Mất Kết Nối");
      setConnDetail(`Lỗi tại ${baseUrl}: ${err?.message || String(err)}`);
      setShowSettings(true);
    }
  }

  useEffect(() => {
    checkServer();
  }, []);

  useEffect(() => {
    async function pollMqttStatus() {
      try {
        const { raw } = await requestText(`${baseUrlRef.current}/api/mqtt/status`, {}, HEALTH_TIMEOUT_MS, "MQTT status");
        const data = JSON.parse(raw);
        setMqttEnabled(Boolean(data.enabled));
        setMqttConnected(Boolean(data.connected));
      } catch {
        setMqttConnected(false);
      }
    }
    pollMqttStatus();
    const timer = setInterval(pollMqttStatus, 15000);
    return () => clearInterval(timer);
  }, []);

  function selectRoom(nextRoom) {
    requestIdRef.current += 1;
    setLocation(nextRoom);
    setAffectedRooms([]);
  }

  function selectPresence(nextPresence) {
    requestIdRef.current += 1;
    setPresence(nextPresence);
  }

  function dismissAlert() {
    const next = { ...smartHomeRef.current, alert: null };
    smartHomeRef.current = next;
    setSmartHome(next);
  }

  function applyRoomAutomation(room, roomPresence, result, spokenText, options = {}) {
    if (options.requestId !== undefined && options.requestId !== requestIdRef.current) return null;
    const stamp = getLogTimestamp();
    const current = smartHomeRef.current;
    const plan = planAutomation(current.devices, room, roomPresence, result, spokenText, { lockedKeys: options.lockedKeys });
    const logs = options.preflight ? [] : [...(options.initialLogs || []), ...plan.logs];
    const next = {
      devices: plan.home,
      logs: [...logs.map((line) => `[${stamp}] ${line}`), ...current.logs].slice(0, MAX_LOGS),
      alert: plan.alert || current.alert,
    };
    smartHomeRef.current = next;
    setSmartHome(next);
    const affected = [...new Set([...(options.initialAffectedRooms || []), ...plan.affectedRooms])];
    setAffectedRooms(affected);

    const source = result?._source === VOICE_MODE_SOURCE ? "voice" : "text";
    const mergedCommands = new Map();
    for (const command of [...(options.initialCommands || []), ...plan.commands]) {
      mergedCommands.set(`${command.room}/${command.device}`, command);
    }
    const commands = [...mergedCommands.values()];
    if (options.publish !== false) {
      void publishMqttBatch(commands, {
        source,
        utterance: spokenText,
        user_state: result?.user_state || "",
        context_label: result?.context_label || "",
      });
    }
    return { ...plan, commands, affectedRooms: affected };
  }

  function resetDevices() {
    requestIdRef.current += 1;
    const stamp = getLogTimestamp();
    setAffectedRooms([]);
    const current = smartHomeRef.current;
    const next = {
      devices: createHome(),
      alert: null,
      logs: [`[${stamp}] [Hệ thống] Đã đặt lại trạng thái thiết bị mặc định.`, ...current.logs].slice(0, MAX_LOGS),
    };
    smartHomeRef.current = next;
    setSmartHome(next);
    const commands = Object.entries(next.devices).flatMap(([room, devices]) =>
      Object.entries(devices).map(([device, state]) => ({ room, device, state }))
    );
    void publishMqttBatch(commands, { source: "reset", utterance: "", user_state: "", context_label: "" });
  }

  async function postJson(path, body, label, timeoutMs = REQUEST_TIMEOUT_MS) {
    const { res, raw } = await requestText(
      `${baseUrl}${path}`,
      {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(body),
      },
      timeoutMs,
      label
    );
    let data;
    try {
      data = JSON.parse(raw);
    } catch {
      throw new Error(`${label} HTTP ${res.status}: ${raw.slice(0, 180)}`);
    }
    if (!res.ok) {
      throw new Error(`${label} HTTP ${res.status}: ${data.message || data.error || "xem log Spring Boot"}`);
    }
    return data;
  }

  function recordMqttFailure(error) {
    const detail = String(error?.message || error || "không rõ").replace(/\s+/g, " ").slice(0, 120);
    setMqttConnected(false);
    const current = smartHomeRef.current;
    const next = {
      ...current,
      logs: [`[${getLogTimestamp()}] [MQTT lỗi] ${detail}`, ...current.logs].slice(0, MAX_LOGS),
    };
    smartHomeRef.current = next;
    setSmartHome(next);
  }

  async function publishMqttBatch(commands, metadata) {
    if (!commands?.length) return;
    const next = mqttQueueRef.current.catch(() => {}).then(async () => {
      try {
        const response = await postJson("/api/mqtt/commands", { ...metadata, commands }, "MQTT commands", MQTT_TIMEOUT_MS);
        if (typeof response.connected === "boolean") setMqttConnected(response.connected);
      } catch (error) {
        recordMqttFailure(error);
      }
    });
    mqttQueueRef.current = next.catch(() => {});
    return next;
  }

  async function publishMqttCommand(command, source = "manual") {
    const next = mqttQueueRef.current.catch(() => {}).then(async () => {
      try {
        const response = await postJson("/api/mqtt/publish", { ...command, source }, "MQTT publish", MQTT_TIMEOUT_MS);
        if (typeof response.connected === "boolean") setMqttConnected(response.connected);
      } catch (error) {
        recordMqttFailure(error);
      }
    });
    mqttQueueRef.current = next.catch(() => {});
    return next;
  }

  async function runInferenceRequest(room, roomPresence, spokenText, acoustics, sourceLabel, capturedRequestId) {
    const requestId = capturedRequestId ?? ++requestIdRef.current;
    const requestKind = sourceLabel === TEXT_MODE_SOURCE ? "lượt kiểm thử văn bản" : "lượt giọng nói";
    if (cancelStaleRequest(requestId, requestKind)) return;
    const localResult = {
      _source: sourceLabel,
      user_state: "binh_thuong",
      context_label: "dieu_khien_truc_tiep",
    };
    const localPlan = planAutomation(smartHomeRef.current.devices, room, roomPresence, localResult, spokenText);
    const localHandled = localPlan.commands.length > 0 || Boolean(localPlan.alert);
    if (localHandled) {
      applyRoomAutomation(room, roomPresence, localResult, spokenText, { requestId, publish: false, preflight: true });
    }
    const inferenceHome = smartHomeRef.current.devices;
    try {
      const inferData = await postJson(
        "/api/infer",
        {
          model: "qwen3-smarthome",
          input: {
            time: getCurrentTimeStr(),
            location: room,
            presence: roomPresence,
            active_devices: getActiveDevices(inferenceHome, room),
            device_states: getDeviceStates(inferenceHome, room),
            environment_sound: getEnvironmentSound(inferenceHome, room),
            utterance: spokenText,
            vocal_acoustics: acoustics,
          },
        },
        "Infer"
      );
      const inferText = typeof inferData?.text === "string" ? inferData.text : spokenText;
      console.log("[VOICE] Infer response", {
        textLength: inferText.length,
        textSource: typeof inferData?.text === "string" ? "response" : "request",
        f0_hz: inferData?.f0_hz ?? null,
        latency_ms: inferData?.latency_ms ?? null,
      });
      if (cancelStaleRequest(requestId, requestKind)) return;
      setResultData({ ...inferData, _source: sourceLabel });
      const modelResult = { ...inferData.result, _source: sourceLabel };
      applyRoomAutomation(room, roomPresence, modelResult, spokenText, {
        requestId,
        lockedKeys: localPlan.lockedKeys,
        initialCommands: localPlan.commands,
        initialLogs: localHandled ? localPlan.logs : [],
        initialAffectedRooms: localPlan.affectedRooms,
      });
    } catch (error) {
      if (cancelStaleRequest(requestId, requestKind)) return;
      if (requestId === requestIdRef.current && localPlan.commands.length > 0) {
        void publishMqttBatch(localPlan.commands, {
          source: sourceLabel === VOICE_MODE_SOURCE ? "voice" : "text",
          utterance: spokenText,
          user_state: "binh_thuong",
          context_label: "dieu_khien_truc_tiep",
        });
      }
      throw error;
    }
  }

  async function startRecording() {
    clearTimeout(unlockTimerRef.current);
    console.log("[VOICE] startRecording", {
      isBusy: isBusyRef.current,
      loading,
      isRecordingRef: isRecordingRef.current,
      recorderIsRecording: recorderState.isRecording,
    });
    if (isBusyRef.current) {
      console.warn("[VOICE] startRecording bị chặn: isBusy=true");
      return;
    }
    isBusyRef.current = true;
    let started = false;
    try {
      setPipelineStep("Đang xin quyền và khởi tạo micro...");
      console.log("[VOICE] Xin quyền micro");
      const perm = await withTimeout(AudioModule.requestRecordingPermissionsAsync(), 15000, "Xin quyền micro");
      if (!perm.granted) {
        console.warn("[VOICE] Không được cấp quyền micro");
        setPipelineStep("");
        Alert.alert("Thiếu Quyền Micro", "Hãy cấp quyền truy cập Micro cho Expo Go trong Cài đặt.");
        return;
      }

      setPipelineStep("Đang bật chế độ ghi âm...");
      console.log("[VOICE] Chuyển audio mode sang ghi âm");
      await withTimeout(setAudioModeAsync({
        allowsRecording: true,
        playsInSilentMode: true,
      }), 3000, "Bật chế độ ghi âm");

      dbSamplesRef.current = [];
      setPipelineStep("Đang chuẩn bị recorder...");
      console.log("[VOICE] Chuẩn bị recorder", RECORD_OPTIONS);
      await withTimeout(audioRecorder.prepareToRecordAsync(RECORD_OPTIONS), 12000, "Chuẩn bị recorder");
      setPipelineStep("Đang bắt đầu ghi âm...");
      console.log("[VOICE] Gọi audioRecorder.record()");
      audioRecorder.record();
      recordStartedAtRef.current = Date.now();
      let statusAfterStart = null;
      for (let waitedMs = 0; waitedMs <= 500; waitedMs += 100) {
        try {
          statusAfterStart = audioRecorder.getStatus?.() || null;
        } catch (statusError) {
          console.warn("[VOICE] Không đọc được status sau record()", { waitedMs, statusError });
        }
        if (statusAfterStart?.isRecording === true || waitedMs === 500) break;
        await new Promise((resolve) => setTimeout(resolve, 100));
      }
      console.log("[VOICE] Recorder sau record()", statusAfterStart);
      if (!isRecorderStarted(statusAfterStart)) {
        const startError = new Error(
          `Recorder không xác nhận trạng thái đang ghi sau 500 ms (isRecording=${String(statusAfterStart?.isRecording)}).`
        );
        console.error("[VOICE] audioRecorder.record() không vào trạng thái ghi", {
          statusAfterStart,
          recorderUri: audioRecorder.uri,
        });
        recordStartedAtRef.current = 0;
        isRecordingRef.current = false;
        try {
          await withTimeout(audioRecorder.stop(), 3000, "Dọn recorder khởi động thất bại");
        } catch (cleanupError) {
          console.warn("[VOICE] Không dọn được recorder sau khi khởi động thất bại", cleanupError);
        }
        try {
          await withTimeout(setAudioModeAsync({ allowsRecording: false }), 3000, "Khôi phục audio mode");
        } catch (modeError) {
          console.warn("[VOICE] Không khôi phục được audio mode sau khi khởi động thất bại", modeError);
        }
        throw startError;
      }
      startMeterPolling();
      isRecordingRef.current = true;
      started = true;
      setPipelineStep("Bước 1/3: Đang thu âm từ micro...");
      setMicNote("Hãy nói tự nhiên rồi bấm Dừng để hệ thống phân tích.");
      console.log("[VOICE] Ghi âm đã bắt đầu");
    } catch (err) {
      stopMeterPolling();
      recordStartedAtRef.current = 0;
      isRecordingRef.current = false;
      const msg = err?.message || String(err);
      console.error("[VOICE] Lỗi khởi tạo/ghi âm", err);
      setPipelineStep("");
      setMicNote(`Lỗi khởi tạo micro: ${msg}`);
      Alert.alert("Lỗi Ghi Âm", msg);
    } finally {
      if (started) {
        unlockTimerRef.current = setTimeout(() => {
          isBusyRef.current = false;
        }, RECORDER_LAG_MS);
      } else {
        isBusyRef.current = false;
      }
    }
  }

  async function stopAndExecuteVoiceControl() {
    clearTimeout(unlockTimerRef.current);
    console.log("[VOICE] stopAndExecuteVoiceControl", {
      isBusy: isBusyRef.current,
      loading,
      isRecordingRef: isRecordingRef.current,
      recorderIsRecording: recorderState.isRecording,
    });
    if (isBusyRef.current && !isRecordingRef.current && !recorderState.isRecording) {
      console.warn("[VOICE] Dừng ghi âm bị chặn: isBusy=true");
      return;
    }
    isBusyRef.current = true;
    isRecordingRef.current = false;
    const requestId = ++requestIdRef.current;
    activeRequestIdRef.current = requestId;
    stopMeterPolling();
    const roomAtStop = location;
    const presenceAtStop = presence;
    try {
      setLoading(true);
      setPipelineStep("Đang dừng ghi âm...");
      console.log("[VOICE] Đang đọc trạng thái trước khi dừng", { requestId });
      let statusBeforeStop = null;
      try {
        statusBeforeStop = audioRecorder.getStatus?.() || null;
      } catch {
        statusBeforeStop = null;
      }
      const wallDurationMs = recordStartedAtRef.current > 0 ? Date.now() - recordStartedAtRef.current : 0;
      const statusDurationMs = typeof statusBeforeStop?.durationMillis === "number" && statusBeforeStop.durationMillis > 0
        ? statusBeforeStop.durationMillis
        : 0;
      const recordedMs = Math.max(wallDurationMs, statusDurationMs);
      recordStartedAtRef.current = 0;

      console.log("[VOICE] Gọi audioRecorder.stop()", { recordedMs, statusBeforeStop });
      let stopError = null;
      try {
        await withTimeout(audioRecorder.stop(), 8000, "Dừng ghi âm");
      } catch (error) {
        stopError = error;
        console.error("[VOICE] Lỗi dừng ghi âm", stopError);
      }
      try {
        await withTimeout(setAudioModeAsync({ allowsRecording: false }), 3000, "Đổi chế độ audio sau ghi âm");
        console.log("[VOICE] Đã chuyển audio mode về phát lại");
      } catch (modeError) {
        console.warn("[VOICE] Không đổi được audio mode sau ghi âm; tiếp tục xử lý nếu có file", modeError);
      }
      if (stopError) {
        const message = stopError?.message || String(stopError);
        setPipelineStep("");
        setMicNote(`Không dừng được ghi âm: ${message}`);
        Alert.alert("Lỗi Dừng Ghi Âm", message);
        return;
      }
      const audioUri = audioRecorder.uri || recorderState.url || statusBeforeStop?.url;
      console.log("[VOICE] Đã dừng ghi âm", { recordedMs, statusBeforeStop, audioUri });
      const samples =
        dbSamplesRef.current.length > 0
          ? [...dbSamplesRef.current]
          : typeof recorderState.metering === "number" && Number.isFinite(recorderState.metering)
            ? [recorderState.metering]
            : [];

      if (recordedMs < 350) {
        setPipelineStep("");
        setMicNote(`Bản ghi quá ngắn (${Math.round(recordedMs)} ms). Hãy bấm ghi âm, nói hết câu rồi bấm Dừng.`);
        console.warn("[VOICE] Bản ghi ngắn hơn ngưỡng", { recordedMs });
        return;
      }

      if (!audioUri) {
        throw new Error("Không lấy được tệp âm thanh sau khi dừng ghi âm (audioUri rỗng).");
      }

      const localVoice = measureVoice(samples);

      setPipelineStep("Bước 2/3: Đang giải mã lời nói tiếng Việt & đo âm học...");
      const recorderUri = audioRecorder.uri;
      const stateUrl = recorderState.url;
      const statusBeforeStopUrl = statusBeforeStop?.url;
      console.log("[VOICE] Bắt đầu kiểm tra/đọc file ghi âm", {
        audioUri,
        recorderUri,
        stateUrl,
        statusBeforeStopUrl,
      });
      const normalizedUri = /^(file|content|blob|https?):\/\//i.test(audioUri) ? audioUri : `file://${audioUri}`;
      let audioBlob = null;
      let exists = false;
      let size = 0;
      let audioBase64 = "";
      try {
        audioBlob = await withTimeout(new Promise((resolve, reject) => {
          const xhr = new XMLHttpRequest();
          xhr.timeout = 10000;
          xhr.onload = () => {
            if (!(xhr.status === 0 || (xhr.status >= 200 && xhr.status < 300))) {
              reject(new Error(`Không đọc được tệp ghi âm (HTTP ${xhr.status}, URI ${audioUri}).`));
              return;
            }
            exists = true;
            resolve(xhr.response);
          };
          xhr.ontimeout = () => reject(new Error(`Hết thời gian đọc tệp ghi âm (10000 ms): ${audioUri}`));
          xhr.onabort = () => reject(new Error(`Đã hủy đọc tệp ghi âm: ${audioUri}`));
          xhr.onerror = () => reject(new Error(`Không đọc được tệp ghi âm cục bộ: ${audioUri}`));
          xhr.responseType = "blob";
          xhr.open("GET", normalizedUri, true);
          xhr.send(null);
        }), 11000, "Đọc tệp ghi âm");
        size = Number(audioBlob?.size) || 0;
        if (!audioBlob || size <= 0) {
          throw new Error(`Tệp ghi âm rỗng hoặc không đọc được (${size} byte): ${audioUri}`);
        }
        setPipelineStep("Đang chuyển file ghi âm sang Base64...");
        audioBase64 = await withTimeout(new Promise((resolve, reject) => {
          const reader = new FileReader();
          reader.onload = () => {
            const dataUrl = typeof reader.result === "string" ? reader.result : "";
            const idx = dataUrl.indexOf(",");
            if (idx === -1) {
              reject(new Error("Không chuyển được tệp ghi âm sang Base64."));
              return;
            }
            resolve(dataUrl.slice(idx + 1));
          };
          reader.onerror = () => reject(new Error(`Lỗi FileReader khi đọc tệp ghi âm: ${audioUri}`));
          reader.onabort = () => reject(new Error(`Đã hủy FileReader khi đọc tệp ghi âm: ${audioUri}`));
          reader.readAsDataURL(audioBlob);
        }), 10000, "Đọc Base64");
      } catch (fileError) {
        console.error("[VOICE] Lỗi kiểm tra/đọc/Base64 tệp ghi âm", {
          audioUri,
          recorderUri,
          stateUrl,
          statusBeforeStopUrl,
          exists,
          size,
          base64Length: audioBase64.length,
          error: fileError,
        });
        throw fileError;
      } finally {
        try {
          audioBlob?.close?.();
        } catch (closeError) {
          console.warn("[VOICE] Không đóng được Blob sau khi đọc", closeError);
        }
      }
      const base64Length = audioBase64.length;
      console.log("[VOICE] Tệp ghi âm sẵn sàng gửi", {
        audioUri,
        recorderUri,
        stateUrl,
        statusBeforeStopUrl,
        exists,
        size,
        base64Length,
      });
      if (base64Length <= 0) {
        throw new Error(`Base64 rỗng (${base64Length} ký tự) cho tệp ghi âm: ${audioUri}`);
      }
      setPipelineStep("Đang gửi âm thanh tới /api/transcribe-base64...");
      console.log("[VOICE] POST /api/transcribe-base64", { requestId });

      const sttData = await postJson("/api/transcribe-base64", { audio_base64: audioBase64 }, "Transcribe");
      console.log("[VOICE] Transcribe response", {
        textLength: typeof sttData?.text === "string" ? sttData.text.length : 0,
        f0_hz: sttData?.f0_hz ?? null,
        latency_ms: sttData?.latency_ms ?? null,
      });
      if (cancelStaleRequest(requestId, "lượt giọng nói")) return;

      const spokenText = (sttData.text || "").trim().slice(0, MAX_UTTERANCE_LENGTH);
      if (!spokenText) {
        setPipelineStep("");
        setMicNote("Không nghe rõ lời nói. Bạn hãy bấm ghi âm lại và nói rõ hơn.");
        return;
      }

      const acoustics = resolveAcoustics(sttData, localVoice, spokenText);

      setDspSummary({
        f0: typeof sttData.f0_hz === "number" && sttData.f0_hz > 0 ? `${sttData.f0_hz} Hz` : "--",
        energy: ENERGY_DISPLAY[acoustics.energy] || "--",
        rate: RATE_DISPLAY[acoustics.speaking_rate] || "--",
      });

      setPipelineStep("Bước 3/3: SLM đang suy luận ngữ cảnh & điều khiển phòng...");
      await runInferenceRequest(roomAtStop, presenceAtStop, spokenText, acoustics, VOICE_MODE_SOURCE, requestId);
      if (cancelStaleRequest(requestId, "lượt giọng nói")) return;
      setPipelineStep("");
      setMicNote(`Lời nói nhận diện: "${spokenText}"`);
    } catch (err) {
      if (cancelStaleRequest(requestId, "lượt giọng nói")) return;
      const msg = err?.message || String(err);
      console.error("[VOICE] Pipeline xử lý giọng nói thất bại", { requestId, error: err });
      setPipelineStep("");
      setMicNote(`Chi tiết lỗi: ${msg}`);
      Alert.alert("Lỗi Xử Lý Giọng Nói", msg);
    } finally {
      stopMeterPolling();
      if (activeRequestIdRef.current === requestId) {
        activeRequestIdRef.current = null;
        setLoading(false);
        isBusyRef.current = false;
      }
    }
  }

  async function sendTextTest() {
    const cleaned = testText.trim().slice(0, MAX_UTTERANCE_LENGTH);
    if (!cleaned || isBusyRef.current || loading || isRecordingRef.current || recorderState.isRecording) return;
    isBusyRef.current = true;
    const requestId = ++requestIdRef.current;
    activeRequestIdRef.current = requestId;
    const roomNow = location;
    const presenceNow = presence;
    try {
      setLoading(true);
      setDspSummary({
        f0: "--",
        energy: ENERGY_DISPLAY[NEUTRAL_ACOUSTICS.energy],
        rate: RATE_DISPLAY[NEUTRAL_ACOUSTICS.speaking_rate],
      });
      setPipelineStep("Đang chạy kiểm thử văn bản qua SLM...");
      await runInferenceRequest(roomNow, presenceNow, cleaned, NEUTRAL_ACOUSTICS, TEXT_MODE_SOURCE, requestId);
      if (cancelStaleRequest(requestId, "lượt kiểm thử văn bản")) return;
      setPipelineStep("");
      setMicNote(`Câu test: "${cleaned}" (${TEXT_MODE_SOURCE})`);
    } catch (err) {
      if (cancelStaleRequest(requestId, "lượt kiểm thử văn bản")) return;
      const msg = err?.message || String(err);
      setPipelineStep("");
      setMicNote(`Chi tiết lỗi: ${msg}`);
      Alert.alert("Lỗi Kiểm Thử Văn Bản", msg);
    } finally {
      if (activeRequestIdRef.current === requestId) {
        activeRequestIdRef.current = null;
        setLoading(false);
        isBusyRef.current = false;
      }
    }
  }

  function handleMicPress() {
    const state = {
      isBusy: isBusyRef.current,
      loading,
      isRecordingRef: isRecordingRef.current,
      recorderIsRecording: recorderState.isRecording,
    };
    console.log("[VOICE] handleMicPress", state);
    const recording = isRecordingRef.current || recorderState.isRecording;
    if (loading || (isBusyRef.current && !recording)) {
      const reason = loading ? "loading=true" : "isBusy=true (chưa sẵn sàng ghi âm)";
      console.warn(`[VOICE] Bỏ qua bấm micro: ${reason}`, state);
      setPipelineStep(`Micro đang bận (${reason})`);
      return;
    }
    if (recording) {
      console.log("[VOICE] Nhánh: dừng và xử lý bản ghi");
      void stopAndExecuteVoiceControl();
    } else {
      console.log("[VOICE] Nhánh: bắt đầu ghi âm");
      void startRecording();
    }
  }

  function cycleDevice(device) {
    requestIdRef.current += 1;
    const current = smartHomeRef.current;
    const ids = device.options.map((option) => option.id);
    const currentId = current.devices[location][device.key];
    const nextId = ids[(ids.indexOf(currentId) + 1) % ids.length];
    const next = {
      ...current,
      devices: { ...current.devices, [location]: { ...current.devices[location], [device.key]: nextId } },
      logs: [`[${getLogTimestamp()}] [Lệnh trực tiếp] [${ROOM_LABELS[location]}] ${device.name} → ${getOption(device, nextId).label}`, ...current.logs].slice(0, MAX_LOGS),
    };
    smartHomeRef.current = next;
    setSmartHome(next);
    void publishMqttCommand({ room: location, device: device.key, state: nextId }, "manual");
  }

  function renderChips(options, selected, onSelect) {
    return (
      <View style={styles.chipRow}>
        {options.map((opt) => {
          const active = selected === opt.value;
          return (
            <TouchableOpacity
              key={opt.value}
              onPress={() => onSelect(opt.value)}
              style={[styles.chip, active && styles.chipActive]}
            >
              <Text style={[styles.chipText, active && styles.chipTextActive]}>{opt.label}</Text>
            </TouchableOpacity>
          );
        })}
      </View>
    );
  }

  function renderResult() {
    const r = resultData?.result;
    if (!r) return null;
    const stateMeta = USER_STATES[r?.user_state] || {
      label: r?.user_state || "--", icon: "⚠️", badge: "Ngoài Schema v3", bg: "#f1f5f9", border: "#cbd5e1", text: "#475569",
    };
    const ctxMeta = CONTEXTS[r?.context_label] || { label: r?.context_label || "--", icon: "⚠️" };
    const outsideSchema = !USER_STATES[r?.user_state] || !CONTEXTS[r?.context_label];
    const arousal = r?.arousal_valence?.arousal;
    const valence = r?.arousal_valence?.valence;
    const sent = resultData?.input;

    return (
      <View style={[styles.card, { borderColor: stateMeta.border, borderWidth: 1.5 }]}>
        <Text style={styles.secTitle}>Kết Quả Suy Luận Ngữ Cảnh (SLM)</Text>

        <View style={styles.stateRow}>
          <View style={[styles.statePill, { backgroundColor: stateMeta.bg, borderColor: stateMeta.border }]}>
            <Text style={[styles.stateText, { color: stateMeta.text }]}>
              {stateMeta.icon} {stateMeta.label}
            </Text>
          </View>
          <View style={[styles.badge, { borderColor: stateMeta.border }]}>
            <Text style={[styles.badgeText, { color: stateMeta.text }]}>{stateMeta.badge}</Text>
          </View>
        </View>

        {outsideSchema && (
          <View style={styles.mismatchBox}>
            <Text style={styles.mismatchText}>
              Backend trả nhãn ngoài schema v3 (user_state: {r?.user_state || "--"}, context_label:{" "}
              {r?.context_label || "--"}). Hãy kiểm tra danh sách nhãn trong SlmInferenceService.java.
            </Text>
          </View>
        )}

        <Text style={styles.metaText}>
          Ngữ Cảnh: <Text style={styles.metaBold}>{ctxMeta.icon} {ctxMeta.label}</Text> • Arousal:{" "}
          <Text style={styles.metaBold}>{AV_LABELS[arousal] || arousal || "--"}</Text> • Valence:{" "}
          <Text style={styles.metaBold}>{AV_LABELS[valence] || valence || "--"}</Text>
        </Text>

        {sent?.utterance ? (
          <Text style={styles.reasonText}>
            <Text style={styles.reasonLabel}>Câu Đầu Vào: </Text>
            &ldquo;{sent.utterance}&rdquo;
          </Text>
        ) : null}

        <Text style={styles.reasonText}>
          <Text style={styles.reasonLabel}>Lý Do: </Text>
          {r?.reason || "--"}
        </Text>
        <View style={styles.suggestBox}>
          <Text style={styles.suggestText}>Đề Xuất SmartHome: {r?.smarthome_suggestion || "--"}</Text>
        </View>
        {Array.isArray(r?.actions) && r.actions.length > 0 ? (
          <Text style={styles.note}>
            Actions: {r.actions.map((action) => `${ROOM_LABELS[action.room] || action.room}/${action.device}:${action.state}`).join(" · ")}
          </Text>
        ) : null}
        {Array.isArray(r?.guardrail_notes) && r.guardrail_notes.length > 0 ? (
          <Text style={styles.note}>Guardrail: {r.guardrail_notes.join(" · ")}</Text>
        ) : null}

        {sent?.vocal_acoustics && (
          <Text style={styles.note}>
            Âm học ({resultData?._source || VOICE_MODE_SOURCE}):{" "}
            {ACOUSTIC_LABELS.map(([key, label]) => `${label}: ${sent.vocal_acoustics[key] ?? "--"}`).join(" · ")}
          </Text>
        )}
        <View style={styles.rowBetween}>
          <Text style={styles.note}>Model: {resultData?.model || "--"}</Text>
          <Text style={styles.note}>
            {resultData?.latency_ms ?? "--"} ms • {resultData?.tokens_per_sec ?? "--"} tok/s
          </Text>
        </View>
      </View>
    );
  }

  return (
    <SafeAreaView style={styles.safe}>
      <StatusBar barStyle="dark-content" backgroundColor="#f3f7f4" />
      <ScrollView contentContainerStyle={styles.container} keyboardShouldPersistTaps="handled">
        <View style={styles.card}>
          <View style={styles.rowBetween}>
            <View style={{ flexShrink: 1 }}>
              <Text style={styles.title}>SmartHome Edge SLM</Text>
              <Text style={styles.subtitle}>Trợ Lý Ngữ Cảnh Đa Phương Thức</Text>
            </View>
            <View style={{ flexDirection: "row", alignItems: "center", gap: 6 }}>
              <View style={[styles.badge, serverOk ? styles.badgeOk : styles.badgeWarn]}>
                <Text style={[styles.badgeText, { color: serverOk ? "#15803d" : "#b45309" }]}>
                  {statusText}
                </Text>
              </View>
              <View style={[styles.badge, mqttConnected ? styles.badgeOk : styles.badgeWarn]}>
                <Text style={[styles.badgeText, { color: mqttConnected ? "#15803d" : "#b45309" }]}>
                  {mqttEnabled === false ? "MQTT Tắt" : mqttConnected ? "MQTT OK" : "MQTT Off"}
                </Text>
              </View>
              <TouchableOpacity style={styles.iconBtn} onPress={() => setShowSettings(!showSettings)}>
                <Text style={styles.iconBtnText}>{showSettings ? "Ẩn" : "IP"}</Text>
              </TouchableOpacity>
            </View>
          </View>

          {showSettings && (
            <View style={styles.settingsBox}>
              <Text style={styles.label}>Địa Chỉ IP Server (Spring Boot)</Text>
              <View style={styles.ipRow}>
                <TextInput
                  style={styles.ipInput}
                  value={serverIp}
                  onChangeText={setServerIp}
                  placeholder="IPv4 Máy Tính"
                  placeholderTextColor="#94a3b8"
                  keyboardType="numbers-and-punctuation"
                />
                <TouchableOpacity style={styles.pingBtn} onPress={checkServer}>
                  <Text style={styles.pingBtnText}>Kết Nối</Text>
                </TouchableOpacity>
              </View>
              {connDetail ? <Text style={styles.note}>{connDetail}</Text> : null}
            </View>
          )}
        </View>

        <View style={styles.card}>
          <View style={styles.rowBetween}>
            <Text style={styles.secTitle}>Thiết Bị Trong {location.toUpperCase()}</Text>
            <View style={styles.headerActions}>
              <Text style={styles.note}>Chạm Để Đổi Tay</Text>
              <TouchableOpacity style={styles.resetBtn} onPress={resetDevices}>
                <Text style={styles.resetBtnText}>Đặt Lại</Text>
              </TouchableOpacity>
            </View>
          </View>

          <View style={styles.deviceGrid}>
            {ROOM_DEVICES[location].map((device, index) => {
              const option = getOption(device, smartHome.devices[location][device.key]);
              const warn = option.id === "unlocked" || option.id === "open";
              const on = option.id !== "off";
              return (
                <TouchableOpacity
                  key={device.key}
                  style={[styles.devCard, ROOM_DEVICES[location].length % 2 === 1 && index === ROOM_DEVICES[location].length - 1 && styles.devCardWide, warn ? styles.devWarn : on ? styles.devOn : styles.devOff]}
                  onPress={() => cycleDevice(device)}
                >
                  <Text style={styles.devName}>{device.name}</Text>
                  <Text style={[styles.devState, { color: warn ? "#b45309" : on ? "#15803d" : "#64748b" }]}>
                    {option.label}
                  </Text>
                </TouchableOpacity>
              );
            })}
          </View>
          <Text style={styles.note}>
            Context ({ROOM_DEVICES[location].length} thiết bị): {getDeviceStateSummary(smartHome.devices, location)} • Âm thanh: {getEnvironmentSound(smartHome.devices, location)}
          </Text>

          {affectedRooms.length > 0 && (
            <View style={styles.affectedBar}>
              <Text style={styles.affectedBarText}>Đã điều chỉnh tại (chạm phòng để xem):</Text>
              <View style={styles.chipRow}>
                {affectedRooms.map((affectedRoom) => (
                  <TouchableOpacity key={affectedRoom} onPress={() => selectRoom(affectedRoom)} style={styles.affectedRoomChip}>
                    <Text style={styles.affectedRoomChipText}>{ROOM_LABELS[affectedRoom] || affectedRoom}</Text>
                  </TouchableOpacity>
                ))}
              </View>
            </View>
          )}

          {smartHome.alert && (
            <TouchableOpacity
              style={styles.alertBanner}
              onPress={dismissAlert}
            >
              <Text style={styles.alertBannerText}>{smartHome.alert} (Chạm để đóng)</Text>
            </TouchableOpacity>
          )}

          <View style={styles.logBox}>
            <Text style={styles.logTitle}>Nhật Ký Tự Động Hóa:</Text>
            {smartHome.logs.map((log, index) => (
              <Text key={index} style={styles.logItem}>
                - {log}
              </Text>
            ))}
          </View>
        </View>

        <View style={styles.card}>
          <Text style={styles.secTitle}>Điều Khiển Phòng Bằng Giọng Nói</Text>

          <Text style={styles.label}>Vị Trí Phòng</Text>
          {renderChips(LOCATIONS, location, selectRoom)}

          <Text style={styles.label}>Hiện Diện Trong Phòng</Text>
          {renderChips(PRESENCES, presence, selectPresence)}

          <TouchableOpacity
            style={[
              styles.micBtn,
              recorderState.isRecording && styles.micBtnRecording,
              loading && { opacity: 0.65 },
            ]}
            disabled={loading}
            onPress={handleMicPress}
          >
            {loading ? (
              <ActivityIndicator color="#ffffff" />
            ) : (
              <Text style={styles.micBtnText}>
                {recorderState.isRecording ? "Dừng & Điều Khiển Phòng Ngay" : "Bấm Để Nói Với Nhà Thông Minh"}
              </Text>
            )}
          </TouchableOpacity>

          {pipelineStep ? (
            <View style={styles.stepPill}>
              <Text style={styles.stepText}>{pipelineStep}</Text>
            </View>
          ) : null}

          <Text style={styles.note}>{micNote}</Text>

          <View style={styles.dspRow}>
            <View style={styles.dspBox}>
              <Text style={styles.dspLabel}>Cao Độ F0</Text>
              <Text style={styles.dspVal}>{dspSummary.f0}</Text>
            </View>
            <View style={styles.dspBox}>
              <Text style={styles.dspLabel}>Năng Lượng</Text>
              <Text style={styles.dspVal}>{dspSummary.energy}</Text>
            </View>
            <View style={styles.dspBox}>
              <Text style={styles.dspLabel}>Tốc Độ Nói</Text>
              <Text style={styles.dspVal}>{dspSummary.rate}</Text>
            </View>
          </View>

          <View style={styles.textTestBox}>
            <Text style={styles.label}>Test nhanh bằng chữ</Text>
            <View style={styles.ipRow}>
              <TextInput
                style={styles.ipInput}
                value={testText}
                onChangeText={setTestText}
                placeholder="Ví dụ: Tắt hết / Bật quạt…"
                placeholderTextColor="#94a3b8"
                maxLength={MAX_UTTERANCE_LENGTH}
                editable={!loading && !recorderState.isRecording}
              />
              <TouchableOpacity
                style={[
                  styles.pingBtn,
                  (loading || recorderState.isRecording || !testText.trim()) && { opacity: 0.5 },
                ]}
                disabled={loading || recorderState.isRecording || !testText.trim()}
                onPress={sendTextTest}
              >
                <Text style={styles.pingBtnText}>Gửi Test</Text>
              </TouchableOpacity>
            </View>
            <Text style={styles.note}>{TEXT_MODE_SOURCE}</Text>
          </View>
        </View>

        {renderResult()}
      </ScrollView>
    </SafeAreaView>
  );
}

const styles = StyleSheet.create({
  safe: { flex: 1, backgroundColor: "#f3f7f4" },
  container: { padding: 14, gap: 12, paddingBottom: 52 },
  card: {
    backgroundColor: "#ffffff",
    borderRadius: 16,
    padding: 15,
    borderWidth: 1,
    borderColor: "#dbe7df",
    gap: 10,
    shadowColor: "#15803d",
    shadowOpacity: 0.05,
    shadowRadius: 8,
    shadowOffset: { width: 0, height: 2 },
    elevation: 2,
  },
  rowBetween: { flexDirection: "row", justifyContent: "space-between", alignItems: "center" },
  headerActions: { flexDirection: "row", alignItems: "center", gap: 8 },
  title: { color: "#14532d", fontSize: 18, fontWeight: "800" },
  subtitle: { color: "#64748b", fontSize: 12, marginTop: 1 },
  badge: { paddingHorizontal: 10, paddingVertical: 5, borderRadius: 999, borderWidth: 1 },
  badgeOk: { backgroundColor: "#dcfce7", borderColor: "#86efac" },
  badgeWarn: { backgroundColor: "#fef3c7", borderColor: "#fcd34d" },
  badgeText: { fontSize: 11, fontWeight: "700" },
  iconBtn: {
    backgroundColor: "#f0fdf4",
    borderColor: "#bbf7d0",
    borderWidth: 1,
    borderRadius: 8,
    paddingHorizontal: 9,
    paddingVertical: 5,
  },
  iconBtnText: { color: "#15803d", fontSize: 11, fontWeight: "700" },
  resetBtn: {
    backgroundColor: "#f0fdf4",
    borderColor: "#bbf7d0",
    borderWidth: 1,
    borderRadius: 8,
    paddingHorizontal: 9,
    paddingVertical: 4,
  },
  resetBtnText: { color: "#15803d", fontSize: 11, fontWeight: "700" },
  settingsBox: { borderTopWidth: 1, borderTopColor: "#e2e8f0", paddingTop: 10, gap: 8 },
  ipRow: { flexDirection: "row", gap: 8 },
  ipInput: {
    flex: 1,
    backgroundColor: "#f8fafc",
    color: "#0f172a",
    borderRadius: 10,
    paddingHorizontal: 12,
    paddingVertical: 9,
    borderWidth: 1,
    borderColor: "#cbd5e1",
    fontSize: 13,
    fontWeight: "600",
  },
  pingBtn: { backgroundColor: "#16a34a", borderRadius: 10, paddingHorizontal: 16, justifyContent: "center" },
  pingBtnText: { color: "#ffffff", fontWeight: "700", fontSize: 13 },
  deviceGrid: { flexDirection: "row", flexWrap: "wrap", gap: 8 },
  devCard: { width: "48.5%", padding: 11, borderRadius: 12, borderWidth: 1 },
  devCardWide: { width: "100%" },
  devOn: { backgroundColor: "#f0fdf4", borderColor: "#86efac" },
  devOff: { backgroundColor: "#f8fafc", borderColor: "#cbd5e1" },
  devWarn: { backgroundColor: "#fef3c7", borderColor: "#fcd34d" },
  devName: { color: "#0f172a", fontSize: 12, fontWeight: "700", marginBottom: 3 },
  devState: { fontSize: 12, fontWeight: "800" },
  affectedBar: {
    backgroundColor: "#e0f2fe",
    borderColor: "#7dd3fc",
    borderWidth: 1,
    borderRadius: 10,
    padding: 9,
    gap: 6,
  },
  affectedBarText: { color: "#0369a1", fontSize: 12, fontWeight: "700", textAlign: "center" },
  affectedRoomChip: { backgroundColor: "#ffffff", borderColor: "#7dd3fc", borderWidth: 1, borderRadius: 8, paddingHorizontal: 9, paddingVertical: 5 },
  affectedRoomChipText: { color: "#075985", fontSize: 11, fontWeight: "700" },
  alertBanner: { backgroundColor: "#fee2e2", borderColor: "#fca5a5", borderWidth: 1, borderRadius: 10, padding: 10 },
  alertBannerText: { color: "#b91c1c", fontSize: 12, fontWeight: "800", textAlign: "center" },
  logBox: {
    backgroundColor: "#f8fafc",
    borderRadius: 10,
    padding: 10,
    borderWidth: 1,
    borderColor: "#e2e8f0",
    gap: 4,
  },
  logTitle: { color: "#334155", fontSize: 11, fontWeight: "800" },
  logItem: { color: "#15803d", fontSize: 11, lineHeight: 16, fontWeight: "600" },
  secTitle: { color: "#15803d", fontSize: 12, fontWeight: "800", letterSpacing: 0.3, flexShrink: 1 },
  micBtn: { backgroundColor: "#16a34a", paddingVertical: 15, borderRadius: 999, alignItems: "center" },
  micBtnRecording: { backgroundColor: "#dc2626" },
  micBtnText: { color: "#ffffff", fontWeight: "800", fontSize: 14 },
  stepPill: {
    backgroundColor: "#dcfce7",
    borderColor: "#86efac",
    borderWidth: 1,
    borderRadius: 10,
    paddingHorizontal: 12,
    paddingVertical: 8,
  },
  stepText: { color: "#14532d", fontSize: 12, fontWeight: "700", textAlign: "center" },
  dspRow: { flexDirection: "row", gap: 8 },
  dspBox: {
    flex: 1,
    backgroundColor: "#f0fdf4",
    borderRadius: 10,
    padding: 9,
    alignItems: "center",
    borderWidth: 1,
    borderColor: "#bbf7d0",
  },
  dspLabel: { color: "#475569", fontSize: 11, fontWeight: "600" },
  dspVal: { color: "#15803d", fontWeight: "800", fontSize: 13, marginTop: 2 },
  textTestBox: { borderTopWidth: 1, borderTopColor: "#e2e8f0", paddingTop: 10, gap: 6 },
  label: { color: "#334155", fontSize: 12, fontWeight: "700" },
  chipRow: { flexDirection: "row", flexWrap: "wrap", gap: 7 },
  chip: {
    backgroundColor: "#f8fafc",
    paddingHorizontal: 11,
    paddingVertical: 7,
    borderRadius: 9,
    borderWidth: 1,
    borderColor: "#cbd5e1",
  },
  chipActive: { backgroundColor: "#16a34a", borderColor: "#15803d" },
  chipText: { color: "#334155", fontSize: 12, fontWeight: "600" },
  chipTextActive: { color: "#ffffff", fontWeight: "700" },
  stateRow: { flexDirection: "row", flexWrap: "wrap", alignItems: "center", gap: 8 },
  statePill: { paddingHorizontal: 12, paddingVertical: 6, borderRadius: 9, borderWidth: 1 },
  stateText: { fontSize: 15, fontWeight: "800" },
  mismatchBox: { backgroundColor: "#fef3c7", borderColor: "#fcd34d", borderWidth: 1, borderRadius: 10, padding: 10 },
  mismatchText: { color: "#92400e", fontSize: 12, fontWeight: "700", lineHeight: 17 },
  metaText: { color: "#475569", fontSize: 12, lineHeight: 18 },
  metaBold: { color: "#0f172a", fontWeight: "700" },
  reasonText: { color: "#334155", fontSize: 13, lineHeight: 19 },
  reasonLabel: { fontWeight: "700", color: "#0f172a" },
  suggestBox: {
    backgroundColor: "#f0fdf4",
    borderLeftWidth: 4,
    borderLeftColor: "#16a34a",
    padding: 11,
    borderRadius: 10,
  },
  suggestText: { color: "#14532d", fontSize: 13, lineHeight: 19, fontWeight: "700" },
  note: { color: "#64748b", fontSize: 11, fontWeight: "500" },
});
