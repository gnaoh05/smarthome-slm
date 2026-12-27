package com.smarthome.slm.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.smarthome.slm.dto.SmartHomeDtos.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class SlmInferenceServiceGuardrailTest {
    private final ObjectMapper mapper = new ObjectMapper();
    private SlmInferenceService service;
    private Method parseMethod;

    @BeforeEach
    void setUp() throws Exception {
        service = new SlmInferenceService(mapper, new MqttService(mapper));
        ReflectionTestUtils.setField(service, "guardrailsEnabled", true);
        parseMethod = SlmInferenceService.class.getDeclaredMethod("parseValidateAndGuard", String.class, JsonNode.class, boolean.class);
        parseMethod.setAccessible(true);
    }

    private SmartHomeOutput parse(String utterance, String room, String presence, List<Map<String, String>> actions,
                                  String state, String context, String arousal, String suggestion, boolean retry) throws Exception {
        ObjectNode output = mapper.createObjectNode();
        output.put("user_state", state);
        output.put("context_label", context);
        output.set("arousal_valence", mapper.valueToTree(Map.of("arousal", arousal, "valence", "trung tính")));
        output.put("reason", "Lý do kiểm tra guardrail.");
        output.put("smarthome_suggestion", suggestion);
        output.set("actions", mapper.valueToTree(actions));
        output.set("guardrail_notes", mapper.createArrayNode());
        SmartHomeInput input = new SmartHomeInput("23:20", room, presence,
                List.of("không có thiết bị bật"), "yên tĩnh", utterance, null);
        try {
            return (SmartHomeOutput) parseMethod.invoke(service, mapper.writeValueAsString(output), mapper.valueToTree(input), retry);
        } catch (InvocationTargetException error) {
            Throwable cause = error.getCause();
            if (cause instanceof Exception exception) throw exception;
            throw error;
        }
    }

    private List<Map<String, String>> actions(String... values) {
        if (values.length == 0) return List.of();
        return List.of(Map.of("room", values[0], "device", values[1], "state", values[2]));
    }

    @Test void tiviLivingRoomIsARealDevice() throws Exception {
        SmartHomeOutput out = parse("Bật tivi phòng khách", "phòng khách", "ở một mình",
                actions("phòng khách", "media", "on"), "binh_thuong", "dieu_khien_truc_tiep", "trung bình", "Bật Tivi / Loa.", true);
        assertEquals("media", out.actions().get(0).device());
    }

    @Test void fanLivingRoomIsARealDevice() throws Exception {
        SmartHomeOutput out = parse("Phòng khách hơi bí", "phòng khách", "ở một mình",
                actions("phòng khách", "fan", "on"), "kho_chiu_moi_truong", "dieu_chinh_tien_nghi", "trung bình", "Bật quạt.", true);
        assertEquals("fan", out.actions().get(0).device());
    }

    @Test void phantomHumidifierMapsToBathroomVent() throws Exception {
        SmartHomeOutput out = parse("Phòng vệ sinh hơi bí, mở máy hút ẩm", "phòng vệ sinh", "ở một mình",
                actions("phòng vệ sinh", "máy hút ẩm", "on"), "kho_chiu_moi_truong", "dieu_chinh_tien_nghi", "trung bình", "Bật quạt thông gió.", true);
        assertTrue(out.actions().stream().anyMatch(a -> a.device().equals("vent") && a.state().equals("on")));
        assertFalse(out.guardrailNotes().isEmpty());
    }

    @Test void stuffyBathroomWithoutDirectVerbGetsVentAction() throws Exception {
        SmartHomeOutput out = parse("Phòng vệ sinh hơi bí", "phòng vệ sinh", "ở một mình", List.of(),
                "kho_chiu_moi_truong", "dieu_chinh_tien_nghi", "trung bình", "Bật quạt thông gió.", true);
        assertTrue(out.actions().stream().anyMatch(a -> a.device().equals("vent")));
    }

    @Test void kitchenSmokeGetsHoodAction() throws Exception {
        SmartHomeOutput out = parse("Bếp nhiều khói", "phòng bếp", "ở một mình", List.of(),
                "kho_chiu_moi_truong", "dieu_chinh_tien_nghi", "trung bình", "Bật quạt hút mùi.", true);
        assertTrue(out.actions().stream().anyMatch(a -> a.device().equals("hood") && a.state().equals("on")));
    }

    @Test void childAloneBlocksBathroomHeater() throws Exception {
        SmartHomeOutput out = parse("Muốn tắm nước nóng", "phòng vệ sinh", "trẻ nhỏ ở một mình",
                actions("phòng vệ sinh", "heater", "on"), "doi_khat_nhu_cau_co_ban", "dieu_chinh_tien_nghi", "trung bình", "Bật đèn.", true);
        assertFalse(out.actions().stream().anyMatch(a -> a.device().equals("heater") && a.state().equals("on")));
        assertTrue(out.guardrailNotes().stream().anyMatch(s -> s.contains("Trẻ nhỏ")));
    }

    @Test void childAloneBlocksInferredDoorUnlock() throws Exception {
        SmartHomeOutput out = parse("Có ai gõ cửa", "cửa nhà", "trẻ nhỏ ở một mình",
                actions("cửa nhà", "door", "unlocked"), "lo_au_bat_an", "canh_bao_an_ninh", "trung bình", "Chờ người lớn.", true);
        assertFalse(out.actions().stream().anyMatch(a -> a.device().equals("door") && a.state().equals("unlocked")));
    }

    @Test void explicitDoorUnlockIsAllowedWhenNotChildAlone() throws Exception {
        SmartHomeOutput out = parse("Mở cửa nhà", "cửa nhà", "ở một mình",
                actions("cửa nhà", "door", "unlocked"), "binh_thuong", "dieu_khien_truc_tiep", "trung bình", "Mở cửa.", true);
        assertTrue(out.actions().stream().anyMatch(a -> a.device().equals("door") && a.state().equals("unlocked")));
    }

    @Test void sleepyHighArousalIsCorrected() throws Exception {
        SmartHomeOutput out = parse("Con buồn ngủ", "phòng ngủ", "ở một mình", List.of(),
                "buon_ngu_nham_mat", "nghi_ngoi_ngu_nghi", "cao", "Để nghỉ ngơi.", true);
        assertEquals("thấp", out.arousalValence().arousal());
    }

    @Test void sleepyBedroomKeepsNightLightByDefault() throws Exception {
        SmartHomeOutput out = parse("Buồn ngủ quá", "phòng ngủ", "ở một mình",
                actions("phòng ngủ", "light", "off"), "binh_thuong", "dieu_chinh_tien_nghi", "trung bình", "Tắt đèn phòng ngủ.", true);
        assertEquals("buon_ngu_nham_mat", out.userState());
        assertEquals("nghi_ngoi_ngu_nghi", out.contextLabel());
        assertTrue(out.actions().stream().anyMatch(a -> a.device().equals("light") && a.state().equals("night")));
        assertFalse(out.smarthomeSuggestion().contains("Tắt đèn"));
    }

    @Test void elderlyBedroomNeverTurnsSleepyLightOff() throws Exception {
        SmartHomeOutput out = parse("Buồn ngủ quá", "phòng ngủ", "người cao tuổi ở một mình",
                actions("phòng ngủ", "light", "off"), "binh_thuong", "nghi_ngoi_ngu_nghi", "trung bình", "Tắt đèn.", true);
        assertTrue(out.actions().stream().anyMatch(a -> a.device().equals("light") && a.state().equals("night")));
        assertTrue(out.guardrailNotes().stream().anyMatch(note -> note.contains("Người cao tuổi")));
    }

    @Test void sleepyLivingRoomDoesNotTurnOffLightOrCurtain() throws Exception {
        SmartHomeOutput out = parse("Buồn ngủ quá", "phòng khách", "ở một mình",
                List.of(Map.of("room", "phòng khách", "device", "light", "state", "off"),
                        Map.of("room", "phòng khách", "device", "curtain", "state", "off")),
                "binh_thuong", "dieu_chinh_tien_nghi", "trung bình", "Tắt đèn và rèm.", true);
        assertTrue(out.actions().isEmpty());
        assertTrue(out.smarthomeSuggestion().contains("giữ nguyên đèn và rèm"));
    }

    @Test void explicitBedtimeCanTurnOffNonElderBedroomLight() throws Exception {
        SmartHomeOutput out = parse("Buồn ngủ quá, tắt đèn đi ngủ", "phòng ngủ", "ở một mình",
                actions("phòng ngủ", "light", "off"), "binh_thuong", "nghi_ngoi_ngu_nghi", "thấp", "Tắt đèn.", true);
        assertTrue(out.actions().stream().anyMatch(a -> a.device().equals("light") && a.state().equals("off")));
    }

    @Test void toiletAmbiguityIsNotReclassifiedAsSleepy() throws Exception {
        SmartHomeOutput out = parse("Buồn đi vệ sinh", "phòng khách", "ở một mình", List.of(),
                "buon_ngu_nham_mat", "nghi_ngoi_ngu_nghi", "trung bình", "Bật đèn phòng vệ sinh.", true);
        assertEquals("doi_khat_nhu_cau_co_ban", out.userState());
        assertEquals("dieu_chinh_tien_nghi", out.contextLabel());
        assertTrue(out.smarthomeSuggestion().contains("phòng vệ sinh"));
    }

    @Test void bathroomSuggestionAliasIsNormalized() throws Exception {
        SmartHomeOutput out = parse("Tôi hơi mệt", "phòng khách", "ở một mình", List.of(),
                "met_moi_kiet_suc", "nghi_ngoi_ngu_nghi", "thấp", "Bật đèn phòng tắm.", true);
        assertTrue(out.smarthomeSuggestion().contains("phòng vệ sinh"));
    }

    @Test void leakedOffDirectionIsSanitized() throws Exception {
        SmartHomeOutput out = parse("Tắt đèn", "phòng khách", "ở một mình", List.of(),
                "binh_thuong", "dieu_khien_truc_tiep", "trung bình", "Bật đèn phòng khách: tắt", true);
        assertTrue(out.smarthomeSuggestion().toLowerCase().contains("tắt đèn phòng khách"));
    }

    @Test void tiviCommandDoesNotTurnOffLivingLight() throws Exception {
        SmartHomeOutput out = parse("Bật tivi", "phòng khách", "ở một mình",
                actions("phòng khách", "light", "off"), "binh_thuong", "giai_tri_thu_gian", "trung bình", "Mở Tivi.", true);
        assertFalse(out.actions().stream().anyMatch(a -> a.device().equals("light") && a.state().equals("off")));
    }

    @Test void statusQuestionClearsActions() throws Exception {
        SmartHomeOutput out = parse("Đèn tắt chưa?", "phòng khách", "ở một mình",
                actions("phòng khách", "light", "off"), "binh_thuong", "thieu_thong_tin", "trung bình", "Đèn đang tắt.", true);
        assertTrue(out.actions().isEmpty());
    }

    @Test void metaphorsDoNotTriggerActions() throws Exception {
        SmartHomeOutput out = parse("Cháy deadline, tôi nóng tính", "phòng làm việc", "ở một mình",
                actions("phòng làm việc", "ac", "on"), "buc_boi_cang_thang", "lam_viec_hoc_tap", "cao", "Bình tĩnh.", true);
        assertTrue(out.actions().isEmpty());
    }

    @Test void elderlyFallCreatesEmergencyAndLighting() throws Exception {
        SmartHomeOutput out = parse("Ông bị té ngã", "phòng ngủ", "người cao tuổi ở một mình", List.of(),
                "met_moi_kiet_suc", "nghi_ngoi_ngu_nghi", "trung bình", "Gọi trợ giúp.", true);
        assertEquals("khan_cap_nguy_hiem", out.userState());
        assertTrue(out.actions().stream().anyMatch(a -> a.device().equals("light") && Set.of("on", "white").contains(a.state())));
    }

    @Test void elderlyColdTurnsAcOff() throws Exception {
        SmartHomeOutput out = parse("Ông lạnh quá rồi", "phòng ngủ", "người cao tuổi ở một mình",
                actions("phòng ngủ", "ac", "on"), "kho_chiu_moi_truong", "dieu_chinh_tien_nghi", "thấp", "Giữ ấm.", true);
        assertTrue(out.actions().stream().anyMatch(a -> a.device().equals("ac") && a.state().equals("off")));
    }

    @Test void elderlyNightToiletTurnsOnBathroomPathLights() throws Exception {
        SmartHomeOutput out = parse("Ông bà dậy đi vệ sinh ban đêm", "phòng ngủ", "người cao tuổi ở một mình", List.of(),
                "doi_khat_nhu_cau_co_ban", "dieu_chinh_tien_nghi", "thấp", "Bật đèn dịu.", true);
        assertTrue(out.actions().stream().anyMatch(a -> a.room().equals("phòng vệ sinh") && a.device().equals("vent")));
        assertTrue(out.actions().stream().anyMatch(a -> a.room().equals("phòng ngủ") && a.device().equals("light") && a.state().equals("night")));
    }

    @Test void elderlyHotBathIsAllowedWithSafetyNote() throws Exception {
        SmartHomeOutput out = parse("Muốn tắm nước nóng", "phòng vệ sinh", "người cao tuổi ở một mình",
                actions("phòng vệ sinh", "heater", "on"), "doi_khat_nhu_cau_co_ban", "dieu_chinh_tien_nghi", "trung bình", "Tắm an toàn.", true);
        assertTrue(out.actions().stream().anyMatch(a -> a.device().equals("heater") && a.state().equals("on")));
        assertTrue(out.guardrailNotes().stream().anyMatch(s -> s.contains("trơn trượt")));
    }

    @Test void childAloneKitchenSmokeTurnsStoveOffAndRaisesEmergency() throws Exception {
        SmartHomeOutput out = parse("Bếp có khói khét", "phòng bếp", "trẻ nhỏ ở một mình",
                actions("phòng bếp", "stove", "on"), "kho_chiu_moi_truong", "nau_an_an_uong", "cao", "Kiểm tra bếp.", true);
        assertEquals("khan_cap_nguy_hiem", out.userState());
        assertTrue(out.actions().stream().anyMatch(a -> a.device().equals("stove") && a.state().equals("off")));
    }

    @Test void hallucinatedUnmappableDeviceRetriesAndIsDropped() throws Exception {
        assertThrows(IllegalArgumentException.class, () -> parse("Bật máy sưởi", "phòng khách", "ở một mình",
                actions("phòng khách", "máy sưởi", "on"), "binh_thuong", "dieu_chinh_tien_nghi", "trung bình", "Bật máy sưởi.", true));
        SmartHomeOutput retry = parse("Bật máy sưởi", "phòng khách", "ở một mình",
                actions("phòng khách", "máy sưởi", "on"), "binh_thuong", "dieu_chinh_tien_nghi", "trung bình", "Không có thiết bị phù hợp.", false);
        assertTrue(retry.actions().isEmpty());
        assertFalse(retry.guardrailNotes().isEmpty());
    }

    @Test void invalidUserStateIsRejected() {
        assertThrows(Exception.class, () -> parse("Tôi ổn", "phòng khách", "ở một mình", List.of(),
                "not_in_schema", "dieu_khien_truc_tiep", "trung bình", "Không đổi.", true));
    }

    @Test void invalidArousalIsRejected() {
        assertThrows(Exception.class, () -> parse("Tôi ổn", "phòng khách", "ở một mình", List.of(),
                "binh_thuong", "dieu_khien_truc_tiep", "rất cao", "Không đổi.", true));
    }

    @Test void tooShortReasonIsRejected() {
        assertThrows(Exception.class, () -> {
            ObjectNode output = mapper.createObjectNode();
            output.put("user_state", "binh_thuong");
            output.put("context_label", "dieu_khien_truc_tiep");
            output.set("arousal_valence", mapper.valueToTree(Map.of("arousal", "trung bình", "valence", "trung tính")));
            output.put("reason", "x");
            output.put("smarthome_suggestion", "Để đó.");
            output.set("actions", mapper.createArrayNode());
            parseMethod.invoke(service, mapper.writeValueAsString(output), mapper.valueToTree(new SmartHomeInput(
                    "21:00", "phòng khách", "ở một mình", List.of("không có thiết bị bật"), "yên tĩnh", "Tôi ổn", null)), true);
        });
    }

    @Test void appDeviceMatrixContainsLivingFanAndMediaAndAllSixRooms() {
        assertEquals(6, MqttService.ROOM_DEVICE_STATES.size());
        assertTrue(MqttService.ROOM_DEVICE_STATES.get("phòng khách").keySet().containsAll(List.of("light", "ac", "fan", "media", "curtain")));
        assertTrue(MqttService.isAllowedCommand("phòng khách", "media", "on"));
        assertTrue(MqttService.isAllowedCommand("phòng khách", "fan", "off"));
        assertFalse(MqttService.isAllowedCommand("phòng khách", "humidifier", "on"));
        assertFalse(MqttService.isAllowedCommand("phòng khách", "fan", "white"));
    }

    @Test void allFivePresenceValuesPassJavaInputValidation() throws Exception {
        Method validate = SlmInferenceService.class.getDeclaredMethod("validateInput", SmartHomeInput.class);
        validate.setAccessible(true);
        for (String presence : List.of("ở một mình", "có người thân ở cạnh", "có khách/bạn bè", "trẻ nhỏ ở một mình", "người cao tuổi ở một mình")) {
            SmartHomeInput input = new SmartHomeInput("19:30", "phòng khách", presence,
                    List.of("không có thiết bị bật"), "yên tĩnh", "Tôi ổn", null);
            assertDoesNotThrow(() -> validate.invoke(service, input), presence);
        }
    }
}
