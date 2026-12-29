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

const INITIAL_DEVICES = Object.fromEntries(
  Object.entries(ROOM_DEVICES).map(([room, devices]) => [
    room,
    Object.fromEntries(devices.map((device) => [device.key, device.key === "door" ? "locked" : "off"])),
  ])
);

function createHome() {
  return Object.fromEntries(
    Object.entries(INITIAL_DEVICES).map(([room, devices]) => [room, { ...devices }])
  );
}

function getOption(device, id) {
  return device.options.find((o) => o.id === id);
}

function getActiveDevices(home, room) {
  const entries = ROOM_DEVICES[room]
    .map((device) => {
      const state = home[room][device.key];
      if (state === "off" || state === "locked") return null;
      return getOption(device, state)?.value;
    })
    .filter(Boolean);
  return entries.length > 0 ? entries : ["không có thiết bị bật"];
}

function getDeviceStates(home, room = null) {
  const rooms = room ? [room] : Object.keys(ROOM_DEVICES);
  return rooms.flatMap((targetRoom) => ROOM_DEVICES[targetRoom]
    .map((device) => ({ room: targetRoom, device: device.key, state: home[targetRoom][device.key] })));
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
    const wordCount = (spokenText || "").trim().split(/\s+/).filter(Boolean).length;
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

  function applySlmActions(home, actions, metadata = {}) {
    if (metadata.requestId !== undefined && metadata.requestId !== requestIdRef.current) return null;
    const stamp = getLogTimestamp();
    const nextDevices = Object.fromEntries(Object.entries(home).map(([room, devices]) => [room, { ...devices }]));
    const commands = [];
    const logs = [];
    const affectedRooms = new Set();
    const seen = new Set();
    const actionList = Array.isArray(actions) ? actions : [];
    const guardrailNotes = Array.isArray(metadata.guardrailNotes) ? metadata.guardrailNotes : [];

    for (const action of actionList) {
      const device = ROOM_DEVICES[action?.room]?.find((item) => item.key === action?.device);
      const option = device?.options.find((item) => item.id === action?.state);
      if (!device || !option) {
        logs.push(`[Guardrail] Bỏ action SLM ngoài ma trận: ${String(action?.room)}/${String(action?.device)}/${String(action?.state)}.`);
        continue;
      }
      const key = `${action.room}/${action.device}`;
      if (seen.has(key)) {
        logs.push(`[Guardrail] Bỏ action SLM trùng thiết bị: ${key}.`);
        continue;
      }
      seen.add(key);
      if (nextDevices[action.room]?.[action.device] === action.state) {
        logs.push(`[Guardrail] Bỏ action no-op vì ${key} đã ở trạng thái ${action.state}.`);
        continue;
      }
      nextDevices[action.room] = { ...nextDevices[action.room], [action.device]: action.state };
      commands.push({ room: action.room, device: action.device, state: action.state });
      logs.push(`[SLM] [${ROOM_LABELS[action.room] || action.room}] ${device.name} → ${option.label}`);
      if (action.room !== location) affectedRooms.add(action.room);
    }

    for (const note of guardrailNotes) {
      logs.unshift(`[Guardrail] ${note}`);
    }
    if (actionList.length === 0 && guardrailNotes.length === 0) {
      logs.push("[SLM] Giữ nguyên trạng thái thiết bị.");
    }
    const current = smartHomeRef.current;
    const next = {
      devices: nextDevices,
      alert: current.alert,
      logs: [...logs.map((line) => `[${stamp}] ${line}`), ...current.logs].slice(0, MAX_LOGS),
    };
    smartHomeRef.current = next;
    setSmartHome(next);
    setAffectedRooms([...affectedRooms]);

    if (commands.length > 0) {
      void publishMqttBatch(commands, {
        source: metadata.source === VOICE_MODE_SOURCE ? "voice" : "text",
        utterance: metadata.utterance || "",
        user_state: metadata.userState || "",
        context_label: metadata.contextLabel || "",
      });
    }
    return { home: nextDevices, commands, logs, affectedRooms: [...affectedRooms] };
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
            device_states: getDeviceStates(inferenceHome),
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
      if (inferData.result?.user_state === "khan_cap_nguy_hiem") {
        const current = smartHomeRef.current;
        const next = {
          ...current,
          alert: "[Khẩn cấp] Phát hiện tình huống nguy hiểm. Hãy kiểm tra trực tiếp và gọi trợ giúp nếu cần.",
        };
        smartHomeRef.current = next;
        setSmartHome(next);
      }
      applySlmActions(inferenceHome, inferData.result?.actions, {
        requestId,
        source: sourceLabel,
        utterance: spokenText,
        userState: inferData.result?.user_state,
        contextLabel: inferData.result?.context_label,
        guardrailNotes: inferData.result?.guardrail_notes,
      });
    } catch (error) {
      if (cancelStaleRequest(requestId, requestKind)) return;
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
        <Text style={styles.note}>
          Actions: {Array.isArray(r?.actions) && r.actions.length > 0
            ? r.actions.map((action) => `${ROOM_LABELS[action.room] || action.room}/${action.device}:${action.state}`).join(" · ")
            : "[]"}
        </Text>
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
