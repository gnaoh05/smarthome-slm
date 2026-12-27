package com.smarthome.slm.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smarthome.slm.dto.SmartHomeDtos.MqttCommand;
import com.smarthome.slm.dto.SmartHomeDtos.MqttCommandsRequest;
import org.eclipse.paho.client.mqttv3.*;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

@Service
public class MqttService {
    private static final Logger log = LoggerFactory.getLogger(MqttService.class);
    public static final Map<String, String> ROOM_SLUGS = Map.of(
            "phòng khách", "phong_khach",
            "phòng bếp", "phong_bep",
            "phòng ngủ", "phong_ngu",
            "phòng làm việc", "phong_lam_viec",
            "cửa nhà", "cua_nha",
            "phòng vệ sinh", "phong_ve_sinh"
    );
    public static final Map<String, Set<String>> ROOM_DEVICES = Map.of(
            "phòng khách", Set.of("light", "ac", "fan", "media", "curtain"),
            "phòng bếp", Set.of("stove", "light", "tableLight", "hood", "fan"),
            "phòng ngủ", Set.of("light", "ac", "fan", "media", "computer", "curtain"),
            "phòng làm việc", Set.of("light", "deskLight", "computer", "ac", "fan", "curtain"),
            "cửa nhà", Set.of("door", "light"),
            "phòng vệ sinh", Set.of("light", "vent", "heater")
    );
    public static final Map<String, Map<String, Set<String>>> ROOM_DEVICE_STATES = Map.of(
            "phòng khách", Map.of("light", Set.of("white", "warm", "movie", "off"), "ac", Set.of("on", "off"), "fan", Set.of("on", "off"), "media", Set.of("on", "off"), "curtain", Set.of("on", "off")),
            "phòng bếp", Map.of("stove", Set.of("on", "off"), "light", Set.of("on", "off"), "tableLight", Set.of("on", "off"), "hood", Set.of("on", "off"), "fan", Set.of("on", "off")),
            "phòng ngủ", Map.of("light", Set.of("white", "relax", "night", "off"), "ac", Set.of("on", "off"), "fan", Set.of("on", "off"), "media", Set.of("on", "off"), "computer", Set.of("on", "off"), "curtain", Set.of("on", "off")),
            "phòng làm việc", Map.of("light", Set.of("on", "off"), "deskLight", Set.of("on", "off"), "computer", Set.of("on", "off"), "ac", Set.of("on", "off"), "fan", Set.of("on", "off"), "curtain", Set.of("on", "off")),
            "cửa nhà", Map.of("door", Set.of("locked", "unlocked", "open"), "light", Set.of("on", "off")),
            "phòng vệ sinh", Map.of("light", Set.of("on", "off"), "vent", Set.of("on", "off"), "heater", Set.of("on", "off"))
    );

    static {
        if (!ROOM_SLUGS.keySet().equals(ROOM_DEVICES.keySet()) || !ROOM_DEVICES.keySet().equals(ROOM_DEVICE_STATES.keySet())) {
            throw new IllegalStateException("MQTT room registry is out of sync");
        }
        ROOM_DEVICES.forEach((room, devices) -> {
            if (!devices.equals(ROOM_DEVICE_STATES.get(room).keySet())) {
                throw new IllegalStateException("MQTT device registry is out of sync for " + room);
            }
        });
    }

    @Value("${mqtt.enabled:true}") private boolean enabled;
    @Value("${mqtt.broker-url:tcp://broker.emqx.io:1883}") private String brokerUrl;
    @Value("${mqtt.client-id:smarthome-slm-backend}") private String configuredClientId;
    @Value("${mqtt.topic-prefix:smarthome/gnaoh05}") private String topicPrefix;
    @Value("${mqtt.qos:1}") private int qos;
    @Value("${mqtt.retained-state:true}") private boolean retainedState;
    @Value("${mqtt.username:}") private String username;
    @Value("${mqtt.password:}") private String password;

