package com.smarthome.slm.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.smarthome.slm.dto.SmartHomeDtos.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.TimeUnit;

@Service
public class SlmInferenceService {

    private static final Logger log = LoggerFactory.getLogger(SlmInferenceService.class);

    private static final String SYSTEM_PROMPT =
            "Bạn là hệ thống Edge SLM suy luận trạng thái và ngữ cảnh SmartHome. " +
            "Dựa vào bối cảnh phòng, thiết bị, âm thanh môi trường, lời nói và đặc trưng âm học (nếu có), " +
            "hãy trả về DUY NHẤT một JSON hợp lệ gồm: user_state, arousal_valence (arousal, valence), " +
            "context_label, reason, smarthome_suggestion.\n" +
            "user_state hợp lệ: binh_thuong | thoai_mai_vui_ve | met_moi_kiet_suc | buon_ngu_nham_mat | " +
            "doi_khat_nhu_cau_co_ban | kho_chiu_moi_truong | lo_au_bat_an | buc_boi_cang_thang | " +
            "khan_cap_nguy_hiem | thieu_thong_tin.\n" +
            "context_label hợp lệ: dieu_khien_truc_tiep | nau_an_an_uong | nghi_ngoi_ngu | lam_viec_hoc_tap | " +
            "giai_tri_thu_gian | tiep_khach_sum_hop | dieu_chinh_tien_nghi | roi_phong_di_vang | " +
            "thuc_day_khoi_dau | canh_bao_an_ninh | su_co_an_toan | thieu_thong_tin.";

    private static final Set<String> ALLOWED_USER_STATES = Set.of(
            "binh_thuong", "thoai_mai_vui_ve", "met_moi_kiet_suc", "buon_ngu_nham_mat",
            "doi_khat_nhu_cau_co_ban", "kho_chiu_moi_truong", "lo_au_bat_an", "buc_boi_cang_thang",
            "khan_cap_nguy_hiem", "thieu_thong_tin"
    );

    private static final Set<String> ALLOWED_CONTEXT_LABELS = Set.of(
            "dieu_khien_truc_tiep", "nau_an_an_uong", "nghi_ngoi_ngu_nghi", "lam_viec_hoc_tap",
            "giai_tri_thu_gian", "tiep_khach_sum_hop", "dieu_chinh_tien_nghi", "roi_phong_di_vang",
            "thuc_day_khoi_dau", "canh_bao_an_ninh", "su_co_an_toan", "thieu_thong_tin"
    );

