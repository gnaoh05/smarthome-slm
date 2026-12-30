package com.smarthome.slm.service;

import com.smarthome.slm.dto.SmartHomeDtos.DeviceSnapshot;
import com.smarthome.slm.dto.SmartHomeDtos.SmartHomeAction;
import com.smarthome.slm.dto.SmartHomeDtos.SmartHomeInput;
import com.smarthome.slm.dto.SmartHomeDtos.SmartHomeOutput;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SuggestionActionPlannerRegressionTest {
    private static final String LIVING = "phòng khách";
    private static final String BED = "phòng ngủ";
    private static final String KITCHEN = "phòng bếp";
    private static final String BATH = "phòng vệ sinh";
    private static final String ENTRY = "cửa nhà";

    private final SuggestionActionPlanner planner = new SuggestionActionPlanner();

    // Mocks keep these tests independent of the DTO constructor signatures.
    private List<SmartHomeAction> plan(String suggestion, String location, String... states) {
        List<DeviceSnapshot> snapshots = new ArrayList<>();
        for (String state : states) {
            String[] parts = state.split("\\|");
            DeviceSnapshot snapshot = mock(DeviceSnapshot.class);
            when(snapshot.room()).thenReturn(parts[0]);
            when(snapshot.device()).thenReturn(parts[1]);
            when(snapshot.state()).thenReturn(parts[2]);
            snapshots.add(snapshot);
        }
        SmartHomeInput input = mock(SmartHomeInput.class);
        when(input.location()).thenReturn(location);
        when(input.deviceStates()).thenReturn(snapshots);
        SmartHomeOutput output = mock(SmartHomeOutput.class);
        when(output.smarthomeSuggestion()).thenReturn(suggestion);
        when(output.reason()).thenReturn("");
        when(output.contextLabel()).thenReturn("");
        return planner.plan(input, output);
    }

    private static void assertActions(List<SmartHomeAction> actual, SmartHomeAction... expected) {
        assertEquals(expected.length, actual.size(), actual.toString());
        assertTrue(actual.containsAll(List.of(expected)), actual.toString());
    }

    private static SmartHomeAction action(String room, String device, String state) {
        return new SmartHomeAction(room, device, state);
    }

    @Test
    void possessiveCuaIsNotADoor() {
        assertEquals(List.of(action(LIVING, "curtain", "on")), plan("Mở rèm của phòng khách", LIVING,
                "phòng khách|curtain|off", "cửa nhà|door|locked"));
    }

    @Test
    void windowIsNotTheDoor() {
        assertFalse(plan("Đóng cửa sổ phòng ngủ", BED, "cửa nhà|door|open")
                .contains(action(ENTRY, "door", "locked")));
    }

    @Test
    void negatedMovieModeDoesNothing() {
        assertEquals(List.of(), plan("Đừng bật chế độ xem phim", LIVING, "phòng khách|light|white",
                "phòng khách|media|off", "phòng khách|curtain|on"));
    }

    @Test
    void turningLightOffForMovieKeepsScene() {
        List<SmartHomeAction> actions = plan("Tắt đèn để xem phim", LIVING, "phòng khách|light|white",
                "phòng khách|media|off", "phòng khách|curtain|on");
        assertEquals(3, actions.size());
        assertTrue(actions.containsAll(List.of(action(LIVING, "light", "movie"),
                action(LIVING, "media", "on"), action(LIVING, "curtain", "off"))));
    }

    @Test
    void negationAfterLightName() {
        assertEquals(List.of(), plan("Đèn phòng ngủ đừng chuyển sang sáng trắng", BED, "phòng ngủ|light|warm"));
    }

    @Test
    void transitionToOff() {
        assertEquals(List.of(action(LIVING, "light", "off")),
                plan("Chuyển đèn phòng khách từ sáng trắng sang tắt", LIVING, "phòng khách|light|white"));
    }

    @Test
    void openDoorDescriptionIsNotACommand() {
        assertFalse(plan("Lưu ý: cửa chính đang mở, hãy kiểm tra.", LIVING, "cửa nhà|door|locked")
                .contains(action(ENTRY, "door", "open")));
    }

    @Test
    void unlockedDoorDescriptionIsNotACommand() {
        assertFalse(plan("Kiểm tra cửa ra vào chưa khóa.", LIVING, "cửa nhà|door|locked")
                .contains(action(ENTRY, "door", "unlocked")));
    }

    @Test
    void notYetOffIsNotOff() {
        assertFalse(plan("Đèn phòng khách chưa tắt.", LIVING, "phòng khách|light|white")
                .contains(action(LIVING, "light", "off")));
    }

    @Test
    void alternativeWithCoolingPicksOneBranch() {
        assertEquals(List.of(action(ENTRY, "door", "locked")),
                plan("Đóng cửa chính hoặc bật quạt phòng khách để làm mát", LIVING,
                        "cửa nhà|door|open", "phòng khách|ac|off", "phòng khách|fan|off"));
    }

    @Test
    void laterNegationKeepsEarlierVerb() {
        assertEquals(List.of(action(LIVING, "light", "off")),
                plan("Đèn phòng khách tắt không nên bật", LIVING, "phòng khách|light|white"));
    }

    @Test
    void roomAfterComma() {
        assertEquals(List.of(action(BATH, "light", "on")), plan("Bật đèn, phòng vệ sinh.", LIVING,
                "phòng khách|light|off", "phòng vệ sinh|light|off"));
    }

    @Test
    void roomBeforeComma() {
        assertEquals(List.of(action(BATH, "light", "on")), plan("Phòng vệ sinh, bật đèn.", LIVING,
                "phòng khách|light|off", "phòng vệ sinh|light|off"));
    }

    @Test
    void roomBeforeCommaAppliesAcrossVa() {
        List<SmartHomeAction> actions = plan("Phòng bếp, bật đèn và tắt quạt.", LIVING,
                "phòng bếp|light|off", "phòng bếp|fan|on");
        assertEquals(2, actions.size());
        assertTrue(actions.containsAll(List.of(action(KITCHEN, "light", "on"), action(KITCHEN, "fan", "off"))));
    }

    @Test
    void possessiveBeforeKitchenIsNotTheDoor() {
        assertEquals(List.of(action(KITCHEN, "light", "on")),
                plan("Bật đèn của nhà bếp", LIVING, "phòng bếp|light|off", "cửa nhà|light|off"));
    }

    @Test
    void turnOffWinsOverColourName() {
        assertEquals(List.of(action(LIVING, "light", "off")),
                plan("Tắt đèn vàng ấm", LIVING, "phòng khách|light|warm"));
    }

    @Test
    void noColourChangeDoesNotCancelOff() {
        assertEquals(List.of(action(LIVING, "light", "off")),
                plan("Tắt đèn phòng khách không đổi màu", LIVING, "phòng khách|light|white"));
    }

    @Test
    void unwantedMovieDoesNothing() {
        assertEquals(List.of(),
                plan("Không muốn xem phim", LIVING, "phòng khách|light|white", "phòng khách|media|off", "phòng khách|curtain|on"));
    }

    @Test
    void lightAlreadyOnDescriptionDoesNothing() {
        assertEquals(List.of(),
                plan("Đèn phòng khách đang bật sáng trắng", LIVING, "phòng khách|light|warm"));
    }

    @Test
    void transitionFromNightToWhite() {
        assertEquals(List.of(action(BED, "light", "white")),
                plan("Chuyển đèn phòng ngủ từ đèn ngủ dịu sang trắng", BED, "phòng ngủ|light|night"));
    }

    @Test
    void keepLightButCloseCurtain() {
        assertEquals(List.of(action(LIVING, "curtain", "off")),
                plan("Giữ nguyên đèn, kéo rèm lại", LIVING, "phòng khách|light|white", "phòng khách|curtain|on"));
    }

    @Test
    void commaRoomWins() {
        assertActions(plan("Tắt đèn, phòng khách", "phòng ngủ", "phòng ngủ|light|white", "phòng khách|light|white"), action("phòng khách", "light", "off"));
    }

    @Test
    void userLocationClauseIsIgnored() {
        assertActions(plan("Đang ở phòng ngủ, tắt đèn, phòng khách", "phòng ngủ", "phòng ngủ|light|white", "phòng khách|light|white"), action("phòng khách", "light", "off"));
    }

    @Test
    void semicolonAndPeriodSeparateTheRoom() {
        assertActions(plan("Tắt đèn; phòng khách", "phòng ngủ", "phòng ngủ|light|white", "phòng khách|light|white"), action("phòng khách", "light", "off"));
        assertActions(plan("Tắt đèn. Phòng khách", "phòng ngủ", "phòng ngủ|light|white", "phòng khách|light|white"), action("phòng khách", "light", "off"));
    }

    @Test
    void switchingToARoomNamesTheTarget() {
        assertActions(plan("Tắt đèn, chuyển sang phòng khách", "phòng ngủ", "phòng ngủ|light|white", "phòng khách|light|white"), action("phòng khách", "light", "off"));
    }

    @Test
    void parenthesizedLocationNoteIsIgnored() {
        assertActions(plan("Tắt đèn, phòng khách (vị trí hiện tại: phòng ngủ)", "phòng ngủ", "phòng ngủ|light|white", "phòng khách|light|white"), action("phòng khách", "light", "off"));
    }

    @Test
    void floorNumberIsNotAVerb() {
        assertActions(plan("Tắt đèn, phòng khách tầng 2", "phòng ngủ", "phòng ngủ|light|white", "phòng khách|light|white"), action("phòng khách", "light", "off"));
    }

    @Test
    void entranceNameAfterCommaIsARoom() {
        assertActions(plan("Tắt đèn, cửa nhà", "phòng ngủ", "phòng ngủ|light|white", "cửa nhà|light|on"), action("cửa nhà", "light", "off"));
    }

    @Test
    void twoRoomsAfterComma() {
        assertActions(plan("Tắt đèn, phòng khách và phòng bếp", "phòng ngủ", "phòng ngủ|light|white", "phòng khách|light|white", "phòng bếp|light|on"), action("phòng khách", "light", "off"), action("phòng bếp", "light", "off"));
    }

    @Test
    void coolingUsesNeighbourRoom() {
        assertActions(plan("Làm mát, phòng khách", "phòng ngủ", "phòng ngủ|ac|off", "phòng khách|ac|off"), action("phòng khách", "ac", "on"));
    }

    @Test
    void allLightsIsNotOff() {
        assertActions(plan("Bật tất cả đèn", "phòng khách", "phòng khách|light|off"), action("phòng khách", "light", "white"));
    }

    @Test
    void automaticIsNotClose() {
        assertActions(plan("Mở rèm tự động", "phòng khách", "phòng khách|curtain|off"), action("phòng khách", "curtain", "on"));
    }

    @Test
    void pluralMarkerDoesNotSplit() {
        assertActions(plan("Tắt những đèn phòng khách", "phòng khách", "phòng khách|light|white"), action("phòng khách", "light", "off"));
    }

    @Test
    void glareIsNotASpeaker() {
        assertActions(plan("Tắt đèn vì ánh sáng quá lóa", "phòng khách", "phòng khách|light|white", "phòng khách|media|on"), action("phòng khách", "light", "off"));
    }

    @Test
    void arrivingIsNotALight() {
        assertActions(plan("Khi về đến phòng khách, bật quạt", "phòng khách", "phòng khách|light|off", "phòng khách|fan|off"), action("phòng khách", "fan", "on"));
    }

    @Test
    void innerRoomDoorIsNotFrontDoor() {
        assertActions(plan("Bật đèn cửa nhà vệ sinh", "phòng khách", "phòng vệ sinh|light|off", "cửa nhà|light|off"), action("phòng vệ sinh", "light", "on"));
        assertActions(plan("Đóng cửa nhà bếp", "phòng khách", "cửa nhà|door|open"));
    }

    @Test
    void negationWithFillerWords() {
        assertActions(plan("Không muốn bật đèn phòng khách", "phòng khách", "phòng khách|light|off"));
        assertActions(plan("Không được mở cửa chính", "phòng khách", "cửa nhà|door|locked"));
        assertActions(plan("Chưa cần bật điều hòa", "phòng khách", "phòng khách|ac|off"));
    }

    @Test
    void commandAfterStateDescription() {
        assertActions(plan("Đèn đang bật thì tắt đi", "phòng khách", "phòng khách|light|white"), action("phòng khách", "light", "off"));
        assertActions(plan("Đèn phòng khách đang bật sáng trắng", "phòng khách", "phòng khách|light|warm"));
    }

    @Test
    void colourChangeNegation() {
        assertActions(plan("Tắt đèn phòng khách không đổi sang trắng", "phòng khách", "phòng khách|light|warm"), action("phòng khách", "light", "off"));
        assertActions(plan("Đổi đèn sang không sáng trắng", "phòng khách", "phòng khách|light|warm"));
    }

    @Test
    void barePullSplitsClauses() {
        assertActions(plan("Bật đèn và kéo rèm phòng ngủ lại", "phòng khách", "phòng khách|light|off", "phòng ngủ|curtain|on"), action("phòng khách", "light", "white"), action("phòng ngủ", "curtain", "off"));
    }

    @Test
    void movieSceneStillWins() {
        assertActions(plan("Tắt đèn để xem phim", "phòng khách", "phòng khách|light|white", "phòng khách|media|off", "phòng khách|curtain|on"), action("phòng khách", "light", "movie"), action("phòng khách", "media", "on"), action("phòng khách", "curtain", "off"));
    }

    @Test
    void roomsJoinedWithoutComma() {
        assertActions(plan("Tắt đèn phòng khách và phòng bếp", "phòng ngủ", "phòng ngủ|light|white", "phòng khách|light|white", "phòng bếp|light|on"), action("phòng khách", "light", "off"), action("phòng bếp", "light", "off"));
    }

    @Test
    void keptDeviceList() {
        assertActions(plan("Đi ngủ, giữ nguyên quạt và đèn", "phòng khách", "phòng khách|light|white", "phòng khách|fan|on"));
    }

    @Test
    void moreHomophones() {
        assertActions(plan("Mô tả: đèn phòng khách", "phòng khách", "phòng khách|light|off"));
        assertActions(plan("Hái quất, giữ nguyên", "phòng khách", "phòng khách|fan|off"));
        assertActions(plan("Theo dõi thêm, cảm biến chuyển động", "phòng khách", "phòng khách|curtain|on"));
    }

    @Test
    void decorationIsNotWhite() {
        assertActions(plan("Chuyển đèn sang trang trí", "phòng khách", "phòng khách|light|warm"));
    }

    @Test
    void unaccentedInputStillWorks() {
        assertActions(plan("tat den, phong khach", "phòng ngủ", "phòng ngủ|light|white", "phòng khách|light|white"), action("phòng khách", "light", "off"));
        assertActions(plan("tat den sanh", "phòng ngủ", "cửa nhà|light|on"), action("cửa nhà", "light", "off"));
        assertActions(plan("chuyen den tu sang trang sang tat", "phòng ngủ", "phòng ngủ|light|white"), action("phòng ngủ", "light", "off"));
    }

    @Test
    void switchAllIsStillACommand() {
        assertActions(plan("Chuyển tất cả đèn phòng khách sang sáng trắng, không cần điều chỉnh", "phòng khách", "phòng khách|light|warm"), action("phòng khách", "light", "white"));
        assertActions(plan("Chuyển những đèn phòng khách sang vàng ấm, không thay đổi thiết bị khác", "phòng khách", "phòng khách|light|white"), action("phòng khách", "light", "warm"));
    }

    @Test
    void stateDescriptionDoesNotStealVerb() {
        assertActions(plan("Đèn phòng khách đang tắt nên bật quạt", "phòng khách", "phòng khách|light|off", "phòng khách|fan|off"), action("phòng khách", "fan", "on"));
        assertActions(plan("Quạt đang bật nên tắt đèn phòng khách", "phòng khách", "phòng khách|fan|on", "phòng khách|light|white"), action("phòng khách", "light", "off"));
    }

    @Test
    void unaccentedTransitionToWhite() {
        assertActions(plan("chuyen tu den ngu diu sang trang", "phòng khách", "phòng khách|light|night"), action("phòng khách", "light", "white"));
        assertActions(plan("chuyen tu den ngu diu sang trang 26°C", "phòng khách", "phòng khách|light|night"), action("phòng khách", "light", "white"));
    }

    @Test
    void negatedTargetNeverFallsBackToSource() {
        assertActions(plan("Chuyển đèn từ đèn ngủ dịu sang không sáng trắng", "phòng khách", "phòng khách|light|warm"));
    }

    @Test
    void shortLocationNoteIsIgnored() {
        assertActions(plan("Tắt đèn, phòng khách (ở phòng ngủ)", "phòng ngủ", "phòng ngủ|light|white", "phòng khách|light|white"), action("phòng khách", "light", "off"));
        assertActions(plan("Tắt đèn (ở phòng ngủ), phòng khách", "phòng ngủ", "phòng ngủ|light|white", "phòng khách|light|white"), action("phòng khách", "light", "off"));
    }

    @Test
    void mainDoorCurtainIsACurtain() {
        assertActions(plan("Đóng rèm cửa chính phòng khách", "phòng ngủ", "phòng khách|curtain|on"), action("phòng khách", "curtain", "off"));
    }

    @Test
    void stateInRoomClauseDoesNotReject() {
        assertActions(plan("Tắt đèn, cửa nhà đang mở", "phòng ngủ", "phòng ngủ|light|white", "cửa nhà|light|on", "cửa nhà|door|open"), action("cửa nhà", "light", "off"));
        assertActions(plan("Tắt đèn, phòng khách đang bật", "phòng ngủ", "phòng ngủ|light|white", "phòng khách|light|white"), action("phòng khách", "light", "off"));
    }

    @Test
    void avoidedRoomIsNotATarget() {
        assertActions(plan("Tắt đèn, tránh phòng khách", "phòng ngủ", "phòng ngủ|light|white", "phòng khách|light|white"), action("phòng ngủ", "light", "off"));
    }

    @Test
    void roomAfterTwoCommands() {
        assertActions(plan("Tắt đèn phòng ngủ và bật quạt, phòng khách", "phòng bếp", "phòng bếp|fan|off", "phòng khách|fan|off", "phòng ngủ|light|white"), action("phòng ngủ", "light", "off"), action("phòng khách", "fan", "on"));
    }

    @Test
    void verbAfterSecondDevice() {
        assertActions(plan("Tắt đèn phòng khách sau đó đèn phòng ngủ bật lên", "phòng khách", "phòng khách|light|white", "phòng ngủ|light|off"), action("phòng khách", "light", "off"), action("phòng ngủ", "light", "white"));
        assertActions(plan("Bật đèn phòng khách và quạt phòng ngủ tắt đi", "phòng khách", "phòng khách|light|off", "phòng ngủ|fan|on"), action("phòng khách", "light", "white"), action("phòng ngủ", "fan", "off"));
    }

    @Test
    void sharedVerbIsNotSplitByPurpose() {
        assertActions(plan("Tắt đèn và quạt để mở rèm", "phòng khách", "phòng khách|light|white", "phòng khách|fan|on", "phòng khách|curtain|off"), action("phòng khách", "light", "off"), action("phòng khách", "fan", "off"), action("phòng khách", "curtain", "on"));
    }

    @Test
    void keptAndImpossibleDoNothing() {
        assertActions(plan("Giữ nguyên đèn bàn ăn ấm và quạt", "phòng khách", "phòng khách|light|white", "phòng khách|fan|on"));
        assertActions(plan("Không thể bật đèn phòng khách", "phòng khách", "phòng khách|light|off"));
    }

    @Test
    void spotlightIsNotFalling() {
        assertActions(plan("Đèn rọi phòng khách bật", "phòng khách", "phòng khách|light|off"), action("phòng khách", "light", "white"));
    }

    @Test
    void unaccentedTransitionStopsAtTheFirstTarget() {
        assertActions(plan("chuyen den tu den ngu diu sang trang thay vi sang vang am", "phòng khách", "phòng khách|light|night"), action("phòng khách", "light", "white"));
        assertActions(plan("chuyen den tu vang am sang trang de doc sach sang hon", "phòng khách", "phòng khách|light|warm"), action("phòng khách", "light", "white"));
    }

    @Test
    void hallLightWithTrailingVerb() {
        assertActions(plan("Bật đèn phòng khách và đèn sảnh tắt đi", "phòng khách", "phòng khách|light|off", "cửa nhà|light|on"), action("phòng khách", "light", "white"), action("cửa nhà", "light", "off"));
    }

    @Test
    void porchLightWithTrailingVerb() {
        assertActions(plan("Bật đèn phòng khách và đèn hiên tắt đi", "phòng khách", "phòng khách|light|off", "cửa nhà|light|on"), action("phòng khách", "light", "white"), action("cửa nhà", "light", "off"));
    }

    @Test
    void locationWordBeforeRoom() {
        assertActions(plan("Bật đèn phòng khách và quạt ở phòng ngủ tắt đi", "phòng khách", "phòng khách|light|off", "phòng ngủ|fan|on"), action("phòng khách", "light", "white"), action("phòng ngủ", "fan", "off"));
    }

    @Test
    void floorNumberAfterRoom() {
        assertActions(plan("Bật đèn phòng khách và đèn phòng ngủ tầng 2 tắt đi", "phòng khách", "phòng khách|light|off", "phòng ngủ|light|white"), action("phòng khách", "light", "white"), action("phòng ngủ", "light", "off"));
    }

    // The bathroom has a vent, not a fan.
    @Test
    void overlappingEntranceAndBathroomNames() {
        assertActions(plan("Bật đèn phòng khách và quạt thông gió cửa nhà vệ sinh tắt đi", "phòng khách", "phòng khách|light|off", "phòng vệ sinh|vent|on"),
                action("phòng khách", "light", "white"), action("phòng vệ sinh", "vent", "off"));
    }

    @Test
    void motionIsNotATrailingVerb() {
        assertActions(plan("Bat den phong khach va quat chuyen dong", "phòng khách", "phòng khách|light|off", "phòng khách|fan|off"), action("phòng khách", "light", "white"), action("phòng khách", "fan", "on"));
    }

    @Test
    void alternateGlareSpelling() {
        assertActions(plan("Tắt đèn vì ánh sáng quá loá", "phòng khách", "phòng khách|light|white", "phòng khách|media|on"), action("phòng khách", "light", "off"));
    }

    @Test
    void entranceCurtainBelongsToTheNamedRoom() {
        assertActions(plan("Đóng rèm cửa sảnh phòng khách", "phòng khách", "phòng khách|curtain|on"), action("phòng khách", "curtain", "off"));
    }

    @Test
    void sourceColourIsNotTheTransition() {
        assertActions(plan("chuyen den phong khach sang trang sang tat", "phòng khách", "phòng khách|light|white"), action("phòng khách", "light", "off"));
    }

    @Test
    void overlappingNamesWithABathroomLight() {
        assertActions(plan("Bật đèn phòng khách và đèn cửa nhà vệ sinh tắt đi", "phòng khách", "phòng khách|light|off", "phòng vệ sinh|light|on"), action("phòng khách", "light", "white"), action("phòng vệ sinh", "light", "off"));
    }

    @Test
    void unaccentedFloorNumberIsNotAVerb() {
        assertActions(plan("Bat den phong khach va quat phong ngu tang 2", "phòng khách", "phòng khách|light|off", "phòng ngủ|fan|off"), action("phòng khách", "light", "white"), action("phòng ngủ", "fan", "on"));
    }

    @Test
    void frontHallCurtainBelongsToTheNamedRoom() {
        assertActions(plan("Đóng rèm cửa tiền sảnh phòng khách", "phòng khách", "phòng khách|curtain|on"), action("phòng khách", "curtain", "off"));
    }

    @Test
    void verbBeforeAnotherDeviceIsNotStolen() {
        assertActions(plan("Bật đèn phòng khách và quạt phòng ngủ tắt điều hòa", "phòng khách", "phòng khách|light|off", "phòng ngủ|fan|off", "phòng ngủ|ac|on"), action("phòng khách", "light", "white"), action("phòng ngủ", "fan", "on"), action("phòng ngủ", "ac", "off"));
    }

    @Test
    void doorVerbIsNotStolen() {
        assertActions(plan("Tắt đèn phòng khách và quạt phòng ngủ khóa cửa", "phòng khách", "phòng khách|light|white", "phòng ngủ|fan|on", "cửa nhà|door|open"), action("phòng khách", "light", "off"), action("phòng ngủ", "fan", "off"), action("cửa nhà", "door", "locked"));
    }

    @Test
    void motionSensorBeforeLight() {
        assertActions(plan("Tắt cảm biến chuyển động đèn phòng khách", "phòng khách", "phòng khách|light|white"), action("phòng khách", "light", "off"));
    }

    @Test
    void motionSensorBetweenDevices() {
        assertActions(plan("Tắt đèn phòng khách và cảm biến chuyển động quạt", "phòng khách", "phòng khách|light|white", "phòng khách|fan|on"), action("phòng khách", "light", "off"), action("phòng khách", "fan", "off"));
    }

    @Test
    void contrastedCommandIsNotExecuted() {
        assertActions(plan("Bật đèn phòng khách thay vì tắt đèn phòng ngủ", "phòng khách", "phòng khách|light|off", "phòng ngủ|light|white"), action("phòng khách", "light", "white"));
    }

    // Only the bedroom has relax; the living room falls back to warm.
    @Test
    void unaccentedTransitionToRelax() {
        assertActions(plan("chuyen den tu sang trang sang thu gian", "phòng ngủ", "phòng ngủ|light|off"),
                action("phòng ngủ", "light", "relax"));
        assertActions(plan("chuyen den tu sang trang sang thu gian", "phòng khách", "phòng khách|light|off"),
                action("phòng khách", "light", "warm"));
    }

    @Test
    void mainDoorHallCurtain() {
        assertActions(plan("Đóng rèm cửa chính sảnh phòng khách", "phòng khách", "phòng khách|curtain|on"), action("phòng khách", "curtain", "off"));
    }

    @Test
    void adviceWithHonLaIsStillExecuted() {
        assertActions(plan("Tốt hơn là tắt đèn phòng khách", "phòng khách", "phòng khách|light|white"), action("phòng khách", "light", "off"));
        assertActions(plan("An toàn hơn là khóa cửa", "phòng khách", "cửa nhà|door|open"), action("cửa nhà", "door", "locked"));
    }

    @Test
    void instructionAfterContrastIsKept() {
        assertActions(plan("Thay vì bật điều hòa hãy mở quạt", "phòng khách", "phòng khách|ac|off", "phòng khách|fan|off"), action("phòng khách", "fan", "on"));
        assertActions(plan("Bật quạt hơn là bật điều hòa", "phòng khách", "phòng khách|ac|off", "phòng khách|fan|off"), action("phòng khách", "fan", "on"));
        assertActions(plan("Đóng rèm thay vì bật đèn nhưng tắt quạt phòng ngủ", "phòng khách", "phòng khách|curtain|on", "phòng khách|light|off", "phòng ngủ|fan|on"), action("phòng khách", "curtain", "off"), action("phòng ngủ", "fan", "off"));
        assertActions(plan("Chuyển đèn từ vàng ấm sang trắng thay vì tắt", "phòng khách", "phòng khách|light|warm"), action("phòng khách", "light", "white"));
    }

    // Only the living room has warm, so it takes the second, recoloured light.
    @Test
    void lightColourAfterVerbIsNotAnotherDevice() {
        assertActions(plan("Tắt đèn phòng ngủ và đèn phòng khách bật ánh sáng vàng ấm", "phòng khách", "phòng ngủ|light|white", "phòng khách|light|white"),
                action("phòng ngủ", "light", "off"), action("phòng khách", "light", "warm"));
    }

    @Test
    void doorNameAfterVerbIsNotARoom() {
        assertActions(plan("Tắt đèn và quạt phòng ngủ khóa cửa chính", "phòng khách", "phòng khách|light|white", "phòng ngủ|fan|on", "cửa nhà|door|open"), action("phòng khách", "light", "off"), action("phòng ngủ", "fan", "off"), action("cửa nhà", "door", "locked"));
    }

    // Only the living room has warm, so it takes the second, recoloured light.
    @Test
    void warmLampAfterTransitionIsAModeNotADevice() {
        assertActions(plan("Tắt đèn phòng ngủ và đèn phòng khách chuyển sang đèn vàng ấm", "phòng khách", "phòng ngủ|light|white", "phòng khách|light|white"),
                action("phòng ngủ", "light", "off"), action("phòng khách", "light", "warm"));
    }

    @Test
    void whiteLampAfterTransitionIsAModeNotADevice() {
        assertActions(plan("Tắt đèn phòng khách và đèn phòng ngủ đổi sang đèn trắng", "phòng khách", "phòng khách|light|white", "phòng ngủ|light|warm"), action("phòng khách", "light", "off"), action("phòng ngủ", "light", "white"));
    }

    // Only the living room has warm, so it takes the second, recoloured light.
    @Test
    void secondLightKeepsItsOwnColour() {
        assertActions(plan("Bật đèn phòng ngủ và đèn phòng khách chuyển sang đèn vàng ấm", "phòng khách", "phòng ngủ|light|off", "phòng khách|light|off"),
                action("phòng ngủ", "light", "white"), action("phòng khách", "light", "warm"));
    }

    // Warm exists only in the living room, night only in the bedroom.
    @Test
    void describedLampModesAreNotDevices() {
        assertActions(plan("Tắt đèn phòng ngủ và đèn phòng khách đổi sang đèn sáng trắng", "phòng khách", "phòng ngủ|light|white", "phòng khách|light|warm"),
                action("phòng ngủ", "light", "off"), action("phòng khách", "light", "white"));
        assertActions(plan("Tắt đèn phòng ngủ và đèn phòng khách chuyển sang đèn màu vàng ấm", "phòng khách", "phòng ngủ|light|white", "phòng khách|light|white"),
                action("phòng ngủ", "light", "off"), action("phòng khách", "light", "warm"));
        assertActions(plan("Tắt đèn phòng khách và đèn phòng ngủ chuyển sang đèn chế độ đêm", "phòng khách", "phòng khách|light|white", "phòng ngủ|light|white"),
                action("phòng khách", "light", "off"), action("phòng ngủ", "light", "night"));
    }

    /** Every device in MqttService, off (door locked) unless overridden, so expected lists are exact. */
    private static String[] home(String... overrides) {
        Map<String, String> states = new LinkedHashMap<>();
        MqttService.ROOM_DEVICE_STATES.forEach((room, devices) -> devices.keySet().forEach(
                device -> states.put(room + "|" + device, device.equals("door") ? "locked" : "off")));
        for (String override : overrides) {
            String[] parts = override.split("\\|");
            assertTrue(MqttService.isAllowedCommand(parts[0], parts[1], parts[2]), override);
            states.put(parts[0] + "|" + parts[1], parts[2]);
        }
        return states.entrySet().stream().map(e -> e.getKey() + "|" + e.getValue()).toArray(String[]::new);
    }

    private static String[] busyHome() {
        return home("phòng khách|light|white", "phòng khách|fan|on", "phòng khách|ac|on", "phòng khách|media|on",
                "phòng khách|curtain|on", "phòng ngủ|light|relax", "phòng ngủ|fan|on", "phòng ngủ|ac|on",
                "phòng bếp|light|on", "phòng bếp|hood|on", "phòng làm việc|deskLight|on",
                "phòng làm việc|computer|on", "phòng vệ sinh|heater|on", "cửa nhà|light|on", "cửa nhà|door|open");
    }

    /** Everything busyHome() has switched on, without the door and the curtain, minus the skipped keys. */
    private static SmartHomeAction[] powerOffs(String... skipped) {
        List<String> keys = new ArrayList<>(List.of("phòng khách|light", "phòng khách|fan", "phòng khách|ac",
                "phòng khách|media", "phòng ngủ|light", "phòng ngủ|fan", "phòng ngủ|ac", "phòng bếp|light",
                "phòng bếp|hood", "phòng làm việc|deskLight", "phòng làm việc|computer", "phòng vệ sinh|heater",
                "cửa nhà|light"));
        keys.removeAll(List.of(skipped));
        return keys.stream().map(k -> k.split("\\|"))
                .map(k -> action(k[0], k[1], "off")).toArray(SmartHomeAction[]::new);
    }

    @Test
    void powerOffInTheHouseLeavesDoorAndCurtain() {
        assertActions(plan("Tắt hết điện trong nhà", LIVING, busyHome()), powerOffs());
    }

    @Test
    void everyLightInTheHouseIsSwitchedOff() {
        assertActions(plan("Tắt toàn bộ đèn trong nhà", LIVING, busyHome()), action(LIVING, "light", "off"),
                action(BED, "light", "off"), action(KITCHEN, "light", "off"), action(ENTRY, "light", "off"));
    }

    @Test
    void powerOffKeepsTheExcludedRoom() {
        SmartHomeAction[] expected = powerOffs("phòng ngủ|light", "phòng ngủ|fan", "phòng ngủ|ac");
        assertActions(plan("Tắt hết điện trong nhà trừ phòng ngủ", LIVING, busyHome()), expected);
        assertActions(plan("Ngoại trừ phòng ngủ, tắt hết điện trong nhà", LIVING, busyHome()), expected);
        assertActions(plan("Tắt hết điện trong nhà, phòng ngủ giữ nguyên", LIVING, busyHome()), expected);
        assertActions(plan("Tắt hết điện trong nhà nhưng đừng tắt phòng ngủ", LIVING, busyHome()), expected);
    }

    @Test
    void negatedPowerOffDoesNothing() {
        assertActions(plan("Đừng tắt hết điện trong nhà", LIVING, busyHome()));
        assertActions(plan("Không cần tắt toàn bộ đèn trong nhà", LIVING, busyHome()));
        assertActions(plan("dung tat het dien trong nha", LIVING, busyHome()));
        assertActions(plan("Giữ nguyên tất cả thiết bị trong nhà", LIVING, busyHome()));
    }

    @Test
    void commaSeparatedRoomsShareTheCommand() {
        String[] states = home("phòng khách|light|white", "phòng ngủ|light|white", "phòng bếp|light|on");
        SmartHomeAction[] expected = {action(LIVING, "light", "off"), action(BED, "light", "off"),
                action(KITCHEN, "light", "off")};
        assertActions(plan("Tắt đèn phòng khách, phòng ngủ và phòng bếp", LIVING, states), expected);
        assertActions(plan("Tắt đèn phòng khách, phòng ngủ, phòng bếp nhé", BATH, states), expected);
    }

    @Test
    void commaListStaysWithItsOwnCommand() {
        assertActions(plan("Bật quạt và tắt đèn phòng khách, phòng ngủ", KITCHEN,
                        "phòng bếp|fan|off", "phòng khách|light|white", "phòng ngủ|light|white", "phòng ngủ|fan|off"),
                action(KITCHEN, "fan", "on"), action(LIVING, "light", "off"), action(BED, "light", "off"));
    }

    @Test
    void otherWholeHousePhrases() {
        for (String suggestion : List.of("Tắt tất cả thiết bị trong nhà", "Ngắt nguồn điện toàn nhà",
                "Tắt hết các thiết bị điện ở tất cả các phòng", "Trong nhà, tắt hết điện", "Tắt hết điện",
                "tat het dien trong nha")) {
            assertActions(plan(suggestion, LIVING, busyHome()), powerOffs());
        }
    }

    @Test
    void keptDeviceSurvivesPowerOff() {
        assertActions(plan("Tắt hết điện trong nhà trừ đèn phòng ngủ", LIVING, busyHome()),
                powerOffs("phòng ngủ|light"));
        assertActions(plan("Tắt hết điện trong nhà, giữ nguyên điều hòa phòng ngủ", LIVING, busyHome()),
                powerOffs("phòng ngủ|ac"));
        assertActions(plan("Tắt hết điện trong nhà, nhưng vẫn để quạt phòng ngủ", LIVING, busyHome()),
                powerOffs("phòng ngủ|fan"));
        assertActions(plan("Tắt hết điện trong nhà, riêng phòng ngủ thì không", LIVING, busyHome()),
                powerOffs("phòng ngủ|light", "phòng ngủ|fan", "phòng ngủ|ac"));
    }

    @Test
    void commandBesidePowerOffWins() {
        assertActions(plan("Tắt hết điện trong nhà và bật đèn phòng bếp", LIVING, busyHome()),
                powerOffs("phòng bếp|light"));
    }

    @Test
    void narrowerPhrasesDoNotReachTheWholeHouse() {
        assertActions(plan("Tắt đèn trong nhà bếp", LIVING, busyHome()), action(KITCHEN, "light", "off"));
        assertActions(plan("Tắt đèn để cả nhà ngủ ngon", BED, busyHome()), action(BED, "light", "off"));
        assertActions(plan("Tắt hết thiết bị không cần thiết trong nhà", LIVING, busyHome()));
        assertActions(plan("Tắt đèn các phòng không có người", LIVING, busyHome()));
        assertActions(plan("Tắt hết điện trong nhà trừ ban công", LIVING, busyHome()));
        assertActions(plan("Tắt điện", LIVING, busyHome()));
    }
}