package com.smarthome.slm.controller;

import com.smarthome.slm.service.SlmInferenceService;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.Map;

@CrossOrigin(origins = "*")
@RestController
@RequestMapping("/api")
public class TranscribeController {

    private static final Logger log = LoggerFactory.getLogger(TranscribeController.class);

    private final SlmInferenceService slmInferenceService;

    public TranscribeController(SlmInferenceService slmInferenceService) {
        this.slmInferenceService = slmInferenceService;
    }

    @PostMapping(value = "/transcribe", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Object transcribe(@RequestParam("file") MultipartFile file) {
        if (file == null || file.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of(
                    "error", "Bad Request",
                    "message", "Tep am thanh rong."
            ));
        }
        return ResponseEntity.ok(slmInferenceService.transcribeAudio(file));
    }

    @PostMapping(value = "/transcribe-base64", consumes = MediaType.APPLICATION_JSON_VALUE)
    public Object transcribeBase64(@RequestBody Map<String, Object> body) {
        Object raw = body == null ? null : body.get("audio_base64");
        int receivedChars = raw == null ? 0 : raw.toString().length();
        log.info("[VOICE] transcribe-base64 received base64Chars={}", receivedChars);
        if (raw == null || raw.toString().isBlank()) {
            log.warn("[VOICE] transcribe-base64 rejected: missing audio_base64");
            return ResponseEntity.badRequest().body(Map.of(
                    "error", "Bad Request",
                    "message", "Thieu truong audio_base64."
            ));
        }
        String b64 = raw.toString().trim();
        int comma = b64.indexOf(',');
        if (comma != -1) {
            b64 = b64.substring(comma + 1);
        }
        try {
            byte[] bytes = Base64.getMimeDecoder().decode(b64);
            if (bytes.length == 0) {
                log.warn("[VOICE] transcribe-base64 rejected: decoded audio is empty base64Chars={}", receivedChars);
                return ResponseEntity.badRequest().body(Map.of(
                        "error", "Bad Request",
                        "message", "Du lieu am thanh giai ma rong."
                ));
            }
            log.info("[VOICE] transcribe-base64 decoded audioBytes={}", bytes.length);
            Object result = slmInferenceService.transcribeAudio(new ByteArrayMultipartFile(bytes));
            if (result instanceof Map<?, ?> resultMap) {
                Object text = resultMap.get("text");
                log.info("[VOICE] transcribe-base64 complete audioBytes={} textLength={} f0_hz={} latency_ms={}",
                        bytes.length,
                        text instanceof String ? ((String) text).length() : 0,
                        resultMap.get("f0_hz"),
                        resultMap.get("latency_ms"));
            } else {
                log.info("[VOICE] transcribe-base64 complete audioBytes={} resultType={}",
                        bytes.length, result == null ? "null" : result.getClass().getSimpleName());
            }
            return ResponseEntity.ok(result);
        } catch (RuntimeException error) {
            log.warn("[VOICE] transcribe-base64 failed base64Chars={} error={}", receivedChars, error.getMessage());
            throw error;
        }
    }

    private static class ByteArrayMultipartFile implements MultipartFile {
        private final byte[] content;

        ByteArrayMultipartFile(byte[] content) {
            this.content = content;
        }

        @Override
        public String getName() {
            return "file";
        }

        @Override
        public String getOriginalFilename() {
            return "voice.m4a";
        }

        @Override
        public String getContentType() {
            return "audio/m4a";
        }

        @Override
        public boolean isEmpty() {
            return content == null || content.length == 0;
        }

        @Override
        public long getSize() {
            return content.length;
        }

        @Override
        public byte[] getBytes() {
            return content;
        }

        @Override
        public InputStream getInputStream() {
            return new ByteArrayInputStream(content);
        }

        @Override
        public void transferTo(File dest) throws IOException {
            Files.write(dest.toPath(), content);
        }

        @Override
        public void transferTo(Path dest) throws IOException {
            Files.write(dest, content);
        }
    }
}