    private static final Set<String> ALLOWED_AROUSAL = Set.of("thấp", "trung bình", "cao");
    private static final Set<String> ALLOWED_VALENCE = Set.of("tích cực", "trung tính", "tiêu cực");
    private static final Set<String> ALLOWED_PRESENCE = Set.of(
            "ở một mình", "có người thân ở cạnh", "có khách/bạn bè", "trẻ nhỏ ở một mình", "người cao tuổi ở một mình"
    );
    private static final Map<String, Set<String>> ACTIVE_DEVICE_ROOMS = Map.ofEntries(
            Map.entry("đèn phòng khách: sáng trắng", Set.of("phòng khách")),
            Map.entry("đèn phòng khách: vàng ấm", Set.of("phòng khách")),
            Map.entry("đèn phòng khách: xem phim", Set.of("phòng khách")),
            Map.entry("đèn phòng khách: tắt", Set.of("phòng khách")),
            Map.entry("đèn phòng ngủ: sáng trắng", Set.of("phòng ngủ")),
            Map.entry("đèn phòng ngủ: thư giãn", Set.of("phòng ngủ")),
            Map.entry("đèn phòng ngủ: đèn ngủ dịu", Set.of("phòng ngủ")),
            Map.entry("đèn phòng ngủ: tắt", Set.of("phòng ngủ")),
            Map.entry("đèn bếp sáng", Set.of("phòng bếp")),
            Map.entry("đèn bàn ăn ấm", Set.of("phòng bếp")),
            Map.entry("đèn phòng làm việc bật", Set.of("phòng làm việc")),
            Map.entry("đèn bàn làm việc bật", Set.of("phòng làm việc")),
            Map.entry("đèn sảnh bật", Set.of("cửa nhà")),
            Map.entry("đèn phòng vệ sinh bật", Set.of("phòng vệ sinh")),
            Map.entry("điều hòa bật", Set.of("phòng khách", "phòng ngủ", "phòng làm việc")),
            Map.entry("quạt bật", Set.of("phòng khách", "phòng bếp", "phòng ngủ", "phòng làm việc")),
            Map.entry("quạt hút mùi bật", Set.of("phòng bếp")),
            Map.entry("quạt thông gió bật", Set.of("phòng vệ sinh")),
            Map.entry("tivi/loa đang bật", Set.of("phòng khách", "phòng ngủ")),
            Map.entry("máy tính/màn hình bật", Set.of("phòng ngủ", "phòng làm việc")),
            Map.entry("bếp/ấm đun đang bật", Set.of("phòng bếp")),
            Map.entry("bình nóng lạnh bật", Set.of("phòng vệ sinh")),
            Map.entry("rèm đang mở", Set.of("phòng khách", "phòng ngủ", "phòng làm việc")),
            Map.entry("cửa chính đang mở", Set.of("cửa nhà")),
            Map.entry("cửa chính chưa khóa", Set.of("cửa nhà")),
            Map.entry("cửa chính đã khóa", Set.of("cửa nhà")),
            Map.entry("không có thiết bị bật", Set.of("phòng khách", "phòng bếp", "phòng ngủ", "phòng làm việc", "cửa nhà", "phòng vệ sinh"))
    );

    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;
    private final Map<String, Object> outputSchema;
    private final MqttService mqttService;
    private final SafetyGate safetyGate;
    private final SuggestionActionPlanner suggestionActionPlanner;
    private final AtomicBoolean jsonFormatFallbackLogged = new AtomicBoolean(false);

    @Value("${ollama.base-url}")
    private String ollamaBaseUrl;

    @Value("${ollama.model}")
    private String defaultModel;

    @Value("${ollama.timeout-seconds}")
    private int timeoutSeconds;

    @Value("${ollama.temperature:0.1}") private double configuredTemperature;
    @Value("${ollama.top-p:0.8}") private double configuredTopP;
    @Value("${ollama.top-k:20}") private int configuredTopK;
    @Value("${ollama.num-predict:320}") private int configuredNumPredict;
    @Value("${ollama.retry-temperature:0.2}") private double retryTemperature;
    @Value("${ollama.retry-num-predict:420}") private int retryNumPredict;

    @Value("${ollama.keep-alive:30m}")
    private String keepAlive;

    @Value("${ollama.warmup-enabled:true}")
    private boolean warmupEnabled;

    @Value("${whisper.python-path:D:\\smarthome-slm\\.venv\\Scripts\\python.exe}")
    private String pythonPath;

    @Value("${whisper.script-path:D:\\smarthome-slm\\server\\transcribe.py}")
    private String transcribeScriptPath;

    @Value("${whisper.timeout-seconds:60}")
    private int whisperTimeoutSeconds;