    private final ObjectMapper objectMapper;
    private final AtomicBoolean connected = new AtomicBoolean(false);
    private final AtomicBoolean connectInFlight = new AtomicBoolean(false);
    private final ScheduledExecutorService reconnectExecutor = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread thread = new Thread(r, "mqtt-connect-retry");
        thread.setDaemon(true);
        return thread;
    });
    private volatile MqttAsyncClient client;
    private volatile String lastPublish = "";
    private volatile String lastError = "";

    public MqttService(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @PostConstruct
    public void start() {
        if (!enabled) {
            log.info("MQTT đang tắt theo cấu hình");
            return;
        }
        try {
            String clientId = configuredClientId + "-" + UUID.randomUUID().toString().substring(0, 8);
            client = new MqttAsyncClient(brokerUrl, clientId, new MemoryPersistence());
            client.setCallback(new MqttCallback() {
                @Override public void connectionLost(Throwable cause) {
                    connected.set(false);
                    lastError = cause == null ? "Mất kết nối MQTT" : safeMessage(cause);
                    log.warn("MQTT mất kết nối: {}", lastError);
                }

                @Override public void messageArrived(String topic, MqttMessage message) {}

                @Override public void deliveryComplete(IMqttDeliveryToken token) {}
            });
            reconnectExecutor.scheduleWithFixedDelay(this::connectIfNeeded, 0, 10, TimeUnit.SECONDS);
        } catch (Exception error) {
            lastError = safeMessage(error);
            log.warn("Không khởi tạo được MQTT; Spring Boot vẫn tiếp tục chạy: {}", lastError);
        }
    }

    private void connectIfNeeded() {
        MqttAsyncClient current = client;
        if (!enabled || current == null || current.isConnected() || !connectInFlight.compareAndSet(false, true)) return;
        try {
            MqttConnectOptions options = new MqttConnectOptions();
            options.setAutomaticReconnect(true);
            options.setCleanSession(true);
            options.setConnectionTimeout(5);
            options.setKeepAliveInterval(20);
            if (username != null && !username.isBlank()) {
                options.setUserName(username);
                options.setPassword(password == null ? new char[0] : password.toCharArray());
            }
            current.connect(options, null, new IMqttActionListener() {
                @Override public void onSuccess(IMqttToken asyncActionToken) {
                    connected.set(true);
                    connectInFlight.set(false);
                    lastError = "";
                    log.info("Đã kết nối MQTT broker {}", brokerUrl);
                }

                @Override public void onFailure(IMqttToken asyncActionToken, Throwable exception) {
                    connected.set(false);
                    connectInFlight.set(false);
                    lastError = safeMessage(exception);
                    log.warn("MQTT chưa kết nối (sẽ thử lại): {}", lastError);
                }
            });
        } catch (Exception error) {
            connected.set(false);
            connectInFlight.set(false);
            lastError = safeMessage(error);
            log.warn("MQTT connect chưa thành công (sẽ thử lại): {}", lastError);
        }
    }

    public Map<String, Object> status() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("enabled", enabled);
        result.put("connected", enabled && connected.get());
        result.put("broker_url", brokerUrl);
        result.put("topic_prefix", topicPrefix);
        result.put("last_publish", lastPublish);
        result.put("last_error", lastError);
        return result;
    }

    public Map<String, Object> healthFields() {
        return Map.of(
                "mqtt_enabled", enabled,
                "mqtt_connected", enabled && connected.get(),
                "mqtt_broker_url", brokerUrl,
                "mqtt_topic_prefix", topicPrefix
        );
    }

    public static boolean isAllowedCommand(String room, String device, String state) {
        return ROOM_DEVICE_STATES.getOrDefault(room, Map.of())
                .getOrDefault(device, Set.of()).contains(state);
    }

    public static Set<String> allDevices() {
        Set<String> result = new TreeSet<>();
        ROOM_DEVICE_STATES.values().forEach(devices -> result.addAll(devices.keySet()));
        return result;
    }

    public static Set<String> allStates() {
        Set<String> result = new TreeSet<>();
        ROOM_DEVICE_STATES.values().forEach(devices -> devices.values().forEach(result::addAll));
        return result;
    }

    public String describeAllowlist() {
        StringJoiner rooms = new StringJoiner("; ");
        ROOM_DEVICE_STATES.forEach((room, devices) -> {
            StringJoiner roomDevices = new StringJoiner(", ");
            devices.forEach((device, states) -> roomDevices.add(device + "[" + String.join("/", new TreeSet<>(states)) + "]"));
            rooms.add(room + " (" + ROOM_SLUGS.get(room) + "): " + roomDevices);
        });
        return rooms.toString();
    }

    public Map<String, Object> publish(String room, String device, String state) {
        publishCommand(new MqttCommand(room, device, state));
        return status();
    }

    public Map<String, Object> publishBatch(MqttCommandsRequest request) {
        if (request.commands() == null || request.commands().isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "commands không được rỗng");
        }
        Set<String> seen = new HashSet<>();
        for (MqttCommand command : request.commands()) {
            String key = command.room() + "/" + command.device();
            if (!seen.add(key)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "commands bị trùng thiết bị: " + key);
            }
            publishCommand(command);
        }
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("source", blankDefault(request.source(), "unknown"));
        event.put("utterance", Objects.requireNonNullElse(request.utterance(), ""));
        event.put("user_state", Objects.requireNonNullElse(request.userState(), ""));
        event.put("context_label", Objects.requireNonNullElse(request.contextLabel(), ""));
        event.put("commands", request.commands());
        event.put("ts", Instant.now().toString());
        publishJson(topicPrefix + "/events/last", event, retainedState);
        return status();
    }

    private void publishCommand(MqttCommand command) {
        String room = command.room() == null ? "" : command.room().trim();
        String device = command.device() == null ? "" : command.device().trim();
        String state = command.state() == null ? "" : command.state().trim();
        String slug = ROOM_SLUGS.get(room);
        if (slug == null || !ROOM_DEVICES.get(room).contains(device)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "room/device không nằm trong allowlist");
        }
        if (!isAllowedCommand(room, device, state)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "state không nằm trong allowlist");
        }
        requireConnected();
        String base = topicPrefix + "/" + slug + "/" + device;
        publishText(base + "/set", state, false);
        publishText(base + "/state", state, retainedState);
    }

    private void requireConnected() {
        if (!enabled || client == null || !client.isConnected()) {
            String message = enabled ? "MQTT broker chưa kết nối" : "MQTT đang bị tắt";
            lastError = message;
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, message);
        }
    }

    private void publishText(String topic, String value, boolean retained) {
        try {
            client.publish(topic, value.getBytes(StandardCharsets.UTF_8), qos, retained);
            lastPublish = Instant.now().toString();
            lastError = "";
        } catch (MqttException error) {
            connected.set(false);
            lastError = safeMessage(error);
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "MQTT publish lỗi: " + lastError);
        }
    }

    private void publishJson(String topic, Object value, boolean retained) {
        try {
            requireConnected();
            publishText(topic, objectMapper.writeValueAsString(value), retained);
        } catch (ResponseStatusException error) {
            throw error;
        } catch (Exception error) {
            lastError = safeMessage(error);
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Không tạo được MQTT event");
        }
    }

    private static String blankDefault(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }

    private static String safeMessage(Throwable error) {
        return error == null || error.getMessage() == null ? "lỗi không rõ" : error.getMessage();
    }

    @PreDestroy
    public void stop() {
        reconnectExecutor.shutdownNow();
        MqttAsyncClient current = client;
        if (current != null) {
            try {
                if (current.isConnected()) current.disconnectForcibly(500, 500);
                current.close();
            } catch (Exception ignored) {}
        }
    }
}
