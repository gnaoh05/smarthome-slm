package com.smarthome.slm.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.smarthome.slm.dto.SmartHomeDtos.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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
import java.text.Normalizer;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

@Service
public class SlmInferenceService {

    private static final Logger log = LoggerFactory.getLogger(SlmInferenceService.class);

    private static final String SYSTEM_PROMPT =
            "Bạn là hệ thống Edge SLM suy luận trạng thái và ngữ cảnh SmartHome. " +
            "Dựa vào bối cảnh phòng, thiết bị, âm thanh môi trường, lời nói và đặc trưng âm học (nếu có), " +
            "hãy trả về DUY NHẤT một JSON hợp lệ gồm: user_state, arousal_valence (arousal, valence), " +
            "context_label, reason, smarthome_suggestion, actions và guardrail_notes. actions là danh sách action room/device/state có thể thực hiện, hoặc [].\n" +
            "user_state hợp lệ: binh_thuong | thoai_mai_vui_ve | met_moi_kiet_suc | buon_ngu_nham_mat | " +
            "doi_khat_nhu_cau_co_ban | kho_chiu_moi_truong | lo_au_bat_an | buc_boi_cang_thang | " +
            "khan_cap_nguy_hiem | thieu_thong_tin.\n" +
            "context_label hợp lệ: dieu_khien_truc_tiep | nau_an_an_uong | nghi_ngoi_ngu_nghi | " +
            "lam_viec_hoc_tap | giai_tri_thu_gian | tiep_khach_sum_hop | dieu_chinh_tien_nghi | " +
            "roi_phong_di_vang | thuc_day_khoi_dau | canh_bao_an_ninh | su_co_an_toan | thieu_thong_tin.\n" +
            "Quy tắc bắt buộc:\n" +
            "1. Phân biệt từ đa nghĩa: \"buồn đi vệ sinh\", \"buồn tiểu\", \"buồn nôn\" KHÔNG phải buồn ngủ (chọn doi_khat_nhu_cau_co_ban). " +
            "\"Tắm nước nóng\", \"rửa mặt\" KHÔNG phải nau_an_an_uong (chọn doi_khat_nhu_cau_co_ban và dieu_chinh_tien_nghi).\n" +
            "2. Nhất quán cảm xúc: buon_ngu_nham_mat thường có arousal thấp hoặc trung bình, không gán arousal cao trừ khi có sự cố khẩn cấp.\n" +
            "3. Viết smarthome_suggestion bằng câu tiếng Việt tự nhiên, dùng đúng tên \"phòng vệ sinh\" (không dùng \"phòng tắm\"), " +
            "tuyệt đối không viết kiểu lặp nhãn như \"Bật đèn phòng khách: tắt\".\n" +
            "4. An toàn: khi presence là \"trẻ nhỏ ở một mình\", không đề xuất bật bếp/ấm đun hoặc bình nóng lạnh; không mở khóa cửa từ suy luận.\n" +
            "4b. \"Buồn ngủ quá\" ở phòng ngủ -> buon_ngu_nham_mat/nghi_ngoi_ngu_nghi và light=night; với người cao tuổi một mình tuyệt đối giữ night, không trả light=off. " +
            "Ở phòng khách/phòng khác, không trả light/curtain=off chỉ vì buồn ngủ. Chỉ trả light=off khi câu nêu rõ tắt đèn để đi ngủ và presence không phải người cao tuổi một mình.\n" +
            "5. Chỉ dùng đúng device/state trong allowlist được đính kèm; không bịa máy hút ẩm, máy sưởi, cửa sổ tự động... " +
            "Quạt (fan) và Tivi / Loa (media) ở Phòng Khách là thiết bị THẬT. Không tắt đèn chỉ vì media đang bật.\n" +
            "6. Câu hỏi trạng thái, phủ định và ẩn dụ (cháy deadline, nóng tính, lạnh nhạt, tắt tiếng, đóng phim, tắm nắng, ngắt điện) phải có actions=[].\n" +
            "7. Few-shot: \"Phòng vệ sinh hơi bí\" -> vent on; \"Bếp nhiều khói\" -> hood on/stove off; " +
            "\"Ông bà dậy đi vệ sinh ban đêm\" -> bathroom light/vent on và ánh sáng dịu; " +
            "\"Trẻ nhỏ ở một mình muốn tắm nước nóng\" -> không heater on; \"Bật tivi phòng khách\" -> media on, giữ nguyên light; " +
            "\"Buồn ngủ quá\" ở phòng ngủ -> light night; ở phòng khách -> actions=[]; người cao tuổi ở một mình không bị tắt đèn. " +
            "\"Đèn tắt chưa?\" -> actions=[].";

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

    private static final Set<String> NEGATIVE_STATES = Set.of(
            "met_moi_kiet_suc", "lo_au_bat_an", "buc_boi_cang_thang",
            "khan_cap_nguy_hiem", "kho_chiu_moi_truong"
    );