    @Autowired
    public SlmInferenceService(ObjectMapper objectMapper, MqttService mqttService, SafetyGate safetyGate,
                               SuggestionActionPlanner suggestionActionPlanner) throws Exception {
        this.objectMapper = objectMapper;
        this.mqttService = mqttService;
        this.safetyGate = safetyGate;
        this.suggestionActionPlanner = suggestionActionPlanner;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build();

        String schemaJson = """
            {
              "type": "object",
              "additionalProperties": false,
              "required": ["user_state", "arousal_valence", "context_label", "reason", "smarthome_suggestion"],
              "properties": {
                "reason": {"type": "string"},
                "arousal_valence": {
                  "type": "object",
                  "additionalProperties": false,
                  "required": ["arousal", "valence"],
                  "properties": {
                    "arousal": {"type": "string", "enum": ["thấp", "trung bình", "cao"]},
                    "valence": {"type": "string", "enum": ["tích cực", "trung tính", "tiêu cực"]}
                  }
                },
                "user_state": {
                  "type": "string",
                  "enum": ["binh_thuong", "thoai_mai_vui_ve", "met_moi_kiet_suc", "buon_ngu_nham_mat", "doi_khat_nhu_cau_co_ban", "kho_chiu_moi_truong", "lo_au_bat_an", "buc_boi_cang_thang", "khan_cap_nguy_hiem", "thieu_thong_tin"]
                },
                "context_label": {
                  "type": "string",
                  "enum": ["dieu_khien_truc_tiep", "nau_an_an_uong", "nghi_ngoi_ngu_nghi", "lam_viec_hoc_tap", "giai_tri_thu_gian", "tiep_khach_sum_hop", "dieu_chinh_tien_nghi", "roi_phong_di_vang", "thuc_day_khoi_dau", "canh_bao_an_ninh", "su_co_an_toan", "thieu_thong_tin"]
                },
                "smarthome_suggestion": {"type": "string"}
              }
            }
            """;
        this.outputSchema = objectMapper.readValue(schemaJson, new TypeReference<>() {});
    }

    public SlmInferenceService(ObjectMapper objectMapper, MqttService mqttService, SafetyGate safetyGate) throws Exception {
        this(objectMapper, mqttService, safetyGate, new SuggestionActionPlanner());
    }

    public SlmInferenceService(ObjectMapper objectMapper, MqttService mqttService) throws Exception {
        this(objectMapper, mqttService, new SafetyGate());
    }

    @EventListener(ApplicationReadyEvent.class)
    public void warmupOnStartup() {
        if (!warmupEnabled) {
            return;
        }
        Thread warmupThread = new Thread(() -> {
            try {
                Map<String, Object> payload = Map.of(
                        "model", defaultModel,
                        "stream", false,
                        "think", false,
                        "keep_alive", keepAlive,
                        "messages", List.of(Map.of("role", "user", "content", "ok")),
                        "options", Map.of("num_predict", 1, "temperature", 0.0)
                );
                String body = objectMapper.writeValueAsString(payload);
                HttpRequest req = HttpRequest.newBuilder()
                        .uri(URI.create(ollamaBaseUrl + "/api/chat"))
                        .timeout(Duration.ofSeconds(Math.max(timeoutSeconds, 90)))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                        .build();
                HttpResponse<String> res = httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                log.info("Ollama warmup [{}] HTTP {}", defaultModel, res.statusCode());
            } catch (Exception e) {
                log.warn("Ollama warmup bỏ qua ({}): {}", defaultModel, e.getMessage());
            }
        }, "ollama-warmup");
        warmupThread.setDaemon(true);
        warmupThread.start();
    }

