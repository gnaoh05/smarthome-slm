from pathlib import Path
import shutil

ROOT = Path(__file__).resolve().parent

# Dọn thư mục web tĩnh cũ nếu còn
old_web = ROOT / "mobile_app"
if old_web.exists():
    shutil.rmtree(old_web, ignore_errors=True)

FILES = {
    "backend-springboot/pom.xml": """<?xml version="1.0" encoding="UTF-8"?>
<project xmlns="http://maven.apache.org/POM/4.0.0"
         xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
         xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 https://maven.apache.org/xsd/maven-4.0.0.xsd">
    <modelVersion>4.0.0</modelVersion>
    <parent>
        <groupId>org.springframework.boot</groupId>
        <artifactId>spring-boot-starter-parent</artifactId>
        <version>3.4.13</version>
        <relativePath/>
    </parent>

    <groupId>com.smarthome</groupId>
    <artifactId>smarthome-slm-backend</artifactId>
    <version>1.0.0</version>
    <name>SmartHome SLM Backend</name>

    <properties>
        <java.version>17</java.version>
    </properties>

    <dependencies>
        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-web</artifactId>
        </dependency>
        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-validation</artifactId>
        </dependency>
    </dependencies>

    <build>
        <plugins>
            <plugin>
                <groupId>org.springframework.boot</groupId>
                <artifactId>spring-boot-maven-plugin</artifactId>
            </plugin>
        </plugins>
    </build>
</project>
""",
    "backend-springboot/src/main/resources/application.yml": """server:
  address: 0.0.0.0
  port: 8000

ollama:
  base-url: http://localhost:11434
  model: qwen3-smarthome
  timeout-seconds: 60
""",
    "backend-springboot/src/main/java/com/smarthome/slm/SlmApplication.java": """package com.smarthome.slm;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class SlmApplication {
    public static void main(String[] args) {
        SpringApplication.run(SlmApplication.class, args);
    }
}
""",
    "backend-springboot/src/main/java/com/smarthome/slm/dto/SmartHomeDtos.java": """package com.smarthome.slm.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.util.List;

public class SmartHomeDtos {

    public record VocalAcoustics(
            @NotBlank String pitch,
            @JsonProperty("pitch_variation") @NotBlank String pitchVariation,
            @NotBlank String energy,
            @JsonProperty("speaking_rate") @NotBlank String speakingRate,
            @NotBlank String timbre,
            @NotBlank String hesitation,
            @JsonProperty("non_verbal") @NotBlank String nonVerbal
    ) {}

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record SmartHomeInput(
            @NotBlank String time,
            @NotBlank String location,
            @NotBlank String presence,
            @JsonProperty("active_devices") @NotNull List<String> activeDevices,
            @JsonProperty("environment_sound") @NotBlank String environmentSound,
            @NotBlank String utterance,
            @JsonProperty("vocal_acoustics") @Valid VocalAcoustics vocalAcoustics
    ) {}

    public record ArousalValence(
            @NotBlank String arousal,
            @NotBlank String valence
    ) {}

    public record SmartHomeOutput(
            @JsonProperty("user_state") @NotBlank String userState,
            @JsonProperty("context_label") @NotBlank String contextLabel,
            @JsonProperty("arousal_valence") @NotNull ArousalValence arousalValence,
            @NotBlank String reason,
            @JsonProperty("smarthome_suggestion") @NotBlank String smarthomeSuggestion
    ) {}

    public record InferRequest(
            @NotNull @Valid SmartHomeInput input,
            String model
    ) {}

    public record InferResponse(
            boolean ok,
            String model,
            SmartHomeInput input,
            SmartHomeOutput result,
            @JsonProperty("latency_ms") double latencyMs,
            @JsonProperty("tokens_per_sec") double tokensPerSec,
            int attempts
    ) {}

    public record PresetScenario(
            String title,
            String badge,
            SmartHomeInput input
    ) {}
}
""",
    "backend-springboot/src/main/java/com/smarthome/slm/service/SlmInferenceService.java": """package com.smarthome.slm.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smarthome.slm.dto.SmartHomeDtos.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.*;

@Service
public class SlmInferenceService {

    private static final String SYSTEM_PROMPT =
            "Bạn là bộ suy luận ngữ cảnh SmartHome. Phân tích bối cảnh, lời nói và vocal_acoustics " +
            "để suy luận trạng thái người dùng và xuất JSON đúng schema. /no_think";

    private static final Set<String> ALLOWED_USER_STATES = Set.of(
            "vui_ve_tich_cuc", "binh_thuong_thu_gian", "met_moi_cang_thang",
            "lo_au_bat_an", "buc_boi_tuc_gian", "khan_cap_nguy_hiem", "chua_ro_can_hoi_them"
    );

    private static final Set<String> ALLOWED_CONTEXT_LABELS = Set.of(
            "giai_tri_ket_noi", "nghi_ngoi_phuc_hoi", "tap_trung_lam_viec",
            "an_uong_sinh_hoat", "ho_tro_tran_an", "canh_bao_an_toan", "xac_minh_nhu_cau"
    );

    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;
    private final Map<String, Object> outputSchema;

    @Value("${ollama.base-url}")
    private String ollamaBaseUrl;

    @Value("${ollama.model}")
    private String defaultModel;

    @Value("${ollama.timeout-seconds}")
    private int timeoutSeconds;

    public SlmInferenceService(ObjectMapper objectMapper) throws Exception {
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build();

        String schemaJson = \"\"\"
            {
              "type": "object",
              "required": ["user_state", "context_label", "arousal_valence", "reason", "smarthome_suggestion"],
              "properties": {
                "user_state": {
                  "type": "string",
                  "enum": ["vui_ve_tich_cuc", "binh_thuong_thu_gian", "met_moi_cang_thang", "lo_au_bat_an", "buc_boi_tuc_gian", "khan_cap_nguy_hiem", "chua_ro_can_hoi_them"]
                },
                "context_label": {
                  "type": "string",
                  "enum": ["giai_tri_ket_noi", "nghi_ngoi_phuc_hoi", "tap_trung_lam_viec", "an_uong_sinh_hoat", "ho_tro_tran_an", "canh_bao_an_toan", "xac_minh_nhu_cau"]
                },
                "arousal_valence": {
                  "type": "object",
                  "required": ["arousal", "valence"],
                  "properties": {
                    "arousal": {"type": "string", "enum": ["thap", "trung_binh", "cao"]},
                    "valence": {"type": "string", "enum": ["tich_cuc", "trung_tinh", "tieu_cuc"]}
                  }
                },
                "reason": {"type": "string"},
                "smarthome_suggestion": {"type": "string"}
              }
            }
            \"\"\";
        this.outputSchema = objectMapper.readValue(schemaJson, new TypeReference<>() {});
    }

    public Map<String, Object> checkHealth() {
        try {
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(ollamaBaseUrl + "/api/tags"))
                    .timeout(Duration.ofSeconds(5))
                    .GET()
                    .build();
            HttpResponse<String> res = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            JsonNode root = objectMapper.readTree(res.body());
            List<String> models = new ArrayList<>();
            if (root.has("models")) {
                for (JsonNode m : root.get("models")) {
                    models.add(m.get("name").asText());
                }
            }
            boolean ready = models.stream().anyMatch(m -> m.contains(defaultModel));
            return Map.of(
                    "status", "ok",
                    "ollama_url", ollamaBaseUrl,
                    "default_model", defaultModel,
                    "model_ready", ready,
                    "installed_models", models
            );
        } catch (Exception e) {
            return Map.of("status", "degraded", "error", e.getMessage());
        }
    }

    public InferResponse infer(SmartHomeInput input, String requestedModel) {
        String modelName = (requestedModel != null && !requestedModel.isBlank())
                ? requestedModel.trim()
                : defaultModel;

        Exception lastError = null;
        double temperature = 0.1;

        for (int attempt = 1; attempt <= 2; attempt++) {
            try {
                String compactUserJson = objectMapper.writeValueAsString(input);
                Map<String, Object> payload = Map.of(
                        "model", modelName,
                        "stream", false,
                        "think", false,
                        "format", outputSchema,
                        "messages", List.of(
                                Map.of("role", "system", "content", SYSTEM_PROMPT),
                                Map.of("role", "user", "content", compactUserJson)
                        ),
                        "options", Map.of("temperature", temperature, "num_predict", 320)
                );

                String bodyStr = objectMapper.writeValueAsString(payload);
                HttpRequest request = HttpRequest.newBuilder()
                        .uri(URI.create(ollamaBaseUrl + "/api/chat"))
                        .timeout(Duration.ofSeconds(timeoutSeconds))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(bodyStr))
                        .build();

                long t0 = System.nanoTime();
                HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
                double latencyMs = Math.round(((System.nanoTime() - t0) / 1_000_000.0) * 100.0) / 100.0;

                if (response.statusCode() >= 400) {
                    throw new RuntimeException("Ollama HTTP " + response.statusCode() + ": " + response.body());
                }

                JsonNode root = objectMapper.readTree(response.body());
                String rawContent = root.path("message").path("content").asText("");
                SmartHomeOutput parsed = parseAndValidate(rawContent);

                double evalSec = root.path("eval_duration").asDouble(0) / 1_000_000_000.0;
                int evalCount = root.path("eval_count").asInt(0);
                double tps = evalSec > 0 ? Math.round((evalCount / evalSec) * 100.0) / 100.0 : 0.0;

                return new InferResponse(true, modelName, input, parsed, latencyMs, tps, attempt);
            } catch (Exception e) {
                lastError = e;
                temperature = 0.0;
            }
        }

        throw new ResponseStatusException(
                HttpStatus.BAD_GATEWAY,
                "SLM inference thất bại sau 2 lần thử: " + (lastError != null ? lastError.getMessage() : "unknown")
        );
    }

    private SmartHomeOutput parseAndValidate(String rawText) throws Exception {
        String cleaned = rawText.replaceAll("(?s)<think>.*?</think>", "").trim();
        if (cleaned.startsWith("```")) {
            cleaned = cleaned.replaceAll("^```(?:json)?\\\\s*", "").replaceAll("\\\\s*```$", "").trim();
        }
        SmartHomeOutput out = objectMapper.readValue(cleaned, SmartHomeOutput.class);
        if (!ALLOWED_USER_STATES.contains(out.userState())) {
            throw new IllegalArgumentException("Nhãn user_state không hợp lệ: " + out.userState());
        }
        if (!ALLOWED_CONTEXT_LABELS.contains(out.contextLabel())) {
            throw new IllegalArgumentException("Nhãn context_label không hợp lệ: " + out.contextLabel());
        }
        return out;
    }
}
""",
    "backend-springboot/src/main/java/com/smarthome/slm/controller/SmartHomeController.java": """package com.smarthome.slm.controller;

import com.smarthome.slm.dto.SmartHomeDtos.*;
import com.smarthome.slm.service.SlmInferenceService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api")
@CrossOrigin(origins = "*")
public class SmartHomeController {

    private final SlmInferenceService slmService;

    public SmartHomeController(SlmInferenceService slmService) {
        this.slmService = slmService;
    }

    @GetMapping("/health")
    public Map<String, Object> health() {
        return slmService.checkHealth();
    }

    @GetMapping("/presets")
    public List<PresetScenario> presets() {
        return List.of(
                new PresetScenario(
                        "1. Vui vẻ đồng nhất",
                        "Lời khớp giọng",
                        new SmartHomeInput(
                                "19:30", "phòng khách", "có người thân ở cạnh",
                                List.of("đèn sáng", "tivi/loa đang bật"), "tiếng tivi/nhạc nền",
                                "Cuối cùng cũng xong hết việc rồi, tối nay cả nhà mở phim xem nhé!",
                                new VocalAcoustics("cao", "bình thường", "to/mạnh", "nhanh/dồn dập", "trong rõ", "không", "không")
                        )
                ),
                new PresetScenario(
                        "2. Giấu mệt mỏi (Mâu thuẫn)",
                        "Lời nói != Ngữ điệu",
                        new SmartHomeInput(
                                "23:20", "phòng làm việc", "có người thân ở cạnh",
                                List.of("đèn sáng", "điều hòa bật"), "tiếng quạt/máy móc",
                                "Ừ anh ổn mà, em cứ đi ngủ trước đi đừng đợi.",
                                new VocalAcoustics("thấp", "đều đều", "nhỏ/yếu", "chậm", "khàn/hụt hơi", "vừa", "thở dài")
                        )
                ),
                new PresetScenario(
                        "3. Khẩn cấp an toàn",
                        "Cảnh báo cao",
                        new SmartHomeInput(
                                "21:10", "bếp", "ở một mình",
                                List.of("đèn sáng", "bếp/thiết bị điện đang chạy"), "tiếng báo động/va đập",
                                "Ối chết rồi khói bốc lên ở ổ cắm bếp, ngắt điện mau!",
                                new VocalAcoustics("cao", "dao động mạnh", "to/mạnh", "nhanh/dồn dập", "run rẩy", "không", "hét/gắt")
                        )
                ),
                new PresetScenario(
                        "4. Thiếu dữ kiện mơ hồ",
                        "Chống suy diễn sai",
                        new SmartHomeInput(
                                "14:15", "phòng khách", "ở một mình",
                                List.of("quạt bật"), "yên tĩnh",
                                "Ừ, để xem đã.",
                                null
                        )
                )
        );
    }

    @PostMapping("/infer")
    public InferResponse infer(@Valid @RequestBody InferRequest request) {
        return slmService.infer(request.input(), request.model());
    }
}
""",
    "mobile-expo/App.js": """import React, { useEffect, useState } from "react";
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
import { Audio } from "expo-av";

const FALLBACK_PRESETS = [
  {
    title: "1. Vui vẻ đồng nhất",
    badge: "Lời khớp giọng",
    input: {
      time: "19:30",
      location: "phòng khách",
      presence: "có người thân ở cạnh",
      active_devices: ["đèn sáng", "tivi/loa đang bật"],
      environment_sound: "tiếng tivi/nhạc nền",
      utterance: "Cuối cùng cũng xong hết việc rồi, tối nay cả nhà mở phim xem nhé!",
      vocal_acoustics: {
        pitch: "cao",
        pitch_variation: "bình thường",
        energy: "to/mạnh",
        speaking_rate: "nhanh/dồn dập",
        timbre: "trong rõ",
        hesitation: "không",
        non_verbal: "không",
      },
    },
  },
  {
    title: "2. Giấu mệt mỏi",
    badge: "Mâu thuẫn lời - giọng",
    input: {
      time: "23:20",
      location: "phòng làm việc",
      presence: "có người thân ở cạnh",
      active_devices: ["đèn sáng", "điều hòa bật"],
      environment_sound: "tiếng quạt/máy móc",
      utterance: "Ừ anh ổn mà, em cứ đi ngủ trước đi đừng đợi.",
      vocal_acoustics: {
        pitch: "thấp",
        pitch_variation: "đều đều",
        energy: "nhỏ/yếu",
        speaking_rate: "chậm",
        timbre: "khàn/hụt hơi",
        hesitation: "vừa",
        non_verbal: "thở dài",
      },
    },
  },
  {
    title: "3. Khẩn cấp an toàn",
    badge: "Cảnh báo cao",
    input: {
      time: "21:10",
      location: "bếp",
      presence: "ở một mình",
      active_devices: ["đèn sáng", "bếp/thiết bị điện đang chạy"],
      environment_sound: "tiếng báo động/va đập",
      utterance: "Ối chết rồi khói bốc lên ở ổ cắm bếp, ngắt điện mau!",
      vocal_acoustics: {
        pitch: "cao",
        pitch_variation: "dao động mạnh",
        energy: "to/mạnh",
        speaking_rate: "nhanh/dồn dập",
        timbre: "run rẩy",
        hesitation: "không",
        non_verbal: "hét/gắt",
      },
    },
  },
  {
    title: "4. Thiếu dữ kiện",
    badge: "Chống suy diễn sai",
    input: {
      time: "14:15",
      location: "phòng khách",
      presence: "ở một mình",
      active_devices: ["quạt bật"],
      environment_sound: "yên tĩnh",
      utterance: "Ừ, để xem đã.",
      vocal_acoustics: null,
    },
  },
];

const LOCATIONS = ["phòng khách", "phòng ngủ", "phòng làm việc", "bếp"];
const PRESENCES = ["ở một mình", "có người thân ở cạnh", "có khách"];
const PITCHES = ["thấp", "trung bình", "cao"];
const ENERGIES = ["nhỏ/yếu", "vừa phải", "to/mạnh"];
const TIMBRES = ["trong rõ", "khàn/hụt hơi", "run rẩy", "căng/gắt"];
const NON_VERBALS = ["không", "thở dài", "cười nhẹ", "hét/gắt"];

export default function App() {
  const [serverIp, setServerIp] = useState("192.168.1.10");
  const [serverOk, setServerOk] = useState(false);
  const [statusText, setStatusText] = useState("Chưa kết nối PC");

  const [tab, setTab] = useState("preset");
  const [presets, setPresets] = useState(FALLBACK_PRESETS);

  const [time, setTime] = useState("23:20");
  const [location, setLocation] = useState("phòng làm việc");
  const [presence, setPresence] = useState("có người thân ở cạnh");
  const [envSound, setEnvSound] = useState("tiếng quạt/máy móc");
  const [utterance, setUtterance] = useState("Ừ anh ổn mà, em cứ đi ngủ trước đi đừng đợi.");

  const [hasAudio, setHasAudio] = useState(true);
  const [acoustics, setAcoustics] = useState({
    pitch: "thấp",
    pitch_variation: "đều đều",
    energy: "nhỏ/yếu",
    speaking_rate: "chậm",
    timbre: "khàn/hụt hơi",
    hesitation: "vừa",
    non_verbal: "thở dài",
  });

  const [recordingObj, setRecordingObj] = useState(null);
  const [dbSamples, setDbSamples] = useState([]);
  const [micNote, setMicNote] = useState("Nhấn Bắt đầu ghi âm, nói câu lệnh rồi nhấn Dừng để đo cường độ giọng.");
  const [dspSummary, setDspSummary] = useState({ avgDb: "--", energy: "--", rate: "--" });

  const [loading, setLoading] = useState(false);
  const [resultData, setResultData] = useState(null);

  const baseUrl = `http://${serverIp.trim()}:8000`;

  async function checkServer() {
    try {
      setStatusText("Đang kiểm tra...");
      const res = await fetch(`${baseUrl}/api/health`);
      const data = await res.json();
      if (data.status === "ok" && data.model_ready) {
        setServerOk(true);
        setStatusText("SLM Sẵn sàng");
        const pRes = await fetch(`${baseUrl}/api/presets`);
        if (pRes.ok) {
          const pList = await pRes.json();
          if (Array.isArray(pList) && pList.length > 0) setPresets(pList);
        }
      } else {
        setServerOk(false);
        setStatusText("Chưa nạp model");
      }
    } catch {
      setServerOk(false);
      setStatusText("Lỗi kết nối IP");
    }
  }

  useEffect(() => {
    checkServer();
  }, []);

  async function startRecording() {
    try {
      const perm = await Audio.requestPermissionsAsync();
      if (!perm.granted) {
        Alert.alert("Thiếu quyền Micro", "Hãy cấp quyền truy cập Micro cho Expo Go trong Cài đặt.");
        return;
      }

      await Audio.setAudioModeAsync({
        allowsRecordingIOS: true,
        playsInSilentModeIOS: true,
      });

      const samples = [];
      setDbSamples(samples);

      const { recording } = await Audio.Recording.createAsync(
        {
          ...Audio.RecordingOptionsPresets.HIGH_QUALITY,
          isMeteringEnabled: true,
        },
        (status) => {
          if (status.isRecording && typeof status.metering === "number") {
            samples.push(status.metering);
          }
        },
        100
      );

      setRecordingObj(recording);
      setMicNote("Đang thu âm từ micro điện thoại... Hãy nói tự nhiên rồi bấm Dừng.");
    } catch (err) {
      Alert.alert("Lỗi ghi âm", err.message);
    }
  }

  async function stopRecording() {
    if (!recordingObj) return;
    try {
      await recordingObj.stopAndUnloadAsync();
      const samples = [...dbSamples];
      setRecordingObj(null);

      const voiced = samples.filter((db) => db > -42);
      const activeRatio = samples.length > 0 ? voiced.length / samples.length : 0.5;
      const avgDb = voiced.length > 0
        ? voiced.reduce((a, b) => a + b, 0) / voiced.length
        : -45;

      const energyLbl = avgDb < -30 ? "nhỏ/yếu" : avgDb > -16 ? "to/mạnh" : "vừa phải";
      const rateLbl = activeRatio < 0.35 ? "chậm" : activeRatio > 0.68 ? "nhanh/dồn dập" : "bình thường";

      setDspSummary({
        avgDb: `${avgDb.toFixed(1)} dB`,
        energy: energyLbl,
        rate: rateLbl,
      });

      setHasAudio(true);
      setAcoustics((prev) => ({
        ...prev,
        energy: energyLbl,
        speaking_rate: rateLbl,
        hesitation: activeRatio < 0.3 ? "nhiều" : "không",
      }));
      setMicNote("Đã cập nhật năng lượng & tốc độ nói. Nhập lời nói bên dưới và bấm Suy luận.");
    } catch (err) {
      Alert.alert("Lỗi dừng ghi âm", err.message);
    }
  }

  async function runInference(overrideInput = null) {
    setLoading(true);
    const payload = {
      input: overrideInput || {
        time: time.trim() || "20:00",
        location,
        presence,
        active_devices: ["đèn sáng"],
        environment_sound: envSound,
        utterance: utterance.trim(),
        vocal_acoustics: hasAudio ? acoustics : null,
      },
    };

    try {
      const res = await fetch(`${baseUrl}/api/infer`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(payload),
      });
      const data = await res.json();
      if (!res.ok) throw new Error(data.message || "Spring Boot trả về lỗi");
      setResultData(data);
    } catch (err) {
      Alert.alert("Không gọi được Server", `Kiểm tra lại IP (${baseUrl}) và Spring Boot:\\n${err.message}`);
    } finally {
      setLoading(false);
    }
  }

  function selectPreset(item) {
    const inp = item.input;
    setTime(inp.time);
    setLocation(inp.location);
    setPresence(inp.presence);
    setEnvSound(inp.environment_sound);
    setUtterance(inp.utterance);
    if (!inp.vocal_acoustics) {
      setHasAudio(false);
    } else {
      setHasAudio(true);
      setAcoustics({ ...inp.vocal_acoustics });
    }
    runInference(inp);
  }

  function renderChips(options, selected, onSelect, disabled = false) {
    return (
      <View style={styles.chipRow}>
        {options.map((opt) => {
          const active = selected === opt && !disabled;
          return (
            <TouchableOpacity
              key={opt}
              disabled={disabled}
              onPress={() => onSelect(opt)}
              style={[styles.chip, active && styles.chipActive, disabled && { opacity: 0.4 }]}
            >
              <Text style={[styles.chipText, active && styles.chipTextActive]}>{opt}</Text>
            </TouchableOpacity>
          );
        })}
      </View>
    );
  }

  return (
    <SafeAreaView style={styles.safe}>
      <StatusBar barStyle="light-content" backgroundColor="#0f172a" />
      <ScrollView contentContainerStyle={styles.container}>
        <View style={styles.card}>
          <View style={styles.rowBetween}>
            <View>
              <Text style={styles.title}>SmartHome Edge SLM</Text>
              <Text style={styles.subtitle}>Mobile App • Spring Boot + QLoRA</Text>
            </View>
            <View style={[styles.badge, serverOk ? styles.badgeOk : styles.badgeWarn]}>
              <Text style={[styles.badgeText, { color: serverOk ? "#4ade80" : "#fbbf24" }]}>
                {statusText}
              </Text>
            </View>
          </View>

          <View style={styles.ipRow}>
            <TextInput
              style={styles.ipInput}
              value={serverIp}
              onChangeText={setServerIp}
              placeholder="IPv4 máy tính (VD: 192.168.1.10)"
              placeholderTextColor="#64748b"
              keyboardType="numeric"
            />
            <TouchableOpacity style={styles.pingBtn} onPress={checkServer}>
              <Text style={styles.pingBtnText}>Kết nối</Text>
            </TouchableOpacity>
          </View>
        </View>

        <View style={styles.tabBar}>
          <TouchableOpacity
            style={[styles.tabBtn, tab === "preset" && styles.tabBtnActive]}
            onPress={() => setTab("preset")}
          >
            <Text style={[styles.tabText, tab === "preset" && styles.tabTextActive]}>
              1. Kịch bản mẫu
            </Text>
          </TouchableOpacity>
          <TouchableOpacity
            style={[styles.tabBtn, tab === "mic" && styles.tabBtnActive]}
            onPress={() => setTab("mic")}
          >
            <Text style={[styles.tabText, tab === "mic" && styles.tabTextActive]}>
              2. Thu âm Mic thật
            </Text>
          </TouchableOpacity>
        </View>

        {tab === "preset" ? (
          <View style={styles.card}>
            <Text style={styles.secTitle}>Chạm để chạy kịch bản kiểm thử</Text>
            <View style={styles.presetGrid}>
              {presets.map((p, i) => (
                <TouchableOpacity key={i} style={styles.presetCard} onPress={() => selectPreset(p)}>
                  <Text style={styles.presetTitle}>{p.title}</Text>
                  <Text style={styles.presetSub}>{p.badge}</Text>
                </TouchableOpacity>
              ))}
            </View>
          </View>
        ) : (
          <View style={styles.card}>
            <Text style={styles.secTitle}>Micro Điện thoại & Đo cường độ dB</Text>
            <TouchableOpacity
              style={[styles.micBtn, recordingObj && styles.micBtnRecording]}
              onPress={recordingObj ? stopRecording : startRecording}
            >
              <Text style={styles.micBtnText}>
                {recordingObj ? "Dừng & Phân tích giọng nói" : "Bắt đầu ghi âm"}
              </Text>
            </TouchableOpacity>
            <Text style={styles.note}>{micNote}</Text>
            <View style={styles.dspRow}>
              <View style={styles.dspBox}>
                <Text style={styles.dspLabel}>Cường độ TB</Text>
                <Text style={styles.dspVal}>{dspSummary.avgDb}</Text>
              </View>
              <View style={styles.dspBox}>
                <Text style={styles.dspLabel}>Năng lượng</Text>
                <Text style={styles.dspVal}>{dspSummary.energy}</Text>
              </View>
              <View style={styles.dspBox}>
                <Text style={styles.dspLabel}>Tốc độ nói</Text>
                <Text style={styles.dspVal}>{dspSummary.rate}</Text>
              </View>
            </View>
          </View>
        )}

        <View style={styles.card}>
          <Text style={styles.secTitle}>Ngữ cảnh cảm biến & Lời nói</Text>

          <Text style={styles.label}>Vị trí phòng</Text>
          {renderChips(LOCATIONS, location, setLocation)}

          <Text style={styles.label}>Hiện diện</Text>
          {renderChips(PRESENCES, presence, setPresence)}

          <Text style={styles.label}>Lời nói người dùng (Utterance)</Text>
          <TextInput
            style={styles.textArea}
            multiline
            value={utterance}
            onChangeText={setUtterance}
            placeholder="Nhập hoặc dùng bàn phím giọng nói tiếng Việt..."
            placeholderTextColor="#64748b"
          />

          <View style={styles.rowBetween}>
            <Text style={styles.label}>Đặc trưng âm học (vocal_acoustics)</Text>
            <TouchableOpacity onPress={() => setHasAudio(!hasAudio)}>
              <Text style={{ color: "#38bdf8", fontSize: 12, fontWeight: "700" }}>
                {hasAudio ? "Đang bật (Chạm để tắt)" : "Đang tắt (Chạm để bật)"}
              </Text>
            </TouchableOpacity>
          </View>

          <Text style={styles.label}>Cao độ (Pitch)</Text>
          {renderChips(PITCHES, acoustics.pitch, (v) => setAcoustics({ ...acoustics, pitch: v }), !hasAudio)}

          <Text style={styles.label}>Năng lượng (Energy)</Text>
          {renderChips(ENERGIES, acoustics.energy, (v) => setAcoustics({ ...acoustics, energy: v }), !hasAudio)}

          <Text style={styles.label}>Âm sắc (Timbre)</Text>
          {renderChips(TIMBRES, acoustics.timbre, (v) => setAcoustics({ ...acoustics, timbre: v }), !hasAudio)}

          <Text style={styles.label}>Phi ngôn ngữ (Non-verbal)</Text>
          {renderChips(NON_VERBALS, acoustics.non_verbal, (v) => setAcoustics({ ...acoustics, non_verbal: v }), !hasAudio)}

          <TouchableOpacity
            style={[styles.submitBtn, loading && { opacity: 0.6 }]}
            disabled={loading}
            onPress={() => runInference()}
          >
            {loading ? (
              <ActivityIndicator color="#fff" />
            ) : (
              <Text style={styles.submitText}>Suy luận trạng thái SmartHome</Text>
            )}
          </TouchableOpacity>
        </View>

        {resultData && (
          <View style={[styles.card, { borderColor: "#38bdf8" }]}>
            <Text style={styles.secTitle}>Kết quả suy luận từ SLM</Text>
            <View style={styles.statePill}>
              <Text style={styles.stateText}>{resultData.result.user_state}</Text>
            </View>
            <Text style={styles.metaText}>
              Ngữ cảnh: {resultData.result.context_label} • Arousal: {resultData.result.arousal_valence.arousal} • Valence:{" "}
              {resultData.result.arousal_valence.valence}
            </Text>
            <Text style={styles.reasonText}>Lý do: {resultData.result.reason}</Text>
            <View style={styles.suggestBox}>
              <Text style={styles.suggestText}>
                Gợi ý SmartHome: {resultData.result.smarthome_suggestion}
              </Text>
            </View>
            <View style={styles.rowBetween}>
              <Text style={styles.note}>Latency: {resultData.latency_ms} ms</Text>
              <Text style={styles.note}>Speed: {resultData.tokens_per_sec} tok/s</Text>
            </View>
          </View>
        )}
      </ScrollView>
    </SafeAreaView>
  );
}

const styles = StyleSheet.create({
  safe: { flex: 1, backgroundColor: "#0f172a" },
  container: { padding: 14, gap: 12, paddingBottom: 32 },
  card: {
    backgroundColor: "#1e293b",
    borderRadius: 14,
    padding: 14,
    borderWidth: 1,
    borderColor: "#334155",
    gap: 10,
  },
  rowBetween: { flexDirection: "row", justifyContent: "space-between", alignItems: "center" },
  title: { color: "#f8fafc", fontSize: 17, fontWeight: "800" },
  subtitle: { color: "#94a3b8", fontSize: 12 },
  badge: { paddingHorizontal: 10, paddingVertical: 4, borderRadius: 999, borderWidth: 1 },
  badgeOk: { backgroundColor: "rgba(34,197,94,0.15)", borderColor: "rgba(34,197,94,0.4)" },
  badgeWarn: { backgroundColor: "rgba(245,158,11,0.15)", borderColor: "rgba(245,158,11,0.4)" },
  badgeText: { fontSize: 11, fontWeight: "700" },
  ipRow: { flexDirection: "row", gap: 8 },
  ipInput: {
    flex: 1,
    backgroundColor: "#0b1220",
    color: "#f1f5f9",
    borderRadius: 8,
    paddingHorizontal: 10,
    paddingVertical: 8,
    borderWidth: 1,
    borderColor: "#334155",
    fontSize: 13,
  },
  pingBtn: { backgroundColor: "#0284c7", borderRadius: 8, paddingHorizontal: 14, justifyContent: "center" },
  pingBtnText: { color: "#fff", fontWeight: "700", fontSize: 13 },
  tabBar: {
    flexDirection: "row",
    backgroundColor: "#1e293b",
    padding: 5,
    borderRadius: 12,
    borderWidth: 1,
    borderColor: "#334155",
    gap: 6,
  },
  tabBtn: { flex: 1, paddingVertical: 10, borderRadius: 8, alignItems: "center" },
  tabBtnActive: { backgroundColor: "#0284c7" },
  tabText: { color: "#94a3b8", fontWeight: "700", fontSize: 13 },
  tabTextActive: { color: "#fff" },
  secTitle: { color: "#38bdf8", fontSize: 12, fontWeight: "800", textTransform: "uppercase" },
  presetGrid: { flexDirection: "row", flexWrap: "wrap", gap: 8 },
  presetCard: {
    width: "48.5%",
    backgroundColor: "#0b1220",
    padding: 10,
    borderRadius: 10,
    borderWidth: 1,
    borderColor: "#334155",
  },
  presetTitle: { color: "#f1f5f9", fontWeight: "700", fontSize: 13, marginBottom: 3 },
  presetSub: { color: "#38bdf8", fontSize: 11 },
  micBtn: {
    backgroundColor: "#dc2626",
    paddingVertical: 13,
    borderRadius: 999,
    alignItems: "center",
  },
  micBtnRecording: { backgroundColor: "#d97706" },
  micBtnText: { color: "#fff", fontWeight: "800", fontSize: 14 },
  dspRow: { flexDirection: "row", gap: 8 },
  dspBox: {
    flex: 1,
    backgroundColor: "#0b1220",
    borderRadius: 8,
    padding: 8,
    alignItems: "center",
    borderWidth: 1,
    borderColor: "#334155",
  },
  dspLabel: { color: "#94a3b8", fontSize: 11 },
  dspVal: { color: "#38bdf8", fontWeight: "800", fontSize: 13, marginTop: 2 },
  label: { color: "#94a3b8", fontSize: 12, marginTop: 2 },
  chipRow: { flexDirection: "row", flexWrap: "wrap", gap: 6 },
  chip: {
    backgroundColor: "#0b1220",
    paddingHorizontal: 10,
    paddingVertical: 6,
    borderRadius: 8,
    borderWidth: 1,
    borderColor: "#334155",
  },
  chipActive: { backgroundColor: "#0284c7", borderColor: "#38bdf8" },
  chipText: { color: "#cbd5e1", fontSize: 12 },
  chipTextActive: { color: "#fff", fontWeight: "700" },
  textArea: {
    backgroundColor: "#0b1220",
    color: "#f1f5f9",
    borderRadius: 8,
    padding: 10,
    borderWidth: 1,
    borderColor: "#334155",
    minHeight: 60,
    fontSize: 13,
    textAlignVertical: "top",
  },
  submitBtn: {
    backgroundColor: "#0284c7",
    paddingVertical: 13,
    borderRadius: 10,
    alignItems: "center",
    marginTop: 4,
  },
  submitText: { color: "#fff", fontWeight: "800", fontSize: 15 },
  statePill: {
    alignSelf: "flex-start",
    backgroundColor: "rgba(56,189,248,0.18)",
    paddingHorizontal: 12,
    paddingVertical: 6,
    borderRadius: 8,
  },
  stateText: { color: "#38bdf8", fontSize: 16, fontWeight: "800" },
  metaText: { color: "#94a3b8", fontSize: 12 },
  reasonText: { color: "#e2e8f0", fontSize: 13, lineHeight: 19 },
  suggestBox: {
    backgroundColor: "rgba(34,197,94,0.12)",
    borderLeftWidth: 4,
    borderLeftColor: "#22c55e",
    padding: 10,
    borderRadius: 8,
  },
  suggestText: { color: "#bbf7d0", fontSize: 13, lineHeight: 19, fontWeight: "600" },
  note: { color: "#94a3b8", fontSize: 11 },
});
""",
}

for rel_path, content in FILES.items():
    target = ROOT / rel_path
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_text(content, encoding="utf-8")
    print(f"Đã tạo: {rel_path}")

print("\nHoàn tất tạo toàn bộ thư mục và mã nguồn Spring Boot + Mobile App!")