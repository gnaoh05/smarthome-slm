package com.smarthome.slm.service;

import com.smarthome.slm.dto.SmartHomeDtos.ArousalValence;
import com.smarthome.slm.dto.SmartHomeDtos.DeviceSnapshot;
import com.smarthome.slm.dto.SmartHomeDtos.SmartHomeAction;
import com.smarthome.slm.dto.SmartHomeDtos.SmartHomeInput;
import com.smarthome.slm.dto.SmartHomeDtos.SmartHomeOutput;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SuggestionActionPlannerTest {
    private final SuggestionActionPlanner planner = new SuggestionActionPlanner();
    private final SafetyGate safetyGate = new SafetyGate();

    @Test
    void noChangeSuggestionCreatesNoActions() {
        assertTrue(plan(input("phòng khách", "ở một mình"), "Giữ nguyên trạng thái hiện tại và theo dõi thêm.").isEmpty());
    }

    @Test
    void coolingTurnsAcOnWhenItIsOff() {
        SmartHomeInput input = input("phòng khách", "ở một mình",
                snap("phòng khách", "ac", "off"), snap("phòng khách", "fan", "off"), snap("phòng khách", "curtain", "on"));
        assertEquals(List.of(action("phòng khách", "ac", "on")), plan(input, "Làm mát không khí trong phòng khách."));
    }

    @Test
    void coolingUsesFreeFanAndCurtainWhenAcIsAlreadyOn() {
        SmartHomeInput input = input("phòng khách", "ở một mình",
                snap("phòng khách", "ac", "on"), snap("phòng khách", "fan", "off"), snap("phòng khách", "curtain", "on"));
        assertEquals(List.of(action("phòng khách", "fan", "on"), action("phòng khách", "curtain", "off")),
                plan(input, "Làm mát không khí trong phòng khách."));
    }

    @Test
    void coolingAlternativeChoosesOneStateAwareBranchWithoutTurningOnLight() {
        String suggestion = "Bật điều hòa hoặc đèn phòng khách để làm mát.";
        SmartHomeInput acOff = input("phòng khách", "ở một mình",
                snap("phòng khách", "ac", "off"), snap("phòng khách", "light", "off"),
                snap("phòng khách", "fan", "off"), snap("phòng khách", "curtain", "on"));
        SmartHomeInput acOn = input("phòng khách", "ở một mình",
                snap("phòng khách", "ac", "on"), snap("phòng khách", "light", "off"),
                snap("phòng khách", "fan", "off"), snap("phòng khách", "curtain", "on"));

        assertEquals(List.of(action("phòng khách", "ac", "on")), plan(acOff, suggestion));
        assertEquals(List.of(action("phòng khách", "fan", "on"), action("phòng khách", "curtain", "off")),
                plan(acOn, suggestion));

        SmartHomeInput genericAlternative = input("phòng khách", "ở một mình",
                snap("phòng khách", "fan", "off"), snap("phòng khách", "light", "off"));
        assertEquals(List.of(action("phòng khách", "fan", "on")),
                plan(genericAlternative, "Bật quạt hoặc đèn phòng khách."));
    }

    @Test
    void kitchenAndBathroomCoolingNeverCreatesAc() {
        SmartHomeInput kitchen = input("phòng bếp", "ở một mình",
                snap("phòng bếp", "fan", "off"), snap("phòng bếp", "hood", "off"));
        SmartHomeInput bathroom = input("phòng vệ sinh", "ở một mình", snap("phòng vệ sinh", "vent", "off"));
        List<SmartHomeAction> kitchenActions = plan(kitchen, "Làm mát không khí.");
        List<SmartHomeAction> bathroomActions = plan(bathroom, "Làm mát không khí.");
        assertEquals(List.of(action("phòng bếp", "fan", "on")), kitchenActions);
        assertEquals(List.of(action("phòng vệ sinh", "vent", "on")), bathroomActions);
        assertFalse(kitchenActions.stream().anyMatch(a -> a.device().equals("ac")));
        assertFalse(bathroomActions.stream().anyMatch(a -> a.device().equals("ac")));
    }

    @Test
    void explicitRoomInSuggestionOverridesCurrentLocation() {
        SmartHomeInput input = input("phòng khách", "ở một mình", snap("phòng ngủ", "light", "white"));
        assertEquals(List.of(action("phòng ngủ", "light", "night")),
                plan(input, "Chuyển đèn phòng ngủ sang đèn ngủ dịu."));
    }

    @Test
    void plannerActionsAreFilteredBySafetyGateForChildAlone() {
        SmartHomeInput input = new SmartHomeInput("21:00", "phòng bếp", "trẻ nhỏ ở một mình",
                List.of("không có thiết bị bật"), "yên tĩnh", "mở cửa nhà",
                null, List.of(snap("phòng bếp", "stove", "off"), snap("phòng vệ sinh", "heater", "off")));
        List<SmartHomeAction> planned = plan(input,
                "Bật bếp trong phòng bếp và bật bình nóng lạnh phòng vệ sinh; mở cửa nhà.");
        assertEquals(List.of(action("phòng vệ sinh", "heater", "on"), action("phòng bếp", "stove", "on")), planned);

        List<SmartHomeAction> withDoorAttempt = List.of(
                planned.get(0), planned.get(1), action("cửa nhà", "door", "open"));
        SafetyGate.Result result = safetyGate.apply(input, output(withDoorAttempt, "Bật thiết bị và mở cửa nhà."));
        assertTrue(result.output().actions().isEmpty());
        assertEquals(3, result.output().guardrailNotes().size());
    }

    @Test
    void safetyGateDowngradesElderlyBedroomLightOffToNight() {
        SmartHomeInput input = input("phòng ngủ", "người cao tuổi ở một mình", snap("phòng ngủ", "light", "white"));
        List<SmartHomeAction> planned = plan(input, "Tắt đèn phòng ngủ theo yêu cầu.");
        SafetyGate.Result result = safetyGate.apply(input, output(planned, "Tắt đèn phòng ngủ theo yêu cầu."));
        assertEquals(List.of(action("phòng ngủ", "light", "night")), result.output().actions());
        assertTrue(result.output().guardrailNotes().stream().anyMatch(note -> note.contains("hạ đèn phòng ngủ")));
    }

    @Test
    void supportedLightModesAndOtherDeviceCommandsAreMapped() {
        SmartHomeInput input = input("phòng khách", "ở một mình",
                snap("phòng khách", "light", "off"), snap("phòng khách", "media", "off"),
                snap("phòng khách", "curtain", "off"));
        assertEquals(List.of(action("phòng khách", "light", "movie"), action("phòng khách", "media", "on"),
                        action("phòng khách", "curtain", "on")),
                plan(input, "Bật đèn xem phim, bật tivi và mở rèm phòng khách."));
    }

    private List<SmartHomeAction> plan(SmartHomeInput input, String suggestion) {
        return planner.plan(input, output(List.of(), suggestion));
    }

    private SmartHomeInput input(String room, String presence, DeviceSnapshot... snapshots) {
        return new SmartHomeInput("21:00", room, presence, List.of("không có thiết bị bật"), "yên tĩnh",
                "không đổi thiết bị", null, List.of(snapshots));
    }

    private SmartHomeOutput output(List<SmartHomeAction> actions, String suggestion) {
        return new SmartHomeOutput("binh_thuong", "dieu_khien_truc_tiep",
                new ArousalValence("trung bình", "trung tính"), "Lý do kiểm tra planner.", suggestion, actions, List.of());
    }

    private DeviceSnapshot snap(String room, String device, String state) {
        return new DeviceSnapshot(room, device, state);
    }

    private SmartHomeAction action(String room, String device, String state) {
        return new SmartHomeAction(room, device, state);
    }
}
