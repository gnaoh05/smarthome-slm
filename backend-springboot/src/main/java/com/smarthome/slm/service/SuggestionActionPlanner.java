package com.smarthome.slm.service;

import com.smarthome.slm.dto.SmartHomeDtos.DeviceSnapshot;
import com.smarthome.slm.dto.SmartHomeDtos.SmartHomeAction;
import com.smarthome.slm.dto.SmartHomeDtos.SmartHomeInput;
import com.smarthome.slm.dto.SmartHomeDtos.SmartHomeOutput;
import org.springframework.stereotype.Component;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Converts the trained five-field suggestion into allowlisted device deltas. */
@Component
public final class SuggestionActionPlanner {
    private static final Map<String, String> ROOM_NAMES = Map.of(
            "phong khach", "phòng khách",
            "phong bep", "phòng bếp",
            "phong ngu", "phòng ngủ",
            "phong lam viec", "phòng làm việc",
            "cua nha", "cửa nhà",
            "phong ve sinh", "phòng vệ sinh"
    );

    private static final List<DeviceTerm> DEVICE_TERMS = List.of(
            new DeviceTerm("light", List.of("den", "anh sang")),
            new DeviceTerm("ac", List.of("dieu hoa", "may lanh")),
            new DeviceTerm("fan", List.of("quat")),
            new DeviceTerm("media", List.of("tivi", "loa")),
            new DeviceTerm("computer", List.of("may tinh", "man hinh")),
            new DeviceTerm("curtain", List.of("rem")),
            new DeviceTerm("hood", List.of("quat hut mui", "hut mui")),
            new DeviceTerm("vent", List.of("quat thong gio", "thong gio")),
            new DeviceTerm("heater", List.of("binh nong lanh", "may nuoc nong")),
            new DeviceTerm("stove", List.of("am dun", "bep"))
    );

    public List<SmartHomeAction> plan(SmartHomeInput input, SmartHomeOutput modelOutput) {
        if (input == null || modelOutput == null || modelOutput.smarthomeSuggestion() == null) return List.of();
        String suggestion = normalize(modelOutput.smarthomeSuggestion());
        if (suggestion.isBlank() || isClearlyNoChange(suggestion)) return List.of();

        Map<String, String> current = currentStates(input.deviceStates());
        Map<String, SmartHomeAction> planned = new LinkedHashMap<>();
        List<RoomMention> rooms = findRooms(suggestion);

        // A cooling goal has its own state-aware plan. Do not also apply light-on or heating
        // alternatives from the wording; choose the available cooling path from device_states.
        if (isCoolingSuggestion(suggestion)) {
            for (String room : targetRooms(rooms, input.location())) {
                planCooling(planned, current, room);
            }
            return List.copyOf(planned.values());
        }

        for (DeviceTerm term : DEVICE_TERMS) {
            for (String alias : term.aliases()) {
                Matcher matcher = Pattern.compile("(?<![a-z])" + Pattern.quote(alias) + "(?![a-z])").matcher(suggestion);
                while (matcher.find()) {
                    if (term.device().equals("fan") && overlapsSpecialFan(suggestion, matcher.start(), matcher.end())) continue;
                    String room = roomForPosition(rooms, matcher.start(), matcher.end(), input.location());
                    String state = inferState(suggestion, matcher.start(), matcher.end(), term.device(), room);
                    if (state != null) addIfAllowed(planned, current, room, term.device(), state);
                }
            }
        }

        if (suggestion.matches("(?s).*\\bhoac\\b.*")) {
            return selectFirstActionableAlternative(suggestion, planned);
        }
        return List.copyOf(planned.values());
    }

    private List<SmartHomeAction> selectFirstActionableAlternative(
            String suggestion, Map<String, SmartHomeAction> planned) {
        if (planned.size() < 2) return List.copyOf(planned.values());
        List<AlternativeRange> alternatives = new ArrayList<>();
        Matcher matcher = Pattern.compile("\\bhoac\\b").matcher(suggestion);
        int start = 0;
        while (matcher.find()) {
            alternatives.add(new AlternativeRange(start, matcher.start()));
            start = matcher.end();
        }
        alternatives.add(new AlternativeRange(start, suggestion.length()));

        for (AlternativeRange alternative : alternatives) {
            List<SmartHomeAction> actions = planned.values().stream()
                    .filter(action -> {
                        int position = deviceMentionPosition(suggestion, action);
                        return position >= alternative.start() && position < alternative.end();
                    })
                    .toList();
            if (!actions.isEmpty()) return actions;
        }
        return List.of();
    }