    public Map<String, Object> checkHealth() {
        try {
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(ollamaBaseUrl + "/api/tags"))
                    .timeout(Duration.ofSeconds(5))
                    .GET()
                    .build();
            HttpResponse<String> res = httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (res.statusCode() >= 400) {
                return Map.of("status", "degraded", "model_ready", false, "error", "Ollama HTTP " + res.statusCode());
            }
            JsonNode root = objectMapper.readTree(res.body());
            List<String> models = new ArrayList<>();
            if (root.has("models")) {
                for (JsonNode m : root.get("models")) {
                    String name = m.path("name").asText("");
                    if (!name.isEmpty()) {
                        models.add(name);
                    }
                }
            }
            String expected = normalizeModelName(defaultModel);
            boolean ready = models.stream().anyMatch(m -> normalizeModelName(m).equals(expected));
            return Map.of(
                    "status", "ok",
                    "ollama_url", ollamaBaseUrl,
                    "default_model", defaultModel,
                    "model_ready", ready,
                    "keep_alive", keepAlive,
                    "guardrails_enabled", true,
                    "installed_models", models
            );
        } catch (Exception e) {
            return Map.of("status", "degraded", "model_ready", false, "error", String.valueOf(e.getMessage()));
        }
    }

    public Map<String, Object> transcribeAudio(MultipartFile file) {
        Path tempFile = null;
        Process process = null;
        try {
            Path createdTempFile = Objects.requireNonNull(Files.createTempFile("smarthome_voice_", ".m4a"));
            tempFile = createdTempFile;
            file.transferTo(createdTempFile);

            ProcessBuilder pb = new ProcessBuilder(
                    pythonPath,
                    transcribeScriptPath,
                    tempFile.toAbsolutePath().toString()
            );
            Map<String, String> env = pb.environment();
            env.put("PYTHONIOENCODING", "utf-8");
            env.put("PYTHONUTF8", "1");

            process = pb.start();
            final Process proc = process;

            // Đọc stdout và stderr song song tránh deadlock trên Windows
            CompletableFuture<String> stdoutFuture = CompletableFuture.supplyAsync(() -> readStreamUtf8(proc.getInputStream()));
            CompletableFuture<String> stderrFuture = CompletableFuture.supplyAsync(() -> readStreamUtf8(proc.getErrorStream()));

            boolean finished = process.waitFor(whisperTimeoutSeconds, TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly();
                throw new RuntimeException("Whisper quá thời gian chờ " + whisperTimeoutSeconds + " giây");
            }

            String stdout = stdoutFuture.get(5, TimeUnit.SECONDS).trim();
            String stderr = stderrFuture.get(5, TimeUnit.SECONDS).trim();
            int exitCode = process.exitValue();

            if (exitCode != 0 || stdout.isEmpty()) {
                throw new RuntimeException("Whisper exit=" + exitCode + " | " + stderr);
            }

            String jsonLine = stdout.lines()
                    .map(line -> Objects.requireNonNullElse(line, "").trim())
                    .filter(line -> line.startsWith("{") && line.endsWith("}"))
                    .reduce((first, second) -> second)
                    .orElseThrow(() -> new RuntimeException("Không tìm thấy JSON hợp lệ từ transcribe.py: " + stdout));

            return objectMapper.readValue(jsonLine, new TypeReference<>() {});
        } catch (Exception e) {
            if (process != null && process.isAlive()) {
                process.destroyForcibly();
            }
            throw new ResponseStatusException(
                    HttpStatus.INTERNAL_SERVER_ERROR,
                    "Lỗi nhận diện giọng nói: " + e.getMessage()
            );
        } finally {
            if (tempFile != null) {
                try {
                    Files.deleteIfExists(tempFile);
                } catch (Exception ignored) {}
            }
        }
    }

    public InferResponse infer(SmartHomeInput input, String requestedModel) {
        validateInput(input);
        long requestStartedAt = System.nanoTime();
        String modelName = (requestedModel != null && !requestedModel.isBlank())
                ? requestedModel.trim()
                : defaultModel;
        Exception lastError = null;

        for (int attempt = 1; attempt <= 2; attempt++) {
            double temperature = (attempt == 1) ? configuredTemperature : retryTemperature;
            int numPredict = (attempt == 1) ? configuredNumPredict : retryNumPredict;
            try {
                String compactUserJson = objectMapper.writeValueAsString(modelInput(input));
                Map<String, Object> payload = new LinkedHashMap<>();
                payload.put("model", modelName);
                payload.put("stream", false);
                payload.put("think", false);
                payload.put("keep_alive", keepAlive);
                payload.put("format", outputSchema);
                payload.put("messages", List.of(
                        Map.of("role", "system", "content", SYSTEM_PROMPT),
                        Map.of("role", "user", "content", compactUserJson)
                ));
                payload.put("options", Map.of("temperature", temperature, "top_p", configuredTopP, "top_k", configuredTopK, "num_predict", numPredict));
                long t0 = System.nanoTime();
                HttpResponse<String> response = sendOllama(payload);
                if (response.statusCode() == 400) {
                    if (jsonFormatFallbackLogged.compareAndSet(false, true)) {
                        log.warn("Ollama HTTP 400 với JSON Schema; thử format=json và tiếp tục giữ think=false.");
                    }
                    payload.put("format", "json");
                    response = sendOllama(payload);
                }
                double latencyMs = Math.round(((System.nanoTime() - t0) / 1_000_000.0) * 100.0) / 100.0;

                if (response.statusCode() >= 400) {
                    throw new RuntimeException("Ollama HTTP " + response.statusCode() + ": " + response.body());
                }

                JsonNode root = objectMapper.readTree(response.body());
                String rawContent = root.path("message").path("content").asText("");
                SafetyGate.Result gateResult = parsePlanAndGuard(rawContent, input);
                SmartHomeOutput parsed = gateResult.output();

                double evalSec = root.path("eval_duration").asDouble(0) / 1_000_000_000.0;
                int evalCount = root.path("eval_count").asInt(0);
                double tps = evalSec > 0 ? Math.round((evalCount / evalSec) * 100.0) / 100.0 : 0.0;

                log.info("[INFER] user_state={} context_label={} planner_actions={} final_actions={} guardrail_notes={} latency_ms={}",
                        parsed.userState(),
                        parsed.contextLabel(),
                        objectMapper.writeValueAsString(gateResult.rawActions()),
                        objectMapper.writeValueAsString(parsed.actions()),
                        objectMapper.writeValueAsString(parsed.guardrailNotes()),
                        latencyMs);

                return new InferResponse(true, modelName, input, parsed, latencyMs, tps, attempt, "suggestion_planner");
            } catch (Exception e) {
                lastError = e;
                log.warn("SLM attempt {} thất bại ({}): {}", attempt, modelName, e.getMessage());
            }
        }

        String loggedUtterance = input.utterance().replaceAll("\\s+", " ").trim();
        if (loggedUtterance.length() > 180) loggedUtterance = loggedUtterance.substring(0, 180) + "…";
        double totalLatencyMs = Math.round(((System.nanoTime() - requestStartedAt) / 1_000_000.0) * 100.0) / 100.0;
        String errorSummary = lastError == null ? "unknown" : String.valueOf(lastError.getMessage()).replaceAll("\\s+", " ");
        if (errorSummary.length() > 160) errorSummary = errorSummary.substring(0, 160) + "…";
        log.warn("[INFER] utterance=\"{}\" user_state=unavailable context_label=unavailable raw_actions=[] final_actions=[] guardrail_notes=[] latency_ms={} error={}",
                loggedUtterance, totalLatencyMs, errorSummary);
        throw new ResponseStatusException(
                HttpStatus.BAD_GATEWAY,
                "SLM inference thất bại sau 2 lần thử: " + (lastError != null ? lastError.getMessage() : "unknown")
        );
    }

    private HttpResponse<String> sendOllama(Map<String, Object> payload) throws Exception {
        String body = objectMapper.writeValueAsString(payload);
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(ollamaBaseUrl + "/api/chat"))
                .timeout(Duration.ofSeconds(timeoutSeconds))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();
        return httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private void validateInput(SmartHomeInput input) {
        if (!ALLOWED_PRESENCE.contains(input.presence())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "presence ngoài allowlist");
        }
        if (input.activeDevices() == null || input.activeDevices().isEmpty() || input.activeDevices().size() > 12
                || new HashSet<>(input.activeDevices()).size() != input.activeDevices().size()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "active_devices rỗng, quá dài hoặc trùng lặp");
        }
        if (input.activeDevices().size() > 1 && input.activeDevices().contains("không có thiết bị bật")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "active_devices không thể trộn trạng thái rỗng với thiết bị khác");
        }
        if (input.activeDevices().stream().anyMatch(device ->
                !ACTIVE_DEVICE_ROOMS.getOrDefault(device, Set.of()).contains(input.location()))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "active_devices chỉ được chứa trạng thái thiết bị của location hiện tại");
        }
        if (input.deviceStates() != null) {
            Set<String> seen = new HashSet<>();
            for (DeviceSnapshot snapshot : input.deviceStates()) {
                if (snapshot == null || snapshot.room() == null || snapshot.device() == null || snapshot.state() == null
                        || !MqttService.isAllowedCommand(snapshot.room(), snapshot.device(), snapshot.state())) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "device_states ngoài ROOM_DEVICES");
                }
                if (!seen.add(snapshot.room() + "/" + snapshot.device())) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "device_states bị trùng thiết bị");
                }
            }
        }
    }

    private SafetyGate.Result parsePlanAndGuard(String rawText, SmartHomeInput input) throws Exception {
        String cleaned = rawText.replaceAll("(?s)<think>.*?</think>", "").trim();
        String fence = String.valueOf((char) 96).repeat(3);
        if (cleaned.startsWith(fence)) {
            cleaned = cleaned.substring(fence.length()).replaceFirst("(?i)^json\\s*", "").trim();
            if (cleaned.endsWith(fence)) cleaned = cleaned.substring(0, cleaned.length() - fence.length()).trim();
        }
        JsonNode parsedNode = objectMapper.readTree(cleaned);
        if (!(parsedNode instanceof ObjectNode outNode)) {
            throw new IllegalArgumentException("SLM output is not a JSON object");
        }

        String userState = outNode.path("user_state").asText("");
        String contextLabel = outNode.path("context_label").asText("");
        if (!ALLOWED_USER_STATES.contains(userState)) {
            throw new IllegalArgumentException("Invalid user_state: " + userState);
        }
        if (!ALLOWED_CONTEXT_LABELS.contains(contextLabel)) {
            throw new IllegalArgumentException("Invalid context_label: " + contextLabel);
        }

        JsonNode arousalValence = outNode.path("arousal_valence");
        if (!(arousalValence instanceof ObjectNode arousalNode)) {
            throw new IllegalArgumentException("Missing arousal_valence object");
        }
        String arousal = arousalNode.path("arousal").asText("");
        String valence = arousalNode.path("valence").asText("");
        if (!ALLOWED_AROUSAL.contains(arousal)) {
            throw new IllegalArgumentException("Invalid arousal: " + arousal);
        }
        if (!ALLOWED_VALENCE.contains(valence)) {
            throw new IllegalArgumentException("Invalid valence: " + valence);
        }

        String reason = outNode.path("reason").asText("").trim().replaceAll("\\s+", " ");
        String suggestion = outNode.path("smarthome_suggestion").asText("").trim().replaceAll("\\s+", " ");
        if (reason.length() < 5) throw new IllegalArgumentException("reason is too short or empty");
        if (suggestion.length() < 3) throw new IllegalArgumentException("smarthome_suggestion is too short or empty");
        outNode.put("reason", reason);
        outNode.put("smarthome_suggestion", suggestion);

        SmartHomeOutput modelOutput = new SmartHomeOutput(
                userState,
                contextLabel,
                new ArousalValence(arousal, valence),
                reason,
                suggestion,
                List.of(),
                List.of()
        );
        List<SmartHomeAction> plannerActions = suggestionActionPlanner.plan(input, modelOutput);
        SmartHomeOutput plannedOutput = new SmartHomeOutput(
                userState,
                contextLabel,
                modelOutput.arousalValence(),
                reason,
                suggestion,
                plannerActions,
                List.of()
        );
        return safetyGate.apply(input, plannedOutput);
    }

    private Map<String, Object> modelInput(SmartHomeInput input) {
        Map<String, Object> modelInput = new LinkedHashMap<>();
        modelInput.put("time", input.time());
        modelInput.put("location", input.location());
        modelInput.put("presence", input.presence());
        modelInput.put("active_devices", input.activeDevices());
        modelInput.put("environment_sound", input.environmentSound());
        modelInput.put("utterance", input.utterance());
        modelInput.put("vocal_acoustics", input.vocalAcoustics());
        return modelInput;
    }

    private String normalizeModelName(String name) {
        String trimmed = name == null ? "" : name.trim();
        if (trimmed.isEmpty()) {
            return "";
        }
        return trimmed.contains(":") ? trimmed : trimmed + ":latest";
    }

    private String readStreamUtf8(InputStream is) {
        try {
            return new String(is.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
