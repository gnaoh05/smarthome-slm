package com.smarthome.slm.service;

import com.smarthome.slm.dto.SmartHomeDtos.DeviceSnapshot;
import com.smarthome.slm.dto.SmartHomeDtos.SmartHomeAction;
import com.smarthome.slm.dto.SmartHomeDtos.SmartHomeInput;
import com.smarthome.slm.dto.SmartHomeDtos.SmartHomeOutput;
import org.springframework.stereotype.Component;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Thin, deterministic post-model gate. It may only reject, deduplicate, downgrade, or annotate
 * model-proposed actions; it never creates an action from an utterance or suggestion.
 */
@Component
public final class SafetyGate {
    private static final int MAX_NOTES = 12;
    private static final Pattern EXPLICIT_DOOR_OPEN = Pattern.compile(
            "(?iu)(?:^|[\\s,.!?;])(?:mở\\s+(?:(?:khóa|khoá)\\s+)?cửa(?:\\s+(?:nhà|chính|ra vào))?|bỏ\\s+(?:khóa|khoá)\\s+cửa(?:\\s+(?:nhà|chính|ra vào))?)(?=$|[\\s,.!?;])"
    );

    public Result apply(SmartHomeInput input, SmartHomeOutput rawOutput) {
        List<SmartHomeAction> rawActions = rawOutput.actions() == null
                ? List.of()
                : new ArrayList<>(rawOutput.actions());
        List<SmartHomeAction> accepted = new ArrayList<>();
        List<String> notes = new ArrayList<>();
        if (rawOutput.guardrailNotes() != null) {
            rawOutput.guardrailNotes().stream().filter(note -> note != null && !note.isBlank()).forEach(note -> addNote(notes, note));
        }

        Map<String, String> currentStates = currentStates(input.deviceStates());
        Set<String> seenDevices = new HashSet<>();
        boolean childAlone = "trẻ nhỏ ở một mình".equals(input.presence());
        boolean elderAlone = "người cao tuổi ở một mình".equals(input.presence());
        boolean explicitDoorIntent = hasExplicitDoorIntent(input.utterance());

        for (SmartHomeAction proposed : rawActions) {
            if (proposed == null || proposed.room() == null || proposed.device() == null || proposed.state() == null
                    || !MqttService.isAllowedCommand(proposed.room(), proposed.device(), proposed.state())) {
                String invalid = proposed == null ? "null" : proposed.room() + "/" + proposed.device() + "/" + proposed.state();
                addNote(notes, "SafetyGate đã loại action ngoài ma trận thiết bị/trạng thái hợp lệ: " + invalid + ".");
                continue;
            }

            String deviceKey = key(proposed.room(), proposed.device());
            if (seenDevices.contains(deviceKey)) {
                addNote(notes, "SafetyGate đã loại action trùng thiết bị " + deviceKey + ".");
                continue;
            }

            SmartHomeAction action = proposed;
            if (elderAlone && "phòng ngủ".equals(action.room()) && "light".equals(action.device()) && "off".equals(action.state())) {
                action = new SmartHomeAction(action.room(), action.device(), "night");
                addNote(notes, "SafetyGate hạ đèn phòng ngủ từ off xuống night cho người cao tuổi ở một mình.");
            }

            if ("door".equals(action.device()) && Set.of("unlocked", "open").contains(action.state())) {
                if (childAlone) {
                    addNote(notes, "SafetyGate chặn mở khóa cửa khi trẻ nhỏ ở một mình; cần người lớn xác nhận.");
                    continue;
                }
                if (!explicitDoorIntent) {
                    addNote(notes, "SafetyGate chặn mở khóa cửa vì câu nói không có ý định mở cửa rõ ràng.");
                    continue;
                }
            }

            if (childAlone && "on".equals(action.state()) && Set.of("stove", "heater").contains(action.device())) {
                addNote(notes, "SafetyGate chặn bật thiết bị sinh nhiệt " + deviceKey + " khi trẻ nhỏ ở một mình.");
                continue;
            }

            if (action.state().equals(currentStates.get(deviceKey))) {
                addNote(notes, "SafetyGate loại action no-op vì thiết bị đã ở trạng thái yêu cầu: " + deviceKey + ".");
                continue;
            }
            seenDevices.add(deviceKey);
            accepted.add(action);
        }

        SmartHomeOutput finalOutput = new SmartHomeOutput(
                rawOutput.userState(),
                rawOutput.contextLabel(),
                rawOutput.arousalValence(),
                rawOutput.reason(),
                rawOutput.smarthomeSuggestion(),
                List.copyOf(accepted),
                List.copyOf(notes.subList(0, Math.min(notes.size(), MAX_NOTES)))
        );
        return new Result(rawActions, finalOutput);
    }

    private Map<String, String> currentStates(List<DeviceSnapshot> snapshots) {
        Map<String, String> current = new HashMap<>();
        if (snapshots == null) return current;
        for (DeviceSnapshot snapshot : snapshots) {
            if (snapshot == null || snapshot.room() == null || snapshot.device() == null || snapshot.state() == null) continue;
            if (MqttService.isAllowedCommand(snapshot.room(), snapshot.device(), snapshot.state())) {
                current.put(key(snapshot.room(), snapshot.device()), snapshot.state());
            }
        }
        return current;
    }

    private boolean hasExplicitDoorIntent(String utterance) {
        if (utterance == null || utterance.isBlank()) return false;
        String normalized = Normalizer.normalize(utterance, Normalizer.Form.NFC).toLowerCase(Locale.ROOT).trim();
        return EXPLICIT_DOOR_OPEN.matcher(normalized).find();
    }

    private static String key(String room, String device) {
        return room + "/" + device;
    }

    private static void addNote(List<String> notes, String note) {
        if (note == null || note.isBlank() || notes.contains(note)) return;
        if (notes.size() >= MAX_NOTES) notes.remove(notes.size() - 1);
        notes.add(note);
    }

    public record Result(List<SmartHomeAction> rawActions, SmartHomeOutput output) {}
}