    private int deviceMentionPosition(String text, SmartHomeAction action) {
        int earliest = Integer.MAX_VALUE;
        List<RoomMention> rooms = findRooms(text);
        for (DeviceTerm term : DEVICE_TERMS) {
            if (!term.device().equals(action.device())) continue;
            for (String alias : term.aliases()) {
                Matcher matcher = Pattern.compile("(?<![a-z])" + Pattern.quote(alias) + "(?![a-z])").matcher(text);
                while (matcher.find()) {
                    String room = roomForPosition(rooms, matcher.start(), matcher.end(), action.room());
                    if (!action.room().equals(room)) continue;
                    earliest = Math.min(earliest, matcher.start());
                    if (action.state().equals(inferState(text, matcher.start(), matcher.end(), action.device(), room))) {
                        return matcher.start();
                    }
                }
            }
        }
        return earliest;
    }

    private void planCooling(Map<String, SmartHomeAction> planned, Map<String, String> current, String room) {
        if (supports(room, "ac")) {
            String ac = current.get(key(room, "ac"));
            if ("off".equals(ac)) {
                addIfAllowed(planned, current, room, "ac", "on");
            } else if ("on".equals(ac)) {
                if ("off".equals(current.get(key(room, "fan")))) addIfAllowed(planned, current, room, "fan", "on");
                if ("on".equals(current.get(key(room, "curtain")))) addIfAllowed(planned, current, room, "curtain", "off");
            }
            return;
        }

        List<String> alternatives = switch (room) {
            case "phòng bếp" -> List.of("fan", "hood");
            case "phòng vệ sinh" -> List.of("vent");
            default -> List.of("fan", "hood", "vent");
        };
        for (String device : alternatives) {
            if (supports(room, device) && "off".equals(current.get(key(room, device)))) {
                addIfAllowed(planned, current, room, device, "on");
                return;
            }
        }
    }

    private String inferState(String text, int start, int end, String device, String room) {
        int from = Math.max(0, start - 38);
        int to = Math.min(text.length(), end + 48);
        String nearby = text.substring(from, to);
        String before = text.substring(from, start).trim();
        String after = text.substring(end, to).trim();

        if (device.equals("light")) {
            if (hasVerbBefore(before, "tat") || hasVerbAfter(after, "tat")) return supportedLightState(room, "off");
            if (containsAny(nearby, "den ngu diu", "che do dem", "anh sang dem")) return supportedLightState(room, "night");
            if (containsAny(nearby, "sang trang", "anh sang trang")) return supportedLightState(room, "white");
            if (containsAny(nearby, "vang am", "am ap")) return supportedLightState(room, "warm");
            if (containsAny(nearby, "xem phim", "che do phim")) return supportedLightState(room, "movie");
            if (containsAny(nearby, "thu gian", "relax")) return supportedLightState(room, "relax");
        }

        boolean turnsOff = hasVerbBefore(before, "tat", "dong") || hasVerbAfter(after, "tat", "dong");
        boolean turnsOn = hasVerbBefore(before, "bat", "mo", "kich hoat") || hasVerbAfter(after, "bat", "mo", "dang bat");
        if (device.equals("curtain")) {
            if (hasVerbBefore(before, "dong", "keo lai") || hasVerbAfter(after, "dong", "keo lai")) turnsOff = true;
            if (hasVerbBefore(before, "mo", "keo ra") || hasVerbAfter(after, "mo", "keo ra")) turnsOn = true;
        }
        if (turnsOff) return supports(room, device) ? "off" : null;
        if (!turnsOn) return null;
        if (device.equals("light")) return supportedLightState(room, "white");
        return supports(room, device) ? "on" : null;
    }

    private String supportedLightState(String room, String preferred) {
        if (MqttService.isAllowedCommand(room, "light", preferred)) return preferred;
        if (preferred.equals("relax") && MqttService.isAllowedCommand(room, "light", "warm")) return "warm";
        if (MqttService.isAllowedCommand(room, "light", "on")) return "on";
        return null;
    }

