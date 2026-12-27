package com.smarthome.slm.controller;

import com.smarthome.slm.dto.SmartHomeDtos.MqttCommandsRequest;
import com.smarthome.slm.dto.SmartHomeDtos.MqttPublishRequest;
import com.smarthome.slm.service.MqttService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/mqtt")
@CrossOrigin(origins = "*")
public class MqttController {
    private final MqttService mqttService;

    public MqttController(MqttService mqttService) {
        this.mqttService = mqttService;
    }

    @GetMapping("/status")
    public Map<String, Object> status() {
        return mqttService.status();
    }

    @PostMapping("/publish")
    public Map<String, Object> publish(@Valid @RequestBody MqttPublishRequest request) {
        return mqttService.publish(request.room(), request.device(), request.state());
    }

    @PostMapping("/commands")
    public Map<String, Object> commands(@Valid @RequestBody MqttCommandsRequest request) {
        return mqttService.publishBatch(request);
    }
}