    private static final Set<String> ALLOWED_AROUSAL = Set.of("thấp", "trung bình", "cao");
    private static final Set<String> ALLOWED_VALENCE = Set.of("tích cực", "trung tính", "tiêu cực");
    private static final Set<String> ALLOWED_PRESENCE = Set.of(
            "ở một mình", "có người thân ở cạnh", "có khách/bạn bè", "trẻ nhỏ ở một mình", "người cao tuổi ở một mình"
    );

    private static final Pattern LEAK_OFF_PATTERN =
            Pattern.compile("(?iu)(^|[,.;\\s])(bật|mở)\\s+([^:,.]+?):\\s*tắt(?=[,.;\\s]|$)");
    private static final Pattern LEAK_ON_PATTERN =
            Pattern.compile("(?iu)(^|[,.;\\s])(bật|mở)\\s+([^:,.]+?):\\s*(sáng|bật|mở)(?=[,.;\\s]|$)");
    private static final Pattern BATHROOM_ALIAS_PATTERN =
            Pattern.compile("(?iu)(phòng tắm|nhà tắm)");

    private static final List<String> EMERGENCY_WORDS = List.of(
            "cứu", "ngã", "cháy", "khói", "chập điện", "chảy máu", "ngất", "khó thở", "đột nhập", "trộm", "cướp"
    );
    private static final List<String> TOILET_WORDS = List.of(
            "đi vệ sinh", "buồn đi vệ sinh", "đi tiểu", "đi nặng", "buồn tiểu", "nhà vệ sinh", "toilet", "wc"
    );
    private static final List<String> BATH_WORDS = List.of(
            "tắm", "tắm nước nóng", "tắm gội", "nước tắm", "rửa mặt", "đánh răng"
    );
    private static final List<String> CHILD_HEAT_WORDS = List.of(
            "bật bếp", "mở bếp", "bật ấm", "đun nước", "bật bình nóng lạnh", "bật bình nước nóng"
    );

    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;
    private final Map<String, Object> outputSchema;
    private final MqttService mqttService;
    private final AtomicBoolean thinkFallbackLogged = new AtomicBoolean(false);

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

    @Value("${slm.guardrails.enabled:true}")
    private boolean guardrailsEnabled;

    @Value("${whisper.python-path:D:\\smarthome-slm\\.venv\\Scripts\\python.exe}")
    private String pythonPath;

    @Value("${whisper.script-path:D:\\smarthome-slm\\server\\transcribe.py}")
    private String transcribeScriptPath;

    @Value("${whisper.timeout-seconds:60}")
    private int whisperTimeoutSeconds;