    private void addIfAllowed(Map<String, SmartHomeAction> planned, Map<String, String> current,
                              String room, String device, String state) {
        if (!MqttService.isAllowedCommand(room, device, state)) return;
        String key = key(room, device);
        if (state.equals(current.get(key))) return;
        planned.putIfAbsent(key, new SmartHomeAction(room, device, state));
    }

    private Map<String, String> currentStates(List<DeviceSnapshot> snapshots) {
        Map<String, String> states = new HashMap<>();
        if (snapshots == null) return states;
        for (DeviceSnapshot snapshot : snapshots) {
            if (snapshot != null && snapshot.room() != null && snapshot.device() != null && snapshot.state() != null
                    && MqttService.isAllowedCommand(snapshot.room(), snapshot.device(), snapshot.state())) {
                states.put(key(snapshot.room(), snapshot.device()), snapshot.state());
            }
        }
        return states;
    }

    private List<RoomMention> findRooms(String text) {
        List<RoomMention> mentions = new ArrayList<>();
        ROOM_NAMES.forEach((normalized, room) -> {
            Matcher matcher = Pattern.compile("(?<![a-z])" + Pattern.quote(normalized) + "(?![a-z])").matcher(text);
            while (matcher.find()) mentions.add(new RoomMention(matcher.start(), matcher.end(), room));
        });
        mentions.sort((a, b) -> Integer.compare(a.start(), b.start()));
        return mentions;
    }

    private String roomForPosition(List<RoomMention> rooms, int start, int end, String defaultRoom) {
        RoomMention closest = null;
        int distance = Integer.MAX_VALUE;
        for (RoomMention room : rooms) {
            int currentDistance = end < room.start() ? room.start() - end : start > room.end() ? start - room.end() : 0;
            if (currentDistance < distance && currentDistance <= 64) {
                closest = room;
                distance = currentDistance;
            }
        }
        return closest == null ? defaultRoom : closest.room();
    }

    private List<String> targetRooms(List<RoomMention> mentions, String defaultRoom) {
        if (mentions.isEmpty()) return List.of(defaultRoom);
        return mentions.stream().map(RoomMention::room).distinct().toList();
    }

    private boolean overlapsSpecialFan(String text, int start, int end) {
        int from = Math.max(0, start - 12);
        int to = Math.min(text.length(), end + 24);
        String nearby = text.substring(from, to);
        return nearby.contains("hut mui") || nearby.contains("thong gio");
    }

    private boolean isClearlyNoChange(String text) {
        boolean hasCommand = containsAny(text, "bat ", "tat ", "mo ", "dong ", "chuyen ", "doi ", "ha ", "kich hoat ");
        return !hasCommand && containsAny(text, "giu nguyen", "khong thay doi", "khong can dieu chinh",
                "khong can can thiep", "theo doi them", "tiep tuc theo doi", "giu trang thai hien tai");
    }

    private boolean isCoolingSuggestion(String text) {
        return containsAny(text, "lam mat", "mat hon", "giam nhiet", "ha nhiet", "nang nhiet dieu hoa",
                "tang nhiet do dieu hoa", "cam thay nong", "nong trong phong", "lam diu khong khi");
    }

    private boolean hasVerbBefore(String text, String... verbs) {
        String clean = text.replaceAll("[^a-z0-9 ]", " ").replaceAll("\\s+", " ").trim();
        for (String verb : verbs) if (clean.matches("(?s).*\\b" + Pattern.quote(verb) + "(?:\\s+\\w+){0,5}\\s*$")) return true;
        return false;
    }

    private boolean hasVerbAfter(String text, String... verbs) {
        for (String verb : verbs) if (text.matches("(?s)^\\s*(?:dang\\s+)?" + Pattern.quote(verb) + "(?:\\b|\\s).*")) return true;
        return false;
    }

    private boolean containsAny(String text, String... fragments) {
        for (String fragment : fragments) if (text.contains(fragment)) return true;
        return false;
    }

    private boolean supports(String room, String device) {
        return MqttService.ROOM_DEVICE_STATES.getOrDefault(room, Map.of()).containsKey(device);
    }

    private String key(String room, String device) { return room + "/" + device; }

    private String normalize(String text) {
        String decomposed = Normalizer.normalize(text, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        return decomposed.replace('đ', 'd').replace('Đ', 'D').toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").trim();
    }

    private record DeviceTerm(String device, List<String> aliases) {}
    private record RoomMention(int start, int end, String room) {}
    private record AlternativeRange(int start, int end) {}
}
