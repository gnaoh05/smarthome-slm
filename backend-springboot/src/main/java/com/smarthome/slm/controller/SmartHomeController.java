package com.smarthome.slm.controller;

import com.smarthome.slm.dto.SmartHomeDtos.*;
import com.smarthome.slm.service.MqttService;
import com.smarthome.slm.service.SlmInferenceService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/api")
@CrossOrigin(origins = "*")
public class SmartHomeController {

    private final SlmInferenceService slmService;
    private final MqttService mqttService;

    public SmartHomeController(SlmInferenceService slmService, MqttService mqttService) {
        this.slmService = slmService;
        this.mqttService = mqttService;
    }

    @GetMapping("/health")
    public Map<String, Object> health() {
        Map<String, Object> result = new LinkedHashMap<>(slmService.checkHealth());
        result.putAll(mqttService.healthFields());
        return result;
    }

    @GetMapping("/presets")
    public List<PresetScenario> presets() {
        return List.of(
                new PresetScenario(
                        "1. Vui vẻ đồng nhất",
                        "Lời khớp giọng",
                        new SmartHomeInput(
                                "19:30", "phòng khách", "có người thân ở cạnh",
                                List.of("đèn phòng khách: sáng trắng", "tivi/loa đang bật"), "tiếng tivi/nhạc nền",
                                "Cuối cùng cũng xong hết việc rồi, tối nay cả nhà mở phim xem nhé!",
                                new VocalAcoustics("cao", "bình thường", "to/mạnh", "nhanh/dồn dập", "trong rõ", "không", "không")
                        )
                ),
                new PresetScenario(
                        "2. Giấu mệt mỏi (Mâu thuẫn)",
                        "Lời nói != Ngữ điệu",
                        new SmartHomeInput(
                                "23:20", "phòng làm việc", "có người thân ở cạnh",
                                List.of("đèn phòng làm việc bật", "điều hòa bật"), "tiếng quạt/máy móc",
                                "Ừ anh ổn mà, em cứ đi ngủ trước đi đừng đợi.",
                                new VocalAcoustics("thấp", "đều đều", "nhỏ/yếu", "chậm", "khàn/hụt hơi", "vừa", "thở dài")
                        )
                ),
                new PresetScenario(
                        "3. Khẩn cấp an toàn",
                        "Cảnh báo cao",
                        new SmartHomeInput(
                                "21:10", "phòng bếp", "ở một mình",
                                List.of("đèn bếp sáng", "bếp/ấm đun đang bật"), "tiếng va chạm/đổ vỡ",
                                "Ối chết rồi khói bốc lên ở ổ cắm bếp, ngắt điện mau!",
                                new VocalAcoustics("cao", "biến thiên mạnh", "to/mạnh", "nhanh/dồn dập", "run/hụt hơi", "không", "la hét")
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