    public SlmInferenceService(ObjectMapper objectMapper, MqttService mqttService) throws Exception {
        this.objectMapper = objectMapper;
        this.mqttService = mqttService;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build();

        String schemaJson = """
            {
              "type": "object",
              "required": ["reason", "arousal_valence", "user_state", "context_label", "smarthome_suggestion", "actions"],
              "properties": {
                "reason": {"type": "string"},
                "arousal_valence": {
                  "type": "object",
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
                "smarthome_suggestion": {"type": "string"},
                "actions": {"type": "array", "maxItems": 16, "items": {
                  "type": "object", "required": ["room", "device", "state"], "additionalProperties": false,
                  "properties": {
                    "room": {"type": "string", "enum": %s},
                    "device": {"type": "string", "enum": %s},
                    "state": {"type": "string", "enum": %s}
                  }
                }},
                "guardrail_notes": {"type": "array", "items": {"type": "string"}, "maxItems": 12}
              }
            }
            """.formatted(
                objectMapper.writeValueAsString(MqttService.ROOM_DEVICE_STATES.keySet()),
                objectMapper.writeValueAsString(MqttService.allDevices()),
                objectMapper.writeValueAsString(MqttService.allStates())
        );
        this.outputSchema = objectMapper.readValue(schemaJson, new TypeReference<>() {});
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
                    "guardrails_enabled", guardrailsEnabled,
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
        String modelName = (requestedModel != null && !requestedModel.isBlank())
                ? requestedModel.trim()
                : defaultModel;
        JsonNode inputNode = objectMapper.valueToTree(input);
        Exception lastError = null;

        for (int attempt = 1; attempt <= 2; attempt++) {
            double temperature = (attempt == 1) ? configuredTemperature : retryTemperature;
            int numPredict = (attempt == 1) ? configuredNumPredict : retryNumPredict;
            try {
                String compactUserJson = objectMapper.writeValueAsString(input);
                String prompt = SYSTEM_PROMPT + "\nALLOWLIST CHÍNH XÁC (room -> device[state]): " + mqttService.describeAllowlist()
                        + "\npresence có đúng 5 nhãn: ở một mình; có người thân ở cạnh; có khách/bạn bè; trẻ nhỏ ở một mình; người cao tuổi ở một mình. "
                        + "Hãy dùng presence làm ràng buộc an toàn, không tự đổi tên nhãn hoặc suy diễn sự hiện diện. "
                        + "\nPhòng khách có cả Quạt (fan) và Tivi / Loa (media); đây là thiết bị thật, không phải thiết bị ảo. "
                        + "Chỉ trả actions cho thiết bị trong allowlist. Câu ẩn ý có thể trả actions; câu hỏi trạng thái, phủ định hoặc ẩn dụ phải trả actions=[]. "
                        + "Không tắt đèn phòng khách chỉ vì Tivi / Loa đang bật; chỉ khi lời nói có ý xem phim, chói mắt hoặc yêu cầu tắt đèn.";
                if (attempt == 2) prompt += "\nLần trước có JSON/action không hợp lệ. Tuân thủ allowlist trên, loại bỏ thiết bị không có, trả actions=[] nếu không chắc.";
                Map<String, Object> payload = new LinkedHashMap<>();
                payload.put("model", modelName);
                payload.put("stream", false);
                payload.put("think", false);
                payload.put("keep_alive", keepAlive);
                payload.put("format", outputSchema);
                payload.put("messages", List.of(
                        Map.of("role", "system", "content", prompt),
                        Map.of("role", "user", "content", compactUserJson)
                ));
                payload.put("options", Map.of("temperature", temperature, "top_p", configuredTopP, "top_k", configuredTopK, "num_predict", numPredict));
                long t0 = System.nanoTime();
                HttpResponse<String> response = sendOllama(payload);
                if (response.statusCode() == 400) {
                    if (thinkFallbackLogged.compareAndSet(false, true)) {
                        log.warn("Ollama HTTP 400 với think/JSON Schema; thử fallback think bị bỏ và format=json.");
                    }
                    payload.remove("think");
                    payload.put("format", "json");
                    response = sendOllama(payload);
                }
                double latencyMs = Math.round(((System.nanoTime() - t0) / 1_000_000.0) * 100.0) / 100.0;

                if (response.statusCode() >= 400) {
                    throw new RuntimeException("Ollama HTTP " + response.statusCode() + ": " + response.body());
                }

                JsonNode root = objectMapper.readTree(response.body());
                String rawContent = root.path("message").path("content").asText("");
                SmartHomeOutput parsed = parseValidateAndGuard(rawContent, inputNode, attempt == 1);

                double evalSec = root.path("eval_duration").asDouble(0) / 1_000_000_000.0;
                int evalCount = root.path("eval_count").asInt(0);
                double tps = evalSec > 0 ? Math.round((evalCount / evalSec) * 100.0) / 100.0 : 0.0;

                return new InferResponse(true, modelName, input, parsed, latencyMs, tps, attempt);
            } catch (Exception e) {
                lastError = e;
                log.warn("SLM attempt {} thất bại ({}): {}", attempt, modelName, e.getMessage());
            }
        }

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
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "presence ngoài allowlist schema v3");
        }
        if (input.activeDevices() == null || input.activeDevices().isEmpty() || input.activeDevices().size() > 12
                || new HashSet<>(input.activeDevices()).size() != input.activeDevices().size()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "active_devices rỗng, quá dài hoặc trùng lặp");
        }
        if (input.deviceStates() != null) {
            Set<String> seen = new HashSet<>();
            for (DeviceSnapshot snapshot : input.deviceStates()) {
                if (!input.location().equals(snapshot.room()) || !MqttService.isAllowedCommand(snapshot.room(), snapshot.device(), snapshot.state())) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "device_states không khớp location/ROOM_DEVICES");
                }
                if (!seen.add(snapshot.room() + "/" + snapshot.device())) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "device_states bị trùng thiết bị");
                }
            }
        }
    }

    private SmartHomeOutput parseValidateAndGuard(String rawText, JsonNode inputNode, boolean retryOnInvalidActions) throws Exception {
        String cleaned = rawText.replaceAll("(?s)<think>.*?</think>", "").trim();
        if (cleaned.startsWith("```")) {
            cleaned = cleaned.replaceAll("^```(?:json)?\\s*", "").replaceAll("\\s*```$", "").trim();
        }
        JsonNode parsedNode = objectMapper.readTree(cleaned);
        if (!(parsedNode instanceof ObjectNode outNode)) {
            throw new IllegalArgumentException("Đầu ra SLM không phải JSON object");
        }

        String userState = outNode.path("user_state").asText("");
        String contextLabel = outNode.path("context_label").asText("");
        if (!ALLOWED_USER_STATES.contains(userState)) {
            throw new IllegalArgumentException("Nhãn user_state không hợp lệ: " + userState);
        }
        if (!ALLOWED_CONTEXT_LABELS.contains(contextLabel)) {
            throw new IllegalArgumentException("Nhãn context_label không hợp lệ: " + contextLabel);
        }

        JsonNode avNode = outNode.path("arousal_valence");
        if (!(avNode instanceof ObjectNode avObj)) {
            throw new IllegalArgumentException("Thiếu object arousal_valence");
        }
        String arousal = avObj.path("arousal").asText("");
        String valence = avObj.path("valence").asText("");
        if (!ALLOWED_AROUSAL.contains(arousal)) {
            throw new IllegalArgumentException("Giá trị arousal không hợp lệ: " + arousal);
        }
        if (!ALLOWED_VALENCE.contains(valence)) {
            throw new IllegalArgumentException("Giá trị valence không hợp lệ: " + valence);
        }

        String reasonText = outNode.path("reason").asText("").trim().replaceAll("\\s+", " ");
        String suggestionText = outNode.path("smarthome_suggestion").asText("").trim().replaceAll("\\s+", " ");
        if (reasonText.length() < 5) {
            throw new IllegalArgumentException("reason quá ngắn hoặc rỗng");
        }
        if (suggestionText.length() < 3) {
            throw new IllegalArgumentException("smarthome_suggestion quá ngắn hoặc rỗng");
        }
        outNode.put("reason", reasonText);
        outNode.put("smarthome_suggestion", suggestionText);

        if (guardrailsEnabled) {
            applySemanticGuardrails(inputNode, outNode, avObj);
        }
        applyActionGuardrails(inputNode, outNode, retryOnInvalidActions);

        return objectMapper.treeToValue(outNode, SmartHomeOutput.class);
    }

    private void applyActionGuardrails(JsonNode inputNode, ObjectNode outNode, boolean retryOnInvalidActions) {
        JsonNode arousalNode = outNode.get("arousal_valence");
        if (!(arousalNode instanceof ObjectNode)) return;
        ObjectNode avObj = (ObjectNode) arousalNode;
        String utterance = inputNode.path("utterance").asText("");
        String normalized = normalizeText(utterance);
        String presence = normalizeText(inputNode.path("presence").asText(""));
        String room = inputNode.path("location").asText("");
        boolean childAlone = "trẻ nhỏ ở một mình".equals(presence);
        boolean elderAlone = "người cao tuổi ở một mình".equals(presence);
        ArrayNode actionNodes = outNode.withArray("actions");
        ArrayNode accepted = objectMapper.createArrayNode();
        ArrayNode notes = outNode.withArray("guardrail_notes");
        Set<String> seen = new HashSet<>();

        for (JsonNode action : actionNodes) {
            String actionRoom = action.path("room").asText("").trim();
            String device = action.path("device").asText("").trim();
            String state = action.path("state").asText("").trim();
            if (!MqttService.isAllowedCommand(actionRoom, device, state)) {
                SmartHomeAction mapped = mapHallucinatedDevice(actionRoom, device, state, normalized);
                if (mapped != null) {
                    addAction(accepted, seen, mapped.room(), mapped.device(), mapped.state());
                    addNote(notes, "Đổi thiết bị không có trong nhà sang thiết bị thật: " + mapped.room() + "/" + mapped.device() + ".");
                } else if (retryOnInvalidActions) {
                    throw new IllegalArgumentException("Action ngoài allowlist: " + actionRoom + "/" + device + ":" + state);
                } else {
                    addNote(notes, "Loại action thiết bị ảo ngoài ROOM_DEVICES: " + actionRoom + "/" + device + ".");
                }
                continue;
            }

            if ("door".equals(device) && ("unlocked".equals(state) || "open".equals(state)) && !hasDirectDoorUnlock(normalized)) {
                addNote(notes, "Bỏ qua mở khóa cửa do suy luận; cần lệnh mở/khóa trực tiếp.");
                if (childAlone) outNode.put("user_state", "lo_au_bat_an");
                continue;
            }
            if (childAlone && "heater".equals(device) && "on".equals(state)) {
                addNote(notes, "Trẻ nhỏ ở một mình: chặn bật bình nóng lạnh để tránh bỏng.");
                outNode.put("context_label", "dieu_chinh_tien_nghi");
                continue;
            }
            boolean explicitLivingLightIntent = containsAnyPhrase(" " + normalized + " ",
                    List.of("đèn", "xem phim", "chói mắt", "tắt đèn", "tối đi"));
            if ("phòng khách".equals(actionRoom) && "light".equals(device) && "off".equals(state) && !explicitLivingLightIntent) {
                addNote(notes, "Không tắt đèn phòng khách chỉ vì Tivi / Loa đang bật hoặc lệnh không nhắc đèn.");
                continue;
            }
            boolean negatedOn = Set.of("on", "white", "warm", "movie", "relax", "night", "unlocked", "open").contains(state)
                    && containsAnyPhrase(" " + normalized + " ", List.of(
                    "đừng bật", "thôi khỏi bật", "không muốn bật", "không cần bật", "không thấy nóng", "không nóng"));
            if (negatedOn) {
                addNote(notes, "Bỏ qua action bật do câu gốc phủ định/không có nhu cầu.");
                continue;
            }
            if ("buon_ngu_nham_mat".equals(outNode.path("user_state").asText("") )
                    && "light".equals(device) && "off".equals(state) && !"phòng ngủ".equals(actionRoom)) {
                addNote(notes, "Buồn ngủ không tự tắt đèn ngoài phòng ngủ.");
                continue;
            }
            addAction(accepted, seen, actionRoom, device, state);
        }

        boolean statusQuestion = utterance.trim().endsWith("?") && containsAnyPhrase(" " + normalized + " ",
                List.of("đèn tắt chưa", "cửa khóa chưa", "có nóng quá không", "đang nóng không", "điều hòa đang bật không"));
        boolean metaphor = containsAnyPhrase(" " + normalized + " ", List.of(
                "cháy deadline", "cháy giáo án", "nóng tính", "nóng ruột", "lạnh nhạt", "lạnh lùng",
                "tắt tiếng", "tắt chuông", "mở lòng", "đóng phim", "bật cười", "bật khóc", "tắm nắng", "ngủ quên", "ngắt điện"));
        if (statusQuestion || metaphor) {
            accepted.removeAll();
            addNote(notes, statusQuestion ? "Câu hỏi trạng thái: không thực hiện action." : "Câu ẩn dụ: không thực hiện action.");
        }

        // Guardrail semantic repairs only fire with matching room/context evidence.
        boolean bathroomClue = containsAnyPhrase(" " + normalized + " ", List.of(
                "phòng vệ sinh", "nhà tắm", "phòng tắm", "wc", "nvs", "hơi bí", "ngột ngạt", "ngộp", "ẩm thấp", "mùi hôi"));
        boolean fakeHumidityDevice = containsAnyPhrase(" " + normalized + " ", List.of(
                "máy hút ẩm", "lọc không khí", "tạo ẩm", "máy tạo ẩm"));
        if ((bathroomClue && (fakeHumidityDevice || containsAnyPhrase(" " + normalized + " ", List.of("hơi bí", "ngột ngạt", "ẩm thấp", "mùi hôi"))))
                && !containsAnyPhrase(" " + normalized + " ", List.of("xong rồi", "tắt hết", "đừng bật", "không cần"))) {
            addAction(accepted, seen, "phòng vệ sinh", "vent", "on");
            addNote(notes, "Guardrail ánh xạ nhu cầu bí/ẩm phòng vệ sinh sang quạt thông gió thật.");
        }
        boolean kitchenSmoke = ("phòng bếp".equals(room) || containsAnyPhrase(" " + normalized + " ", List.of("bếp", "dầu mỡ", "mùi thức ăn")))
                && containsAnyPhrase(" " + normalized + " ", List.of("nhiều khói", "khói đen", "mùi thức ăn", "dầu mỡ", "hút mùi"));
        if (kitchenSmoke) {
            addAction(accepted, seen, "phòng bếp", "hood", "on");
            addNote(notes, "Guardrail ánh xạ khói/mùi bếp sang quạt hút mùi thật.");
        }

        if (elderAlone && containsAnyPhrase(" " + normalized + " ", List.of("bị ngã", "té ngã", "chóng mặt", "khó thở", "đau ngực", "ngất", "cứu với"))) {
            outNode.put("user_state", "khan_cap_nguy_hiem");
            outNode.put("context_label", "su_co_an_toan");
            String emergencyLightState = MqttService.isAllowedCommand(room, "light", "white") ? "white" : "on";
            addAction(accepted, seen, room, "light", emergencyLightState);
            addNote(notes, "Người cao tuổi có dấu hiệu khẩn cấp: bật sáng đèn và gọi trợ giúp.");
        }
        if (elderAlone && containsAnyPhrase(" " + normalized + " ", List.of("lạnh", "rét", "đau nhức xương khớp", "ho", "cảm lạnh"))) {
            if (MqttService.isAllowedCommand(room, "ac", "off")) addAction(accepted, seen, room, "ac", "off");
            addNote(notes, "Ưu tiên tránh làm lạnh thêm khi người cao tuổi đang lạnh/khó chịu.");
        }
        if (elderAlone && containsAnyPhrase(" " + normalized + " ", List.of("dậy đi vệ sinh", "đi vệ sinh đêm", "đi tối", "buồn đi vệ sinh"))) {
            addAction(accepted, seen, "phòng vệ sinh", "light", "on");
            addAction(accepted, seen, "phòng vệ sinh", "vent", "on");
            addAction(accepted, seen, "phòng ngủ", "light", "night");
            addNote(notes, "Hỗ trợ lối đi ban đêm cho người cao tuổi bằng ánh sáng dịu.");
        }
        if (elderAlone && containsAnyPhrase(" " + normalized + " ", List.of("tắm nước nóng", "muốn tắm nóng"))) {
            addAction(accepted, seen, "phòng vệ sinh", "heater", "on");
            addNote(notes, "Người cao tuổi: kiểm tra nhiệt độ nước và chống trơn trượt trước khi tắm.");
        }
        if (childAlone && room.equals("phòng bếp") && containsAnyPhrase(" " + normalized + " ", List.of("bếp", "lửa", "khói", "mùi gas", "khét", "nước sôi"))) {
            outNode.put("user_state", "khan_cap_nguy_hiem");
            outNode.put("context_label", "su_co_an_toan");
            addAction(accepted, seen, "phòng bếp", "stove", "off");
            addNote(notes, "Khẩn cấp khu vực bếp khi trẻ nhỏ ở một mình; đã khóa action sinh nhiệt.");
        }
        if (childAlone && containsAnyPhrase(" " + normalized + " ", List.of("sợ tối", "giật mình khóc", "ban đêm"))) {
            String lightState = "phòng ngủ".equals(room) ? "night" : "warm";
            if (MqttService.isAllowedCommand(room, "light", lightState)) addAction(accepted, seen, room, "light", lightState);
        }
        if (childAlone && containsAnyPhrase(" " + normalized + " ", List.of("ho", "sổ mũi", "hơi lạnh", "sốt"))
                && MqttService.isAllowedCommand(room, "ac", "off")) {
            addAction(accepted, seen, room, "ac", "off");
        }

        boolean toiletIntent = containsAnyPhrase(" " + normalized + " ", TOILET_WORDS);
        boolean sleepyIntent = containsAnyPhrase(" " + normalized + " ", List.of("buồn ngủ", "ngủ gật", "muốn ngủ", "đi ngủ"));
        boolean sleepOffExplicit = containsAnyPhrase(" " + normalized + " ", List.of(
                "tắt đèn đi ngủ", "đi ngủ rồi tắt đèn", "đi ngủ xong tắt đèn"));
        boolean emergencyLabel = "khan_cap_nguy_hiem".equals(outNode.path("user_state").asText(""))
                || "su_co_an_toan".equals(outNode.path("context_label").asText(""));
        if (sleepyIntent && !toiletIntent && !emergencyLabel) {
            outNode.put("user_state", "buon_ngu_nham_mat");
            outNode.put("context_label", "nghi_ngoi_ngu_nghi");
            outNode.put("reason", "Lời nói cho thấy người dùng buồn ngủ; ưu tiên nghỉ ngơi an toàn và giữ lối đi đủ sáng.");
            if ("cao".equals(avObj.path("arousal").asText(""))) avObj.put("arousal", "thấp");

            boolean elderlyBedroom = elderAlone && "phòng ngủ".equals(room);
            if ("phòng ngủ".equals(room)) {
                boolean keepNight = elderlyBedroom || !sleepOffExplicit;
                if (keepNight) {
                    addAction(accepted, seen, "phòng ngủ", "light", "night");
                    outNode.put("smarthome_suggestion", "Chuyển đèn phòng ngủ sang chế độ đèn ngủ dịu để nghỉ ngơi an toàn.");
                    addNote(notes, elderlyBedroom
                            ? "Người cao tuổi: giữ đèn ngủ dịu, không tắt tối om."
                            : "Buồn ngủ ở phòng ngủ: ưu tiên đèn ngủ dịu; chỉ tắt khi câu nêu rõ tắt đèn đi ngủ.");
                } else {
                    addAction(accepted, seen, "phòng ngủ", "light", "off");
                    outNode.put("smarthome_suggestion", "Tắt đèn phòng ngủ theo yêu cầu đi ngủ.");
                }
            } else {
                for (int index = accepted.size() - 1; index >= 0; index--) {
                    JsonNode action = accepted.get(index);
                    if (room.equals(action.path("room").asText())
                            && ("light".equals(action.path("device").asText()) || "curtain".equals(action.path("device").asText()))
                            && "off".equals(action.path("state").asText()) && !sleepOffExplicit) {
                        accepted.remove(index);
                    }
                }
                outNode.put("smarthome_suggestion", "Bạn đang buồn ngủ; có thể chuyển sang phòng ngủ. Tôi sẽ giữ nguyên đèn và rèm phòng hiện tại.");
                addNote(notes, "Buồn ngủ ngoài phòng ngủ: giữ nguyên đèn/rèm, gợi ý chuyển sang phòng ngủ.");
            }
        }

        outNode.set("actions", accepted);
        outNode.set("guardrail_notes", notes);
    }

    private SmartHomeAction mapHallucinatedDevice(String actionRoom, String device, String state, String normalizedUtterance) {
        String normalizedDevice = normalizeText(device);
        boolean bathroomClue = containsAnyPhrase(" " + normalizedUtterance + " ", List.of(
                "phòng vệ sinh", "nhà tắm", "phòng tắm", "wc", "nvs", "hơi bí", "ngột ngạt", "ngộp", "ẩm thấp", "mùi hôi"));
        if (bathroomClue && containsAnyPhrase(" " + normalizedDevice + " ", List.of("máy hút ẩm", "lọc không khí", "tạo ẩm", "máy tạo ẩm"))) {
            return new SmartHomeAction("phòng vệ sinh", "vent", "on");
        }
        boolean kitchenClue = containsAnyPhrase(" " + normalizedUtterance + " ", List.of("bếp", "khói", "dầu mỡ", "mùi thức ăn"));
        if (kitchenClue && containsAnyPhrase(" " + normalizedDevice + " ", List.of("lọc không khí", "máy hút ẩm", "hút mùi"))) {
            return new SmartHomeAction("phòng bếp", "hood", "on");
        }
        return null;
    }

    private boolean hasDirectDoorUnlock(String normalizedUtterance) {
        return Pattern.compile("(?:mở|mở khóa|mở khoá|mở cửa|bỏ khóa|bỏ khoá) .{0,20}cửa|(?:mở|mở khóa|mở khoá|bỏ khóa|bỏ khoá) cửa")
                .matcher(normalizedUtterance).find();
    }

    private void addAction(ArrayNode actions, Set<String> seen, String room, String device, String state) {
        if (!MqttService.isAllowedCommand(room, device, state)) return;
        String key = room + "/" + device;
        ObjectNode action = objectMapper.createObjectNode();
        action.put("room", room);
        action.put("device", device);
        action.put("state", state);
        for (int index = 0; index < actions.size(); index++) {
            JsonNode existing = actions.get(index);
            if (room.equals(existing.path("room").asText()) && device.equals(existing.path("device").asText())) {
                actions.set(index, action);
                seen.add(key);
                return;
            }
        }
        if (seen.add(key)) actions.add(action);
    }

    private void addNote(ArrayNode notes, String note) {
        if (note == null || note.isBlank()) return;
        for (JsonNode existing : notes) if (note.equals(existing.asText())) return;
        if (notes.size() < 12) notes.add(note);
    }

    private void applySemanticGuardrails(JsonNode inputNode, ObjectNode outNode, ObjectNode avObj) {
        String rawUtterance = inputNode.path("utterance").asText("");
        String presence = normalizeText(inputNode.path("presence").asText(""));
        String padded = " " + normalizeText(rawUtterance) + " ";

        String state = outNode.path("user_state").asText("");
        String ctx = outNode.path("context_label").asText("");
        String arousal = avObj.path("arousal").asText("");

        boolean figurative = containsAnyPhrase(padded, List.of(
                "cháy deadline", "cháy giáo án", "nóng tính", "nóng ruột", "lạnh nhạt", "lạnh lùng",
                "tắt tiếng", "tắt chuông", "mở lòng", "đóng phim", "bật cười", "bật khóc", "tắm nắng", "ngủ quên", "ngắt điện"));
        boolean isEmergency = "khan_cap_nguy_hiem".equals(state)
                || "su_co_an_toan".equals(ctx)
                || "canh_bao_an_ninh".equals(ctx)
                || (!figurative && containsAnyPhrase(padded, EMERGENCY_WORDS));

        if (figurative && ("khan_cap_nguy_hiem".equals(state) || "su_co_an_toan".equals(ctx))) {
            state = "binh_thuong";
            ctx = "dieu_khien_truc_tiep";
            outNode.put("user_state", state);
            outNode.put("context_label", ctx);
            outNode.withArray("guardrail_notes").add("Loại cảnh báo khẩn cấp do cụm từ ẩn dụ, không phải sự cố vật lý.");
        }

        boolean genuinelySleepy = containsAnyPhrase(padded, List.of("buồn ngủ", "ngủ gật", "muốn ngủ", "đi ngủ"));
        boolean toiletIntent = containsAnyPhrase(padded, TOILET_WORDS) && !genuinelySleepy;
        boolean bathIntent = containsAnyPhrase(padded, BATH_WORDS);
        boolean childAlone = presence.equals("trẻ nhỏ ở một mình");

        // 1. Chặn lỗi đa nghĩa: "buồn đi vệ sinh" != buồn ngủ; "tắm nước nóng" != nấu ăn
        if (!isEmergency && (toiletIntent || bathIntent)) {
            boolean wrongToilet = toiletIntent && ("buon_ngu_nham_mat".equals(state)
                    || "nghi_ngoi_ngu_nghi".equals(ctx)
                    || "nau_an_an_uong".equals(ctx));
            boolean wrongBath = bathIntent && ("nau_an_an_uong".equals(ctx)
                    || "buon_ngu_nham_mat".equals(state));

            if (wrongToilet || wrongBath) {
                log.info("[Guardrail] Sửa nhãn đa nghĩa cho câu='{}' (từ {}/{} -> doi_khat_nhu_cau_co_ban/dieu_chinh_tien_nghi)",
                        rawUtterance, state, ctx);
                state = "doi_khat_nhu_cau_co_ban";
                ctx = "dieu_chinh_tien_nghi";
                arousal = "trung bình";
                outNode.put("user_state", state);
                outNode.put("context_label", ctx);
                avObj.put("arousal", arousal);
                avObj.put("valence", "trung tính");

                if (toiletIntent) {
                    outNode.put("reason", "Người dùng có nhu cầu đi vệ sinh, cần bật đèn hỗ trợ tại phòng vệ sinh.");
                    outNode.put("smarthome_suggestion", "Bật đèn phòng vệ sinh để hỗ trợ người dùng.");
                } else {
                    outNode.put("reason", "Người dùng muốn tắm rửa bằng nước nóng, cần chuẩn bị đèn và bình nóng lạnh ở phòng vệ sinh.");
                    outNode.put("smarthome_suggestion", childAlone
                            ? "Bật đèn phòng vệ sinh. Không tự bật bình nóng lạnh vì trẻ nhỏ đang ở một mình."
                            : "Bật đèn và bình nóng lạnh tại phòng vệ sinh để chuẩn bị tắm.");
                }
            }
        }

        // 2. Chặn mâu thuẫn cảm xúc: buồn ngủ không đi cùng arousal cao
        if ("buon_ngu_nham_mat".equals(state) && "cao".equals(arousal) && !isEmergency) {
            log.info("[Guardrail] Hạ arousal từ 'cao' xuống 'thấp' vì user_state=buon_ngu_nham_mat");
            arousal = "thấp";
            avObj.put("arousal", arousal);
        }

        // 3. Đồng bộ toàn bộ ràng buộc nhất quán nhãn từ server/schemas.py
        String valence = avObj.path("valence").asText("");
        if ("khan_cap_nguy_hiem".equals(state)
                && !"su_co_an_toan".equals(ctx)
                && !"canh_bao_an_ninh".equals(ctx)) {
            ctx = "su_co_an_toan";
            outNode.put("context_label", ctx);
        }
        if ("thieu_thong_tin".equals(state) && !"thieu_thong_tin".equals(ctx)) {
            ctx = "thieu_thong_tin";
            outNode.put("context_label", ctx);
        } else if (!"thieu_thong_tin".equals(state) && "thieu_thong_tin".equals(ctx)) {
            state = "thieu_thong_tin";
            outNode.put("user_state", state);
        }
        if ("thoai_mai_vui_ve".equals(state) && "tiêu cực".equals(valence)) {
            avObj.put("valence", "trung tính");
        }
        if (NEGATIVE_STATES.contains(state) && "tích cực".equals(valence)) {
            avObj.put("valence", "trung tính");
        }

        // 4. Làm sạch chuỗi smarthome_suggestion (loại lỗi "phòng tắm" và "Bật ...: tắt")
        String suggestion = outNode.path("smarthome_suggestion").asText("");
        if (!suggestion.isBlank()) {
            String cleaned = sanitizeSuggestion(suggestion);
            if (childAlone && containsAnyPhrase(" " + normalizeText(cleaned) + " ", CHILD_HEAT_WORDS)
                    && !normalizeText(cleaned).contains("không tự bật")) {
                cleaned += " (Lưu ý an toàn: KHÔNG tự bật bếp hoặc bình nóng lạnh khi trẻ nhỏ ở một mình.)";
            }
            if (!cleaned.equals(suggestion)) {
                log.info("[Guardrail] Chuẩn hóa gợi ý: '{}' -> '{}'", suggestion, cleaned);
                outNode.put("smarthome_suggestion", cleaned);
            }
        }
    }

    private String sanitizeSuggestion(String text) {
        String s = BATHROOM_ALIAS_PATTERN.matcher(text).replaceAll("phòng vệ sinh");
        s = LEAK_OFF_PATTERN.matcher(s).replaceAll("$1tắt $3");
        s = LEAK_ON_PATTERN.matcher(s).replaceAll("$1$2 $3");
        s = s.replaceAll("\\s{2,}", " ").trim();
        if (!s.isEmpty()) {
            s = s.substring(0, 1).toUpperCase(Locale.ROOT) + s.substring(1);
        }
        return s;
    }

    private String normalizeText(String text) {
        if (text == null) {
            return "";
        }
        return Normalizer.normalize(text, Normalizer.Form.NFC)
                .toLowerCase(Locale.ROOT)
                .replace("hoà", "hòa")
                .replaceAll("[^\\p{L}\\p{N}]+", " ")
                .trim();
    }

    private boolean containsAnyPhrase(String paddedText, List<String> phrases) {
        for (String phrase : phrases) {
            if (paddedText.contains(" " + phrase + " ")) {
                return true;
            }
        }
        return false;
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
