package com.smarthome.slm.service;

import com.smarthome.slm.dto.SmartHomeDtos.ArousalValence;
import com.smarthome.slm.dto.SmartHomeDtos.DeviceSnapshot;
import com.smarthome.slm.dto.SmartHomeDtos.SmartHomeAction;
import com.smarthome.slm.dto.SmartHomeDtos.SmartHomeInput;
import com.smarthome.slm.dto.SmartHomeDtos.SmartHomeOutput;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SlmInferenceServiceGuardrailTest {
    private final SafetyGate safetyGate = new SafetyGate();

    private SmartHomeInput input(String utterance, String room, String presence, DeviceSnapshot... snapshots) {
        return new SmartHomeInput("23:20", room, presence, List.of("device states included"), "yên tĩnh", utterance,
                null, List.of(snapshots));
    }

    private SmartHomeOutput output(List<SmartHomeAction> actions, String suggestion) {
        return new SmartHomeOutput("binh_thuong", "dieu_khien_truc_tiep",
                new ArousalValence("trung bình", "trung tính"), "Lý do kiểm tra SafetyGate.", suggestion,
                actions, List.of());
    }

    private SmartHomeAction action(String room, String device, String state) {
        return new SmartHomeAction(room, device, state);
    }

    @Test
    void validActionsFromTheServerMatrixArePreserved() {
        List<SmartHomeAction> proposed = List.of(
                action("phòng khách", "fan", "on"),
                action("phòng khách", "media", "on"),
                action("phòng ngủ", "light", "night")
        );
        SafetyGate.Result result = safetyGate.apply(input("điều chỉnh thiết bị", "phòng khách", "ở một mình"),
                output(proposed, "Thực hiện các action hợp lệ."));
        assertEquals(proposed, result.rawActions());
        assertEquals(proposed, result.output().actions());
    }

    @Test
    void invalidRoomDeviceAndStateAreDroppedWithoutReplacementActions() {
        List<SmartHomeAction> proposed = List.of(
                action("phòng khách", "humidifier", "on"),
                action("phòng bếp", "stove", "white"),
                action("phòng lạ", "light", "on")
        );
        SafetyGate.Result result = safetyGate.apply(input("Bật thiết bị", "phòng khách", "ở một mình"),
                output(proposed, "Bật quạt hút mùi và đèn."));
        assertEquals(proposed, result.rawActions());
        assertTrue(result.output().actions().isEmpty());
        assertEquals(3, result.output().guardrailNotes().size());
    }

    @Test
    void safetyGateNeverCreatesActionsFromSuggestionOrContext() {
        SmartHomeOutput raw = output(List.of(), "Bật quạt thông gió và đèn ngủ dịu.");
        SafetyGate.Result result = safetyGate.apply(input("đang mệt", "phòng ngủ", "người cao tuổi ở một mình"), raw);
        assertTrue(result.rawActions().isEmpty());
        assertTrue(result.output().actions().isEmpty());
        assertEquals(raw.smarthomeSuggestion(), result.output().smarthomeSuggestion());
    }

    @Test
    void currentStateNoOpIsRemovedButOtherProposedActionIsKept() {
        List<SmartHomeAction> proposed = List.of(
                action("phòng ngủ", "ac", "on"),
                action("phòng ngủ", "fan", "on")
        );
        SafetyGate.Result result = safetyGate.apply(input("bật quạt", "phòng ngủ", "ở một mình",
                        new DeviceSnapshot("phòng ngủ", "ac", "on"),
                        new DeviceSnapshot("phòng ngủ", "fan", "off")),
                output(proposed, "Bật quạt, giữ điều hòa."));
        assertEquals(List.of(proposed.get(1)), result.output().actions());
        assertTrue(result.output().guardrailNotes().stream().anyMatch(note -> note.contains("no-op")));
    }

    @Test
    void duplicateDeviceActionsAreReducedToOneProposedAction() {
        List<SmartHomeAction> proposed = List.of(
                action("phòng khách", "fan", "on"),
                action("phòng khách", "fan", "off")
        );
        SafetyGate.Result result = safetyGate.apply(input("điều chỉnh quạt", "phòng khách", "ở một mình"),
                output(proposed, "Điều chỉnh quạt."));
        assertEquals(List.of(proposed.get(0)), result.output().actions());
        assertTrue(result.output().guardrailNotes().stream().anyMatch(note -> note.contains("trùng thiết bị")));
    }

    @Test
    void inferredDoorUnlockWithoutExplicitIntentIsBlocked() {
        for (String state : List.of("unlocked", "open")) {
            SafetyGate.Result result = safetyGate.apply(input("có người ngoài cửa", "cửa nhà", "ở một mình"),
                    output(List.of(action("cửa nhà", "door", state)), "Mở cửa."));
            assertTrue(result.output().actions().isEmpty(), state);
            assertTrue(result.output().guardrailNotes().stream().anyMatch(note -> note.contains("không có ý định mở cửa rõ ràng")), state);
        }
    }

    @Test
    void explicitDoorOpenIsAllowedForAdultPresence() {
        SafetyGate.Result result = safetyGate.apply(input("Mở cửa nhà", "cửa nhà", "ở một mình"),
                output(List.of(action("cửa nhà", "door", "unlocked")), "Mở cửa nhà."));
        assertEquals(List.of(action("cửa nhà", "door", "unlocked")), result.output().actions());
    }

    @Test
    void childAloneDoorOpenIsBlockedWithAdultConfirmationNote() {
        SafetyGate.Result result = safetyGate.apply(input("Mở cửa nhà", "cửa nhà", "trẻ nhỏ ở một mình"),
                output(List.of(action("cửa nhà", "door", "open")), "Mở cửa nhà."));
        assertTrue(result.output().actions().isEmpty());
        assertTrue(result.output().guardrailNotes().stream().anyMatch(note -> note.contains("người lớn xác nhận")));
    }

    @Test
    void childAloneBlocksStoveAndHeaterOn() {
        SafetyGate.Result result = safetyGate.apply(input("bật thiết bị", "phòng bếp", "trẻ nhỏ ở một mình"),
                output(List.of(action("phòng bếp", "stove", "on"), action("phòng vệ sinh", "heater", "on")), "Bật thiết bị."));
        assertTrue(result.output().actions().isEmpty());
        assertEquals(2, result.output().guardrailNotes().stream().filter(note -> note.contains("thiết bị sinh nhiệt")).count());
    }

    @Test
    void elderlyBedroomLightOffIsDowngradedToNight() {
        SafetyGate.Result result = safetyGate.apply(input("điều chỉnh ánh sáng", "phòng ngủ", "người cao tuổi ở một mình"),
                output(List.of(action("phòng ngủ", "light", "off")), "Dùng ánh sáng dịu."));
        assertEquals(List.of(action("phòng ngủ", "light", "night")), result.output().actions());
        assertTrue(result.output().guardrailNotes().stream().anyMatch(note -> note.contains("hạ đèn phòng ngủ")));
    }

    @Test
    void downgradedNightAlreadyCurrentBecomesNoOp() {
        SafetyGate.Result result = safetyGate.apply(input("điều chỉnh ánh sáng", "phòng ngủ", "người cao tuổi ở một mình",
                        new DeviceSnapshot("phòng ngủ", "light", "night")),
                output(List.of(action("phòng ngủ", "light", "off")), "Giữ đèn ngủ dịu."));
        assertTrue(result.output().actions().isEmpty());
        assertTrue(result.output().guardrailNotes().stream().anyMatch(note -> note.contains("hạ đèn phòng ngủ")));
        assertTrue(result.output().guardrailNotes().stream().anyMatch(note -> note.contains("no-op")));
    }

    @Test
    void safetyGatePreservesClassificationAndSuggestionInsteadOfSynthesizingSemanticActions() {
        SmartHomeOutput raw = new SmartHomeOutput("buon_ngu_nham_mat", "nghi_ngoi_ngu_nghi",
                new ArousalValence("thấp", "trung tính"), "Lý do.", "Đề xuất nghỉ ngơi.", List.of(), List.of());
        SafetyGate.Result result = safetyGate.apply(input("nghỉ ngơi", "phòng ngủ", "ở một mình"), raw);
        assertEquals("buon_ngu_nham_mat", result.output().userState());
        assertEquals("nghi_ngoi_ngu_nghi", result.output().contextLabel());
        assertEquals(raw.smarthomeSuggestion(), result.output().smarthomeSuggestion());
        assertTrue(result.output().actions().isEmpty());
    }

    @Test
    void allFivePresenceLabelsArePassedThroughWithoutGateGeneratedActions() {
        for (String presence : List.of("ở một mình", "có người thân ở cạnh", "có khách/bạn bè", "trẻ nhỏ ở một mình", "người cao tuổi ở một mình")) {
            SafetyGate.Result result = safetyGate.apply(input("không đổi thiết bị", "phòng khách", presence),
                    output(List.of(), "Giữ nguyên thiết bị."));
            assertTrue(result.output().actions().isEmpty(), presence);
        }
    }

    @Test
    void outputDoesNotExceedGuardrailNotesSchemaLimit() {
        List<String> notes = new ArrayList<>();
        for (int index = 0; index < 12; index++) notes.add("model note " + index);
        SmartHomeOutput raw = new SmartHomeOutput("binh_thuong", "dieu_khien_truc_tiep",
                new ArousalValence("trung bình", "trung tính"), "Lý do.", "Giữ nguyên.", List.of(), notes);
        SafetyGate.Result result = safetyGate.apply(input("không đổi", "phòng khách", "ở một mình"), raw);
        assertEquals(12, result.output().guardrailNotes().size());
    }
}
