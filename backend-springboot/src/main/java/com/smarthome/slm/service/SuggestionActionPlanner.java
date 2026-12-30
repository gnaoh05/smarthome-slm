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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Converts the trained five-field suggestion into allowlisted device deltas. */
@Component
public final class SuggestionActionPlanner {
    private static final Map<String, String> ROOM_NAMES = Map.ofEntries(
            Map.entry("phong khach", "phòng khách"),
            Map.entry("phong bep", "phòng bếp"),
            Map.entry("nha bep", "phòng bếp"),
            Map.entry("khu bep", "phòng bếp"),
            Map.entry("khu vuc bep", "phòng bếp"),
            Map.entry("phong ngu", "phòng ngủ"),
            Map.entry("phong lam viec", "phòng làm việc"),
            Map.entry("cua nha", "cửa nhà"),
            Map.entry("cua chinh", "cửa nhà"),
            Map.entry("cua ra vao", "cửa nhà"),
            Map.entry("cua vao", "cửa nhà"),
            Map.entry("tien sanh", "cửa nhà"),
            Map.entry("loi vao", "cửa nhà"),
            Map.entry("hanh lang vao", "cửa nhà"),
            Map.entry("phong ve sinh", "phòng vệ sinh"),
            Map.entry("nha ve sinh", "phòng vệ sinh")
    );
    /*
     * Words that fold to the same letters as a command, device or conjunction. normalize() masks them in the
     * plain text, so every plain-text pattern ignores them. Unaccented input is never affected.
     */
    private static final Set<String> FALSE_HOMOPHONES = Set.of(
            "tất", "tát", "tạt",
            "mờ", "mỡ", "mỏ", "mộ", "mô", "mồ", "mố", "mổ", "mớ", "mọ",
            "động", "đông", "đồng", "dòng", "đống", "đọng",
            "bắt", "bất", "bạt", "bát",
            "đợi", "đôi", "đời", "đối", "dõi",
            "tầng", "tặng", "tảng",
            "giám", "giấm", "giâm", "giẫm", "giậm", "chuyện", "ngát", "ngất", "hà", "hả", "há", "hã", "kẹo",
            "đến", "đen", "đền",
            "lóa", "loá", "lòa", "loà", "loả", "loã", "lọa",
            "quất", "quát", "rọi", "rơi", "rối", "vá", "vả", "vạ", "những", "nhúng", "nông");
    private static final String VERBS =
            "ngat nguon|mo khoa|bo khoa|keo lai|keo ra|kich hoat|ngat|tat|dong|khoa|mo|bat|chuyen|doi|giam|ha|tang";
    private static final Pattern ACTION_VERB = Pattern.compile("\\b(" + VERBS + ")\\b");
    // A bare "kéo" counts as a verb only next to a curtain.
    private static final Pattern VERB_OR_PULL = Pattern.compile("\\b(" + VERBS + "|keo)\\b");
    private static final Pattern TRAILING_VERB = Pattern.compile(
            "\\s*(?:(?:thi|nen|cung|hay|phai|duoc|dung|khong|chua|o|tai|trong|khu|cua|tang\\s*\\d+|X+\\s*\\d+)\\s+)*(?!tang\\s*\\d)("
                    + VERBS + ")\\b");
    // Matched on the accented text; everything up to the next break names what should not happen.
    private static final Pattern CONTRAST = Pattern.compile(
            "(?<![\\p{L}])(?:thay vì|thay vi|thay cho|chứ không|chu khong|hơn là|hon la)(?![\\p{L}])");
    private static final Pattern CONTRAST_END = Pattern.compile(
            "[;!?]|(?<!\\d)[,.:]|[,.:](?!\\d)|(?<= )[-–—](?= )"
                    + "|(?<![\\p{L}])(?:hãy|thì|nên|nhưng|còn|trong khi)(?![\\p{L}])");
    private static final Pattern MARKED_COMMAND = Pattern.compile(
            "(?<![\\p{L}])(?<!đang )(?:bật|tắt|mở|đóng|khóa|khoá|ngắt|chuyển(?! động)|đổi|giảm|tăng|hạ|kéo|kích hoạt"
                    + "|bat|tat|mo|dong|khoa|ngat|chuyen(?! dong)|doi|giam|tang|ha|keo|kich hoat)(?![\\p{L}])");
    // "chuyển" is absent: "chuyển sang phòng khách" only names the target room.
    private static final Pattern DEVICE_VERB = Pattern.compile(
            "\\b(?:bat|tat|ngat|mo|dong|khoa|ha|keo|kich hoat|giam|tang|doi)\\b");
    private static final Pattern DOOR_VERB = Pattern.compile("\\b(?:dong|khoa|mo)\\b");
    private static final Pattern CONNECTOR = Pattern.compile("\\b(va|roi|sau do)\\b");
    private static final Pattern CLAUSE_BREAK = Pattern.compile(
            "[;!?]|(?<!\\d)[,.:]|[,.:](?!\\d)|(?<= )[-–—](?= )|\\bhoac\\b|\\bcon\\b|\\bnhung\\b|\\btrong khi\\b");
    private static final String ROOM_SEPARATORS = ",;.:-–—";
    private static final Pattern PARENTHESES = Pattern.compile("\\([^()]*\\)");
    private static final Pattern LOCATION_NOTE = Pattern.compile(
            "vi tri|hien tai|dang o|nguoi dung o|dia diem|phong hien tai|^\\(\\s*(?:o|tai|trong|toi o|minh o)\\b");
    private static final Pattern USER_LOCATION = Pattern.compile(
            "\\b(?:dang o|vi tri|hien tai|nguoi dung o|toi o|minh dang o)\\b");
    private static final Pattern KEEP_PHRASE = Pattern.compile("\\b(giu nguyen|de nguyen|khong doi(?! (?:mau|sang|thanh|che do|trang thai|anh sang)\\b))\\b");
    private static final Pattern NO_COMMAND = Pattern.compile(
            "\\b(?:bat|tat|ngat|mo|khoa|ha|kich hoat|keo)\\b|\\bchuyen\\b"
                    + "|(?<!hanh )(?<!hoat )(?<!chuyen )\\bdong\\b|(?<!theo )(?<!thay )\\bdoi\\b"
    );

    // Matched on the accented text so that "của" is never read as a door.
    private static final Pattern DOOR_WORD = Pattern.compile(
            "(?<![\\p{L}])cửa(?![\\p{L}])(?!\\s+(?:sổ|phòng|tủ|kính|nhà tắm|nhà vệ sinh|nhà bếp|bếp|ban công|wc|ngăn|mái)(?![\\p{L}]))");
    private static final String NEGATION = "(?:không nên|không cần|xin đừng|đừng|chớ|không|chưa|tránh|khỏi)";
    private static final Pattern NEGATION_SUFFIX = Pattern.compile("(?:^|[^\\p{L}])" + NEGATION + "(?:\\s+(?:nên|cần|phải|được|muốn|thích|vội|cố|thể))*$");
    // "đừng bật chế độ ...": only filler words may sit between the cancel word and the cue.
    private static final Pattern MOVIE_CANCEL = Pattern.compile(
            "(?:^|[^\\p{L}])(?:tắt|hủy|huỷ|ngừng|dừng|thoát|kết thúc|" + NEGATION + ")(?![\\p{L}])"
                    + "(?:\\s+(?:bật|mở|kích hoạt|chuyển sang|chuyển|vào|xem|chế độ|cảnh|nên|cần|phải|việc|muốn|thích))*\\s*$");
    private static final Pattern REST_CANCEL = Pattern.compile(
            "(?:^|[^\\p{L}])" + NEGATION + "(?:\\s+(?:cần|nên|phải|vội|muốn|được))*\\s*$");
    private static final Pattern STATE_MARKER = Pattern.compile("(?:^|[^\\p{L}])(?:đang|vẫn|đã)$");
    private static final Pattern COOLING_CUE = Pattern.compile(
            "lam mat|mat hon|giam nhiet|ha nhiet|nong trong phong|cam thay nong|lam diu khong khi");
    private static final Pattern AC_RAISE_CUE = Pattern.compile("(?:tang|nang) nhiet(?: do)? dieu hoa");
    private static final Pattern HEAT_INTENT = Pattern.compile("(?<!nuoc )\\bnong\\b(?! lanh)|\\blam mat\\b");
    private static final Pattern REST_CUE = Pattern.compile("di ngu|nghi ngoi|ngu nghi");

    private static final Pattern LIGHT_MODE = Pattern.compile(
            "anh sang|den (?:(?:sang|mau|che do|anh sang) )*(?:ngu diu|vang(?: am)?|am(?: ap)?|xem phim|thu gian|dem|warm|white|night|movie|relax)\\b");
    private static final Pattern WHITE_LAMP = Pattern.compile("den (?:(?:sang|mau|che do) )*(trang)\\b");
    private static final Pattern PLAIN_LIGHT_TRANSITION = Pattern.compile(
            "\\b(?:tu|chuyen|doi)\\b.{0,80}?\\b(?:sang(?! trang (?:thai|tri|bi|phuc)\\b)"
                    + "(?! (?:trang|vang(?: am)?) sang (?:tat|off|vang|trang|am|mau|che do|sang|thu|dem|night|relax|movie|warm|white|den|anh)\\b)|thanh)\\b");
    private static final Pattern LIGHT_TRANSITION = Pattern.compile(
            "(?<![\\p{L}])(?:từ|chuyển|đổi)(?![\\p{L}]).{0,80}?(?<![\\p{L}])(?:sang|thành)(?![\\p{L}])");

    // Whole-house "off". Matched on the raw (folded, unmasked) text because "tất cả" is masked in plain.
    private static final Pattern HOUSE_VERB = Pattern.compile("\\b(ngat nguon|ngat|tat)\\b");
    private static final String NOT_ONE_ROOM = "(?! (?:khach|ngu|bep|lam viec|ve sinh|tam|nay|an|tho|hoc)\\b)";
    private static final String HOUSE_SCOPE =
            "\\b(?:(?:(?:trong|ca|khap)(?: (?:ca|toan bo|toan))?|toan bo|toan) (?:(?:ngoi|can) )?nha"
                    + "(?! (?:bep|ve sinh|tam|kho|xe|an)\\b)"
                    + "|(?:(?:tat ca|toan bo|het) )?(?:cac|moi) (?:can )?phong" + NOT_ONE_ROOM
                    + "|tat ca (?:can )?phong" + NOT_ONE_ROOM + ")\\b";
    private static final Pattern SCOPE_PHRASE = Pattern.compile(HOUSE_SCOPE);
    private static final Pattern SCOPE_ONLY = Pattern.compile(
            "\\s*(?:(?:o|trong|tai) )?" + HOUSE_SCOPE + "(?: (?:di|nhe|nay|hay|thi|nen))?\\s*");
    private static final String HOUSE_FILLERS =
            "(?:(?:het|toan bo|tat ca|toan|moi|cac|nhung|luon|sach|ca|cai|bong|di|ngay|nguon)\\s+)*";
    private static final String HOUSE_OBJECT =
            "\\b(?:he thong dien|thiet bi dien|thiet bi|dien(?: dom)?(?! (?:thoai|tu|nang)\\b)|den(?: (?:dien|dom))?)\\b";
    // What may follow the object. Anything else qualifies it ("đèn ngủ", "thiết bị giải trí").
    private static final String HOUSE_BOUNDARY =
            "(?=\\s*(?:$|[;,.!?:–—]|- |(?:di|nhe|luon|ngay|thoi|het|lai|roi|va|lan|voi|de(?! ban)|vi|khi|neu|truoc|sau|cung|nua|cho"
                    + "|nha(?! (?:bep|ve|tam))|dang (?:bat|sang|mo|hoat dong|su dung|chay)|con (?:sang|bat))\\b"
                    + "|(?:(?:trong|o|tai|cua|cho) )?" + HOUSE_SCOPE + "))";
    private static final Pattern HOUSE_OBJECTS = Pattern.compile(
            "\\s*" + HOUSE_FILLERS + HOUSE_OBJECT + "(?:\\s*(?:va|,|cung|voi|lan)\\s*" + HOUSE_FILLERS + HOUSE_OBJECT
                    + ")*" + HOUSE_BOUNDARY);
    private static final Pattern HOUSE_OBJECT_WORD = Pattern.compile(HOUSE_OBJECT);
    private static final Pattern HOUSE_NEGATION = Pattern.compile(
            "(?:^|[^\\p{L}])(?:không|đừng|chớ|chưa|tránh|khỏi|khong|dung|chua|tranh|khoi)"
                    + "(?:\\s+(?:nên|cần|phải|được|muốn|thích|vội|cố|thể|có|nen|can|phai|duoc|muon|co))*\\s*$");
    // "các phòng không có người" is only a part of the house.
    private static final Pattern HOUSE_QUALIFIER = Pattern.compile(
            "\\s*(?:(?:đang|hiện|dang) )*(?:khác|khac|không (?:có )?(?:người|ai|sử dụng|dùng)|không cần"
                    + "|khong (?:co )?(?:nguoi|ai|su dung|dung)|khong can|chưa|chua|trống|vắng|vang)(?![\\p{L}])");
    // Group 1: "except" words. Group 2: "keep" words. The rest are negated "off" verbs.
    private static final Pattern HOUSE_EXCEPTION = Pattern.compile(
            "(?<![\\p{L}])(?:(ngoại trừ|ngoài trừ|ngoai tru|trừ|tru|không kể|khong ke|chừa(?: lại)?|chua lai"
                    + "|(?:riêng|rieng)(?=[^,.;!?]*\\s(?:thì không|thì thôi|thi khong|thi thoi)(?![\\p{L}]))"
                    + "|(?<!ra )(?<!bên )(?<!ben )(?:ngoài|ngoai)(?! (?:ra|trời|sân|vườn|troi|san|vuon)(?![\\p{L}])))"
                    + "|(giữ nguyên|giữ lại|giu nguyen|giu lai|để nguyên|để lại|de nguyen|de lai|để yên|de yen|vẫn (?:để|giữ|bật|mở)|van (?:de|giu|bat|mo)"
                    + "|để(?= (?:đèn|quạt|điều hòa|máy lạnh|tivi|tv)(?![\\p{L}]))|(?:giữ|giu)(?= (?:đèn|den"
                    + "|quạt|quat|điều hòa|dieu hoa|máy|may|tivi|tv|phòng|phong|bếp|bep|tủ|tu)(?![\\p{L}])))"
                    + "|(?:không|đừng|chớ|khong|dung)(?:\\s+(?:nên|cần|phải|được|có|nen|can|phai|duoc|co))*"
                    + "\\s+(?:tắt|ngắt|tat|ngat))(?![\\p{L}])");
    private static final Pattern EXCEPTION_END = Pattern.compile(
            "[;!?]|(?<!\\d)\\.|\\.(?!\\d)|\\b(?:nhung|con|bat|tat|ngat|mo|dong|khoa|chuyen|doi|giam|tang|ha|keo|kich hoat)\\b");
    private static final Pattern BEFORE_KEEP = Pattern.compile("[;,.!?]|\\b(?:va|roi|sau do|nhung|con)\\b");
    private static final Pattern NOT_CONTROLLED = Pattern.compile("tu lanh|tu dong|wifi|wi-fi|modem|router|camera|mang");
    private static final Pattern SENTENCE_STOP = Pattern.compile("[;!?]|(?<!\\d)\\.|\\.(?!\\d)");

    private static final List<DeviceTerm> DEVICE_TERMS = List.of(
            new DeviceTerm("tableLight", List.of("den ban an am", "den ban an")),
            new DeviceTerm("deskLight", List.of("den ban lam viec")),
            new DeviceTerm("door", List.of("cua chinh", "cua ra vao", "cua vao", "cua nha")),
            new DeviceTerm("ac", List.of("dieu hoa", "may lanh")),
            new DeviceTerm("hood", List.of("quat hut mui", "hut mui")),
            new DeviceTerm("vent", List.of("quat thong gio", "thong gio", "quat hut")),
            new DeviceTerm("heater", List.of("binh nong lanh", "may nuoc nong", "nuoc nong")),
            new DeviceTerm("stove", List.of("bep tu", "bep gas", "am dun", "bep")),
            new DeviceTerm("computer", List.of("may tinh", "pc", "laptop")),
            new DeviceTerm("media", List.of("tivi", "tv", "loa", "man hinh", "giai tri")),
            new DeviceTerm("fan", List.of("quat")),
            new DeviceTerm("curtain", List.of("rem cua", "rem")),
            new DeviceTerm("light", List.of("den phong khach", "den phong ngu", "den phong lam viec",
                    "den phong ve sinh", "den bep", "den", "anh sang"))
    );

    public List<SmartHomeAction> plan(SmartHomeInput input, SmartHomeOutput modelOutput) {
        if (input == null || modelOutput == null || modelOutput.smarthomeSuggestion() == null) return List.of();
        NormalizedText normalized = normalize(modelOutput.smarthomeSuggestion());
        String suggestion = normalized.plain();
        if (suggestion.isBlank() || isClearlyNoChange(normalized)) return List.of();

        Map<String, String> current = currentStates(input.deviceStates());
        WholeHouse house = findWholeHouse(normalized);
        if (house == null) return planCommands(input, modelOutput, normalized, current, false);

        // Switch the house off first; commands written beside it then override single devices.
        Map<String, SmartHomeAction> merged = houseOffActions(house, current);
        Map<String, String> afterHouse = new HashMap<>(current);
        merged.keySet().forEach(actionKey -> afterHouse.put(actionKey, "off"));
        for (SmartHomeAction action : planCommands(input, modelOutput, house.remaining(), afterHouse, true)) {
            merged.put(key(action.room(), action.device()), action);
        }
        merged.values().removeIf(action -> action.state().equals(current.get(key(action.room(), action.device()))));
        return List.copyOf(merged.values());
    }

    private List<SmartHomeAction> planCommands(SmartHomeInput input, SmartHomeOutput modelOutput,
                                               NormalizedText normalized, Map<String, String> current,
                                               boolean wholeHouse) {
        String suggestion = normalized.plain();
        Map<String, SmartHomeAction> planned = new LinkedHashMap<>();
        List<RoomMention> rooms = findRooms(normalized);
        boolean hasAlternative = hasAlternative(suggestion);
        boolean cooling = isCoolingSuggestion(normalized, modelOutput);

        // Cooling proposes state-aware cooling deltas, but explicit actions in other clauses remain.
        Map<String, Integer> coolingPositions = new HashMap<>();
        if (cooling) {
            List<Integer> cues = coolingCues(normalized, modelOutput);
            if (cues.isEmpty() && !hasAlternative && !wholeHouse) planCooling(planned, current, input.location());
            for (int cue : cues) {
                for (String room : coolingRooms(normalized, rooms, cue, input.location())) {
                    planCooling(planned, current, room);
                }
                planned.keySet().forEach(actionKey -> coolingPositions.putIfAbsent(actionKey, cue));
            }
        }

        for (DeviceTerm term : DEVICE_TERMS) {
            for (Occurrence found : occurrences(normalized, term)) {
                Segment segment = actionSegment(normalized, found.start(), found.end());
                if (skipOccurrence(normalized, rooms, term.device(), found.alias(), found.start(), found.end(), segment)) continue;
                if (cooling && coolingPositionInSegment(normalized, modelOutput, segment)) continue;
                for (String room : targetsOf(normalized, rooms, term.device(), found, input.location(), segment)) {
                    String state = inferState(normalized, found.start(), found.end(), term.device(), room, segment);
                    if (state != null) addIfAllowed(planned, current, room, term.device(), state);
                }
            }
        }

        if (!wholeHouse && isRestSuggestion(normalized, modelOutput)) {
            for (String room : targetRooms(rooms, input.location())) {
                if (!List.of("phòng ngủ", "phòng khách", "phòng làm việc").contains(room)) continue;
                if (planned.containsKey(key(room, "light"))) continue;
                if (hasLightInstruction(normalized, room, rooms)) continue;
                planRestLighting(planned, current, room, input.presence());
            }
        }

        if (isMovieSuggestion(normalized, modelOutput) && !hasAlternative
                && (!wholeHouse || firstIndexOfAny(suggestion, "xem phim", "movie", "che do phim") >= 0)) {
            for (String room : movieRooms(normalized, rooms, input.location())) {
                planMovieScene(planned, current, room);
            }
        }

        if (hasAlternative) {
            return selectFirstActionableAlternative(normalized, rooms, planned, coolingPositions);
        }
        return List.copyOf(planned.values());
    }

    /**
     * Finds "turn off everything / every light in the house". Returns null when the sentence has no such
     * clause; otherwise "remaining" is the text with the whole-house words and the exceptions blanked.
     */
    private WholeHouse findWholeHouse(NormalizedText original) {
        Set<String> excluded = new HashSet<>();
        NormalizedText normalized = blankExceptions(original, excluded);
        if (normalized == null) return null;
        String text = normalized.raw();
        boolean unaccented = normalized.marked().equals(text);
        List<RoomMention> rooms = findRooms(normalized);
        List<Segment> consumed = new ArrayList<>();
        boolean power = false;
        boolean lights = false;

        Matcher verbs = HOUSE_VERB.matcher(text);
        while (verbs.find()) {
            int verb = verbs.start();
            // "tất" is masked in plain; unaccented "tat ca" is read as "tất cả".
            if (!normalized.plain().startsWith(verbs.group(1), verb)) continue;
            if (unaccented && text.startsWith("tat ca ", verb)) continue;
            Segment clause = clauseAt(normalized.plain(), verb, verb);
            String before = normalized.marked().substring(normalized.plainToMarked(clause.start()),
                    normalized.plainToMarked(verb));
            if (HOUSE_NEGATION.matcher(before).find() || isStateDescription(normalized, clause.start(), verb)) continue;
            if (sharesSentenceWithChoice(normalized.plain(), verb)) continue;
            Matcher object = HOUSE_OBJECTS.matcher(text).region(verbs.end(), text.length());
            if (!object.lookingAt()) continue;

            boolean wantsPower = false;
            boolean wantsLights = false;
            boolean masked = false;
            Matcher word = HOUSE_OBJECT_WORD.matcher(text).region(verbs.end(), object.end());
            while (word.find()) {
                if (!word.group().startsWith("den")) wantsPower = true;
                else if (normalized.plain().startsWith("den", word.start())) wantsLights = true;
                else masked = true; // "đến", "đen"
            }
            if (masked) continue;

            Segment segment = actionSegment(normalized, verb, object.end());
            Matcher purpose = Pattern.compile("\\b(?:va|roi|sau do|de(?! ban)|vi|khi|neu|truoc)\\b")
                    .matcher(text).region(object.end(), Math.max(object.end(), segment.end()));
            int phraseEnd = purpose.find() ? purpose.start() : Math.max(object.end(), segment.end());
            Segment scope = houseScope(text, verb, verbs.end(), segment);
            if (scope != null) {
                if (rooms.stream().anyMatch(r -> r.start() >= verbs.end() && r.end() <= phraseEnd)) continue;
                consumed.add(new Segment(verbs.end(), object.end()));
                consumed.add(scope);
                if (isQualified(normalized, object.end()) || isQualified(normalized, scope.end())) continue;
            } else {
                // Without a house phrase only "tắt hết điện / tất cả thiết bị" means the whole house.
                boolean quantified = text.substring(verbs.end(), object.end())
                        .matches("(?s).*\\b(?:het|toan bo|tat ca|toan|moi)\\b.*") || text.startsWith(" het", object.end());
                if (!wantsPower || !quantified) continue;
                if (text.substring(object.end(), phraseEnd)
                        .matches("(?s).*\\b(?:trong|o|tai|cua|cho(?! (?:an toan|chac|yen tam)))\\b.*")) continue;
                if (rooms.stream().anyMatch(r -> r.start() >= segment.start() && r.end() <= segment.end())) continue;
                if (!neighbourRooms(normalized, rooms, verb, object.end()).isEmpty()) continue;
                consumed.add(new Segment(verbs.end(), object.end()));
                if (isQualified(normalized, object.end())) continue;
            }
            power |= wantsPower;
            lights |= wantsLights;
        }
        if (consumed.isEmpty()) return null;
        return new WholeHouse(power, lights, excluded, normalize(blank(normalized, consumed)));
    }

    /** The "trong nhà / tất cả các phòng" phrase that belongs to the command, or null. */
    private Segment houseScope(String text, int verb, int verbEnd, Segment segment) {
        Matcher scope = SCOPE_PHRASE.matcher(text).region(segment.start(), segment.end());
        while (scope.find()) {
            // "cả nhà" can also be the family: "để cả nhà ngủ ngon".
            if (scope.group().equals("ca nha")
                    && (text.substring(0, scope.start()).matches("(?s).*\\b(?:de|cho|chuc|giup) ")
                    || text.substring(scope.end())
                    .matches("(?s) (?:dang|da|se|ngu|xem|oi|vang|di (?:ngu|vang|choi|lam|ra))\\b.*"))) continue;
            if (scope.start() >= verbEnd || SCOPE_ONLY.matcher(text.substring(segment.start(), verb)).matches()) {
                return new Segment(scope.start(), scope.end());
            }
        }
        // "Trong nhà, tắt hết điện" / "Tắt hết điện, cả nhà".
        List<Segment> beside = new ArrayList<>();
        int left = segment.start() - 1;
        if (left > 0 && ",:".indexOf(text.charAt(left)) >= 0) beside.add(clauseAt(text, left, left));
        if (segment.end() < text.length() && text.charAt(segment.end()) == ',') {
            beside.add(clauseAt(text, segment.end() + 1, segment.end() + 1));
        }
        for (Segment other : beside) {
            if (SCOPE_ONLY.matcher(text.substring(other.start(), other.end())).matches()) return other;
        }
        return null;
    }

    private boolean isQualified(NormalizedText normalized, int position) {
        return HOUSE_QUALIFIER.matcher(normalized.marked())
                .region(normalized.plainToMarked(position), normalized.marked().length()).lookingAt();
    }

    private boolean sharesSentenceWithChoice(String text, int position) {
        int from = 0;
        int to = text.length();
        Matcher stops = SENTENCE_STOP.matcher(text);
        while (stops.find()) {
            if (stops.start() < position) from = stops.end();
            else {
                to = stops.start();
                break;
            }
        }
        return hasAlternative(text.substring(from, to));
    }

    /**
     * Blanks "trừ phòng ngủ", "giữ nguyên điều hòa", "đừng tắt ..." and records what they protect.
     * Returns null for an exception that cannot be understood, so nothing is switched off house-wide.
     */
    private NormalizedText blankExceptions(NormalizedText normalized, Set<String> excluded) {
        String text = normalized.plain();
        String raw = normalized.raw();
        boolean unaccented = normalized.marked().equals(raw);
        List<RoomMention> rooms = findRooms(normalized);
        List<Segment> spans = new ArrayList<>();
        Matcher marker = HOUSE_EXCEPTION.matcher(normalized.marked());
        while (marker.find()) {
            int start = normalized.markedToPlain(marker.start());
            int from = normalized.markedToPlain(marker.end());
            int to = text.length();
            Matcher stop = EXCEPTION_END.matcher(text).region(from, text.length());
            while (stop.find()) {
                if (unaccented && text.startsWith("tat ca ", stop.start())) continue;
                to = stop.start();
                break;
            }
            boolean found = excludeTargets(normalized, rooms, from, to, excluded);
            if (!found && marker.group(2) != null) {
                // "phòng ngủ giữ nguyên": the target comes first.
                int left = 0;
                Matcher breaks = BEFORE_KEEP.matcher(text).region(0, start);
                while (breaks.find()) left = breaks.end();
                if (!EXCEPTION_END.matcher(text.substring(left, start)).find()
                        && excludeTargets(normalized, rooms, left, start, excluded)) {
                    start = left;
                }
            }
            if (!found && marker.group(1) != null && !NOT_CONTROLLED.matcher(raw.substring(from, to)).find()) {
                return null;
            }
            // Keep the trailing "và / rồi / ," so that the next command stays separate.
            Matcher tail = Pattern.compile("(?:[\\s,:–—-]|\\b(?:va|roi|sau do|dong thoi|hay|thi|nen)\\b)+$")
                    .matcher(raw).region(from, to);
            spans.add(new Segment(start, tail.find() ? tail.start() : to));
        }
        return spans.isEmpty() ? normalized : normalize(blank(normalized, spans));
    }

    /** Devices followed by rooms form one group: "quạt và đèn phòng ngủ". */
    private boolean excludeTargets(NormalizedText normalized, List<RoomMention> rooms, int from, int to,
                                   Set<String> excluded) {
        String text = normalized.plain();
        TreeMap<Integer, String> roomAt = new TreeMap<>();
        TreeMap<Integer, String> deviceAt = new TreeMap<>();
        for (RoomMention room : rooms) {
            if (room.start() >= from && room.end() <= to) roomAt.put(room.start(), room.room());
        }
        Matcher extra = Pattern.compile("\\b(?:(bep)(?! (?:tu|gas|dien)\\b)|(phong tam|nha tam))\\b")
                .matcher(text).region(from, to);
        Set<Integer> bareKitchen = new HashSet<>();
        while (extra.find()) {
            int position = extra.start();
            if (rooms.stream().anyMatch(r -> position >= r.start() && position < r.end())) {
                bareKitchen.add(position);
                continue;
            }
            if (extra.group(1) != null) bareKitchen.add(position);
            roomAt.put(position, extra.group(1) != null ? "phòng bếp" : "phòng vệ sinh");
        }
        List<Segment> taken = new ArrayList<>();
        for (DeviceTerm term : DEVICE_TERMS) {
            for (Occurrence found : occurrences(normalized, term)) {
                if (found.start() < from || found.end() > to) continue;
                if (term.device().equals("stove") && bareKitchen.contains(found.start())) continue;
                if (taken.stream().anyMatch(s -> found.start() < s.end() && found.end() > s.start())) continue;
                taken.add(new Segment(found.start(), found.end()));
                deviceAt.put(found.start(), term.device());
            }
        }
        TreeSet<Integer> positions = new TreeSet<>(roomAt.keySet());
        positions.addAll(deviceAt.keySet());
        List<String> devices = new ArrayList<>();
        List<String> places = new ArrayList<>();
        for (int position : positions) {
            String device = deviceAt.get(position);
            if (device != null) {
                if (!places.isEmpty()) {
                    excludeGroup(devices, places, excluded);
                    devices.clear();
                    places.clear();
                }
                devices.add(device);
                // A plain "đèn" also protects the desk and table lamps.
                if (device.equals("light")) devices.addAll(List.of("deskLight", "tableLight"));
            }
            if (roomAt.containsKey(position)) places.add(roomAt.get(position));
        }
        excludeGroup(devices, places, excluded);
        return !positions.isEmpty();
    }

    private void excludeGroup(List<String> devices, List<String> places, Set<String> excluded) {
        if (places.isEmpty()) devices.forEach(device -> excluded.add(key("*", device)));
        else if (devices.isEmpty()) places.forEach(room -> excluded.add(key(room, "*")));
        else for (String room : places) for (String device : devices) excluded.add(key(room, device));
    }

    private String blank(NormalizedText normalized, List<Segment> spans) {
        StringBuilder marked = new StringBuilder(normalized.marked());
        for (Segment span : spans) {
            for (int i = normalized.plainToMarked(span.start()); i < normalized.plainToMarked(span.end()); i++) {
                marked.setCharAt(i, ' ');
            }
        }
        return marked.toString();
    }

    /** Doors and curtains are never part of a power-off; "đèn" means the room light only. */
    private Map<String, SmartHomeAction> houseOffActions(WholeHouse house, Map<String, String> current) {
        Map<String, SmartHomeAction> actions = new LinkedHashMap<>();
        for (String room : new TreeSet<>(MqttService.ROOM_DEVICE_STATES.keySet())) {
            for (String device : new TreeSet<>(MqttService.ROOM_DEVICE_STATES.get(room).keySet())) {
                boolean wanted = house.power() && !device.equals("door") && !device.equals("curtain")
                        || house.lights() && device.equals("light");
                if (!wanted || house.excluded().contains(key(room, "*")) || house.excluded().contains(key("*", device))
                        || house.excluded().contains(key(room, device))) continue;
                addIfAllowed(actions, current, room, device, "off");
            }
        }
        return actions;
    }

    private List<SmartHomeAction> selectFirstActionableAlternative(
            NormalizedText normalized, List<RoomMention> rooms, Map<String, SmartHomeAction> planned,
            Map<String, Integer> coolingPositions) {
        String suggestion = normalized.plain();
        List<AlternativeRange> alternatives = new ArrayList<>();
        Matcher matcher = Pattern.compile("\\bhoac\\b").matcher(suggestion);
        int start = 0;
        while (matcher.find()) {
            alternatives.add(new AlternativeRange(start, matcher.start()));
            start = matcher.end();
        }
        alternatives.add(new AlternativeRange(start, suggestion.length()));

        Map<String, Integer> positions = new HashMap<>();
        for (SmartHomeAction action : planned.values()) {
            String actionKey = key(action.room(), action.device());
            Integer coolingPosition = coolingPositions.get(actionKey);
            positions.put(actionKey, coolingPosition != null ? coolingPosition
                    : deviceMentionPosition(normalized, rooms, action));
        }
        List<SmartHomeAction> independent = planned.values().stream()
                .filter(action -> alternatives.stream().noneMatch(range -> {
                    int position = positions.getOrDefault(key(action.room(), action.device()), Integer.MAX_VALUE);
                    return position >= range.start() && position < range.end();
                }))
                .toList();

        for (AlternativeRange alternative : alternatives) {
            List<SmartHomeAction> actions = planned.values().stream()
                    .filter(action -> {
                        int position = positions.getOrDefault(key(action.room(), action.device()), Integer.MAX_VALUE);
                        return position >= alternative.start() && position < alternative.end();
                    })
                    .toList();
            if (!actions.isEmpty()) {
                Set<String> selected = actions.stream().map(action -> key(action.room(), action.device()))
                        .collect(java.util.stream.Collectors.toSet());
                independent.forEach(action -> selected.add(key(action.room(), action.device())));
                return planned.values().stream().filter(action -> selected.contains(key(action.room(), action.device()))).toList();
            }
        }
        return independent;
    }

    private int deviceMentionPosition(NormalizedText normalized, List<RoomMention> rooms, SmartHomeAction action) {
        int earliest = Integer.MAX_VALUE;
        for (DeviceTerm term : DEVICE_TERMS) {
            if (!term.device().equals(action.device())) continue;
            for (Occurrence found : occurrences(normalized, term)) {
                Segment segment = actionSegment(normalized, found.start(), found.end());
                if (skipOccurrence(normalized, rooms, action.device(), found.alias(), found.start(), found.end(), segment)) continue;
                if (!targetsOf(normalized, rooms, action.device(), found, action.room(), segment).contains(action.room())) continue;
                earliest = Math.min(earliest, found.start());
                if (action.state().equals(inferState(normalized, found.start(), found.end(), action.device(),
                        action.room(), segment))) {
                    return found.start();
                }
            }
        }
        return earliest;
    }

    private List<Occurrence> occurrences(NormalizedText normalized, DeviceTerm term) {
        String text = normalized.plain();
        boolean door = term.device().equals("door");
        List<Occurrence> found = new ArrayList<>();
        for (String alias : term.aliases()) {
            Matcher matcher = aliasPattern(alias).matcher(text);
            while (matcher.find()) {
                if (door && !isDoorMention(normalized, matcher.start())) continue;
                found.add(new Occurrence(alias, matcher.start(), matcher.end()));
            }
        }
        if (door) {
            Matcher matcher = DOOR_WORD.matcher(normalized.marked());
            while (matcher.find()) {
                int start = normalized.markedToPlain(matcher.start());
                if (!isDoorMention(normalized, start) || found.stream().anyMatch(o -> o.start() == start)) continue;
                found.add(new Occurrence("cửa", start, normalized.markedToPlain(matcher.end())));
            }
        }
        return found;
    }

    private boolean followsCurtain(String text, int start) {
        return text.substring(0, start).endsWith("rem ");
    }

    private boolean isDoorMention(NormalizedText normalized, int start) {
        String text = normalized.plain();
        if (normalized.marked().startsWith("của", normalized.plainToMarked(start))) return false;
        if (followsCurtain(text, start)) return false;
        return !text.substring(start).matches("(?s)^cua nha (?:tam|ve sinh|bep)\\b.*");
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

    private void planMovieScene(Map<String, SmartHomeAction> planned, Map<String, String> current, String room) {
        if (MqttService.isAllowedCommand(room, "light", "movie")) {
            String lightKey = key(room, "light");
            if ("movie".equals(current.get(lightKey))) {
                planned.remove(lightKey);
            } else {
                planned.put(lightKey, new SmartHomeAction(room, "light", "movie"));
            }
        }
        if ("off".equals(current.get(key(room, "media")))) {
            addIfAllowed(planned, current, room, "media", "on");
        }
        if ("on".equals(current.get(key(room, "curtain")))) {
            addIfAllowed(planned, current, room, "curtain", "off");
        }
    }

    private void planRestLighting(Map<String, SmartHomeAction> planned, Map<String, String> current,
                                  String room, String presence) {
        String state = current.get(key(room, "light"));
        if (state == null || "off".equals(state)) return;
        String target = "người cao tuổi ở một mình".equals(presence)
                && "phòng ngủ".equals(room)
                && MqttService.isAllowedCommand(room, "light", "night") ? "night" : "off";
        addAtFrontIfAllowed(planned, current, room, "light", target);
    }

    private void addAtFrontIfAllowed(Map<String, SmartHomeAction> planned, Map<String, String> current,
                                     String room, String device, String state) {
        if (!MqttService.isAllowedCommand(room, device, state)) return;
        String actionKey = key(room, device);
        if (state.equals(current.get(actionKey)) || planned.containsKey(actionKey)) return;
        Map<String, SmartHomeAction> reordered = new LinkedHashMap<>();
        reordered.put(actionKey, new SmartHomeAction(room, device, state));
        reordered.putAll(planned);
        planned.clear();
        planned.putAll(reordered);
    }

    private String inferState(NormalizedText normalized, int start, int end, String device, String room, Segment segment) {
        String text = normalized.plain();
        List<RoomMention> rooms = findRooms(normalized);
        if (isKeepForOccurrence(normalized, start, end, segment)) return null;
        VerbMatch verb = lastVerb(normalized, segment.start(), start);
        if (verb != null && isNegated(normalized, segment.start(), segment.start() + verb.start())) return null;
        if (verb != null && isStateDescription(normalized, segment.start(), segment.start() + verb.start())) verb = null;

        // Keep only the affirmative part after the device: a later "không nên bật" must not erase "tắt".
        String local = text.substring(segment.start(), segment.end());
        Pattern verbPattern = local.matches("(?s).*\\brem\\b.*") ? VERB_OR_PULL : ACTION_VERB;
        int activeStart = segment.start();
        int afterStart = end;
        int afterEnd = segment.end();
        Matcher verbs = verbPattern.matcher(text.substring(end, segment.end()));
        boolean first = true;
        while (verbs.find()) {
            int position = end + verbs.start();
            if (isMotion(normalized, position)) continue;
            boolean negated = isNegated(normalized, segment.start(), position);
            boolean described = !negated && isStateDescription(normalized, segment.start(), position);
            if (described && verb == null && first) {
                // "đang bật thì tắt đi": skip the state and act on the next real command.
                int next = nextCommand(normalized, rooms, verbPattern, position + verbs.group().length(), segment);
                if (next >= 0) {
                    Matcher command = verbPattern.matcher(text).region(next, segment.end());
                    command.lookingAt();
                    verb = new VerbMatch(command.group(1), next - segment.start());
                    activeStart = next;
                    afterStart = next;
                    verbs.region(next - end + command.group().length(), segment.end() - end);
                    first = false;
                    continue;
                }
            }
            if (negated || described) {
                if (negated && first && verb == null) return null;
                afterEnd = position;
                break;
            }
            first = false;
        }
        Segment activeSegment = new Segment(activeStart, afterEnd);

        if (device.equals("curtain")) {
            Matcher pull = Pattern.compile("\\bkeo\\b(?:(?!\\bkeo\\b).){0,20}?\\brem\\b.{0,40}?\\b(lai|ra(?! vao))\\b")
                    .matcher(text.substring(segment.start(), segment.end()));
            while (pull.find()) {
                if (start < segment.start() + pull.start() || start >= segment.start() + pull.end()) continue;
                if (isNegated(normalized, segment.start(), segment.start() + pull.start())) return null;
                return supported(room, device, pull.group(1).equals("lai") ? "off" : "on");
            }
        }
        if (device.equals("door")) {
            String state = inferDoorState(verb);
            if (state != null) return supported(room, device, state);
        }
        if (device.equals("light")) {
            if (verb != null && List.of("tat", "ngat", "ngat nguon").contains(verb.value())) {
                return supported(room, device, "off");
            }
            String mode = inferLightMode(normalized, activeSegment, start, end, room);
            if (mode != null) return mode;
        }

        if (verb != null) {
            if (device.equals("curtain")) {
                if (List.of("tat", "dong", "keo lai").contains(verb.value())) return supported(room, device, "off");
                if (List.of("bat", "mo", "keo ra").contains(verb.value())) return supported(room, device, "on");
            }
            if (List.of("tat", "ngat", "ngat nguon").contains(verb.value())) {
                return supported(room, device, "off");
            }
            if (List.of("bat", "mo", "kich hoat").contains(verb.value())) {
                return device.equals("light") ? supportedLightState(room, "white") : supported(room, device, "on");
            }
        }

        return inferStateAfterMention(normalized, afterStart, afterEnd, device, room);
    }

    private int nextCommand(NormalizedText normalized, List<RoomMention> rooms, Pattern verbPattern, int from,
                            Segment segment) {
        // Another device in the rest of the clause owns the next verb ("đang tắt nên bật quạt").
        if (hasDevice(normalized, rooms, new Segment(from, segment.end()), false)) return -1;
        Matcher matcher = verbPattern.matcher(normalized.plain()).region(from, segment.end());
        while (matcher.find()) {
            if (!isMotion(normalized, matcher.start())
                    && !isNegated(normalized, segment.start(), matcher.start())
                    && !isStateDescription(normalized, segment.start(), matcher.start())) return matcher.start();
        }
        return -1;
    }

    private boolean isStateDescription(NormalizedText text, int segmentStart, int verbPosition) {
        return STATE_MARKER.matcher(prefix(text, segmentStart, verbPosition)).find();
    }

    private String prefix(NormalizedText text, int start, int end) {
        return text.marked().substring(text.plainToMarked(start), text.plainToMarked(end)).stripTrailing();
    }

    private String inferDoorState(VerbMatch verb) {
        if (verb == null) return null;
        return switch (verb.value()) {
            case "dong", "khoa" -> "locked";
            case "mo khoa", "bo khoa" -> "unlocked";
            case "mo" -> "open";
            default -> null;
        };
    }

    private String inferLightMode(NormalizedText normalized, Segment segment, int start, int end, String room) {
        String text = normalized.plain();
        int markedStart = normalized.plainToMarked(segment.start());
        int markedEnd = normalized.plainToMarked(segment.end());
        boolean accented = isAccented(normalized, segment.start(), segment.end());
        Matcher transition = accented
                ? LIGHT_TRANSITION.matcher(normalized.marked().substring(markedStart, markedEnd))
                : PLAIN_LIGHT_TRANSITION.matcher(text.substring(segment.start(), segment.end()));
        if (transition.find()) {
            int from = accented ? normalized.markedToPlain(markedStart + transition.end())
                    : segment.start() + transition.end();
            String target = text.substring(from, segment.end());
            if (target.matches("(?s)^\\s*(?:(?:che do|trang thai)\\s+)?(?:tat|off)\\b.*")) return supported(room, "light", "off");
            String preferredTarget = preferredLightMode(normalized, from, segment.end());
            if (preferredTarget == null && hasWhiteWord(normalized, from, segment.end())) preferredTarget = "white";
            if (preferredTarget != null) return supportedLightState(room, preferredTarget);
            if (target.matches("(?s).*\\b(?:tat|off)\\b.*")) return supported(room, "light", "off");
            // Unknown or negated target: never fall back to the source colour.
            return null;
        }
        String preferred = preferredLightMode(normalized, Math.max(segment.start(), start - 20),
                Math.min(segment.end(), end + 48));
        return preferred == null ? null : supportedLightState(room, preferred);
    }

    private String preferredLightMode(NormalizedText text, int from, int to) {
        if (hasMode(text, from, to, "den ngu diu|anh sang dem|che do dem|night")) return "night";
        if (hasWhiteLight(text, from, to) || hasMode(text, from, to, "white")) return "white";
        if (hasMode(text, from, to, "vang am|am ap|warm")) return "warm";
        if (hasMode(text, from, to, "xem phim|che do phim|movie")) return "movie";
        if (hasMode(text, from, to, "thu gian|relax")) return "relax";
        return null;
    }

    private boolean hasMode(NormalizedText text, int from, int to, String phrases) {
        Matcher matcher = Pattern.compile(phrases).matcher(text.plain()).region(from, to);
        while (matcher.find()) if (!isNegated(text, 0, matcher.start())) return true;
        return false;
    }

    /** "sáng trắng", not "sáng trang trí". */
    private boolean hasWhiteLight(NormalizedText text, int from, int to) {
        Matcher matcher = Pattern.compile("sang (trang)\\b").matcher(text.plain()).region(from, to);
        while (matcher.find()) {
            if (!isNegated(text, 0, matcher.start()) && isWhite(text, matcher.start(1), from, to)) return true;
        }
        return false;
    }

    private boolean hasWhiteWord(NormalizedText text, int from, int to) {
        Matcher matcher = Pattern.compile("\\btrang\\b").matcher(text.plain()).region(from, to);
        while (matcher.find()) {
            // In "không sáng trắng" the negation sits before "sáng", not before "trắng".
            int phrase = text.plain().substring(0, matcher.start()).endsWith("sang ") ? matcher.start() - 5 : matcher.start();
            if (!isNegated(text, 0, phrase) && isWhite(text, matcher.start(), from, to)) return true;
        }
        return false;
    }

    private boolean isWhite(NormalizedText text, int position, int from, int to) {
        if (isAccented(text, from, to)) return text.marked().startsWith("trắng", text.plainToMarked(position));
        return !text.plain().substring(position).matches("(?s)^trang (?:thai|tri|bi|phuc)\\b.*");
    }

    private boolean isAccented(NormalizedText text, int from, int to) {
        return !text.marked().substring(text.plainToMarked(from), text.plainToMarked(to))
                .equals(text.raw().substring(from, to));
    }

    private String inferStateAfterMention(NormalizedText normalized, int afterStart, int afterEnd,
                                          String device, String room) {
        String value = normalized.plain().substring(afterStart, afterEnd);
        if (value.matches("(?s)^\\s*(?:tat|off)\\b.*")) return supported(room, device, "off");
        if (value.matches("(?s)^\\s*(?:bat|on)\\b.*")) {
            return device.equals("light") ? supportedLightState(room, "white") : supported(room, device, "on");
        }
        VerbMatch verb = lastVerb(normalized, afterStart, afterEnd);
        if (verb != null) {
            if (device.equals("door")) {
                return switch (verb.value()) {
                    case "dong", "khoa" -> supported(room, device, "locked");
                    case "mo khoa", "bo khoa" -> supported(room, device, "unlocked");
                    case "mo" -> supported(room, device, "open");
                    default -> null;
                };
            }
            if (device.equals("curtain")) {
                if (List.of("tat", "dong", "keo lai").contains(verb.value())) return supported(room, device, "off");
                if (List.of("bat", "mo", "keo ra").contains(verb.value())) return supported(room, device, "on");
            }
            if (List.of("tat", "ngat", "ngat nguon").contains(verb.value())) return supported(room, device, "off");
            if (List.of("bat", "kich hoat").contains(verb.value())) {
                return device.equals("light") ? supportedLightState(room, "white") : supported(room, device, "on");
            }
        }
        return null;
    }

    private String supportedLightState(String room, String preferred) {
        if (MqttService.isAllowedCommand(room, "light", preferred)) return preferred;
        if (preferred.equals("relax") && MqttService.isAllowedCommand(room, "light", "warm")) return "warm";
        if (MqttService.isAllowedCommand(room, "light", "on")) return "on";
        return null;
    }

    private boolean skipOccurrence(NormalizedText normalized, List<RoomMention> rooms, String device,
                                   String alias, int start, int end, Segment segment) {
        String text = normalized.plain();
        if (device.equals("fan") && overlapsLongerDeviceAlias(text, start, end, "hood", "vent")) return true;
        if (device.equals("vent") && overlapsLongerDeviceAlias(text, start, end, "hood")) return true;
        if (device.equals("media") && alias.equals("man hinh")
                && hasComputerAlias(text, segment.start(), segment.end())) return true;
        if (device.equals("stove") && alias.equals("bep")) {
            if (rooms.stream().anyMatch(room -> room.start() < end && start < room.end()
                    && room.room().equals("phòng bếp"))) return true;
            String before = text.substring(Math.max(segment.start(), start - 12), start);
            if (before.matches("(?s).*(?:den|quat)\\s+$")) return true;
        }
        if (device.equals("light") && alias.equals("den")) {
            String after = text.substring(end, Math.min(segment.end(), end + 24)).stripLeading();
            if (after.matches("(?s)^ban an\\b.*") || after.matches("(?s)^ban lam viec\\b.*")) return true;
        }
        return false;
    }

    private boolean overlapsLongerDeviceAlias(String text, int start, int end, String... devices) {
        for (DeviceTerm term : DEVICE_TERMS) {
            if (!List.of(devices).contains(term.device())) continue;
            for (String alias : term.aliases()) {
                Matcher matcher = aliasPattern(alias).matcher(text);
                while (matcher.find()) {
                    if (matcher.start() <= start && matcher.end() >= end
                            && (matcher.start() < start || matcher.end() > end)) return true;
                }
            }
        }
        return false;
    }

    private boolean hasComputerAlias(String text, int start, int end) {
        for (DeviceTerm term : DEVICE_TERMS) {
            if (!term.device().equals("computer")) continue;
            for (String alias : term.aliases()) {
                if (aliasPattern(alias).matcher(text.substring(start, end)).find()) return true;
            }
        }
        return false;
    }

    private boolean hasLightInstruction(NormalizedText normalized, String room, List<RoomMention> rooms) {
        String text = normalized.plain();
        for (DeviceTerm term : DEVICE_TERMS) {
            if (!term.device().equals("light")) continue;
            for (Occurrence found : occurrences(normalized, term)) {
                Segment segment = actionSegment(normalized, found.start(), found.end());
                if (skipOccurrence(normalized, rooms, "light", found.alias(), found.start(), found.end(), segment)) continue;
                if (!roomsForPosition(normalized, rooms, found.start(), found.end(), room, segment).contains(room)) continue;
                if (isKeepForOccurrence(normalized, found.start(), found.end(), segment)) return true;
                VerbMatch beforeVerb = lastVerb(normalized, segment.start(), found.start());
                if (beforeVerb != null && isNegated(normalized, segment.start(), segment.start() + beforeVerb.start())) return true;
                VerbMatch afterVerb = lastVerb(normalized, found.end(), segment.end());
                if (afterVerb != null && isNegated(normalized, segment.start(), found.end() + afterVerb.start())) return true;
                if (inferState(normalized, found.start(), found.end(), "light", room, segment) != null) return true;
            }
        }
        return false;
    }

    private boolean isKeepForOccurrence(NormalizedText normalized, int start, int end, Segment segment) {
        String text = normalized.plain();
        Matcher keeps = KEEP_PHRASE.matcher(text.substring(segment.start(), segment.end()));
        while (keeps.find()) {
            int keepStart = segment.start() + keeps.start();
            int keepEnd = segment.start() + keeps.end();
            int closestStart = -1;
            int closestDistance = Integer.MAX_VALUE;
            for (DeviceTerm term : DEVICE_TERMS) {
                for (Occurrence found : occurrences(normalized, term)) {
                    if (found.start() < segment.start() || found.end() > segment.end()) continue;
                    int distance = found.end() <= keepStart ? keepStart - found.end()
                            : found.start() >= keepEnd ? found.start() - keepEnd : 0;
                    if (distance < closestDistance) {
                        closestDistance = distance;
                        closestStart = found.start();
                    }
                }
            }
            if (closestStart >= 0 && inKeptList(normalized, segment, closestStart, start, closestStart >= keepEnd)) return true;
        }
        return false;
    }

    /** "giữ nguyên quạt và đèn": the keep phrase covers every device joined by "và". */
    private boolean inKeptList(NormalizedText normalized, Segment segment, int closest, int target, boolean forward) {
        if (closest == target) return true;
        List<Occurrence> devices = new ArrayList<>();
        for (DeviceTerm term : DEVICE_TERMS) devices.addAll(occurrences(normalized, term));
        devices.removeIf(d -> d.start() < segment.start() || d.end() > segment.end()
                || (forward ? d.start() < closest : d.start() > closest));
        devices.sort((a, b) -> forward ? Integer.compare(a.start(), b.start()) : Integer.compare(b.start(), a.start()));
        List<RoomMention> rooms = findRooms(normalized);
        Occurrence previous = devices.isEmpty() ? null : devices.get(0);
        for (Occurrence next : devices) {
            if (next.start() == previous.start()) continue;
            Occurrence left = forward ? previous : next;
            Occurrence right = forward ? next : previous;
            if (right.start() >= left.end()) {
                StringBuilder gap = new StringBuilder(normalized.plain().substring(left.end(), right.start()));
                for (RoomMention room : rooms) {
                    for (int i = Math.max(room.start(), left.end()); i < Math.min(room.end(), right.start()); i++) {
                        gap.setCharAt(i - left.end(), ' ');
                    }
                }
                if (!gap.toString().matches("\\s*va\\s*")) return false;
            }
            if (next.start() == target) return true;
            previous = next;
        }
        return false;
    }

    private Segment actionSegment(NormalizedText normalized, int start, int end) {
        String text = normalized.plain();
        int left = 0;
        int right = text.length();
        Matcher breaks = CLAUSE_BREAK.matcher(text);
        while (breaks.find()) {
            if (breaks.end() <= start) left = Math.max(left, breaks.end());
            else if (breaks.start() >= end) {
                right = Math.min(right, breaks.start());
                break;
            }
        }

        Matcher connectors = CONNECTOR.matcher(text);
        while (connectors.find()) {
            if (connectors.start() < left || connectors.end() > right) continue;
            if (connectors.end() <= start && (hasActionVerb(normalized, connectors.end(), start)
                    || hasTrailingVerb(normalized, start, end, right))) {
                left = Math.max(left, connectors.end());
            } else if (connectors.start() >= end && hasActionVerb(normalized, connectors.end(), right)) {
                right = Math.min(right, connectors.start());
                break;
            }
        }
        return new Segment(left, Math.max(left, right));
    }

    /** "... và quạt phòng ngủ tắt đi": the verb directly follows this device and its room. */
    private boolean hasTrailingVerb(NormalizedText normalized, int start, int end, int right) {
        StringBuilder rest = new StringBuilder(normalized.plain().substring(end, Math.max(end, right)));
        Matcher connector = CONNECTOR.matcher(rest);
        if (connector.find()) rest.setLength(connector.start());
        // Blank the spans actually found, so overlapping names and "sảnh"/"hiên" are covered.
        for (RoomMention room : findRooms(normalized)) {
            for (int i = Math.max(room.start(), end); i < Math.min(room.end(), end + rest.length()); i++) {
                rest.setCharAt(i - end, ' ');
            }
        }
        Matcher verb = TRAILING_VERB.matcher(rest);
        if (!verb.lookingAt() || isMotion(normalized, end + verb.start(1))) return false;
        // "quạt phòng ngủ tắt điều hòa": the verb belongs to what follows it. The verb stays in the
        // checked clause so that "khóa cửa chính" reads as the door, not as a room name.
        Segment tail = new Segment(end + verb.start(1), end + rest.length());
        boolean light = normalized.plain().startsWith("den", start) || normalized.plain().startsWith("anh sang", start);
        return !hasDevice(normalized, findRooms(normalized), tail, light);
    }

    /** "chuyển động" is motion, not the verb "chuyển". */
    private boolean isMotion(NormalizedText text, int plainPosition) {
        String marked = text.marked().substring(text.plainToMarked(plainPosition));
        return marked.startsWith("chuyển động") || marked.startsWith("chuyen dong");
    }

    private boolean hasActionVerb(NormalizedText normalized, int start, int end) {
        if (start >= end) return false;
        if (lastVerb(normalized, start, end) != null) return true;
        String text = normalized.plain();
        return text.substring(start, end).matches("(?s).*\\bkeo\\b.*")
                && text.substring(start, Math.min(text.length(), end + 8)).matches("(?s).*\\brem\\b.*");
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

    private List<RoomMention> findRooms(NormalizedText text) {
        List<RoomMention> mentions = new ArrayList<>();
        ROOM_NAMES.forEach((normalized, room) -> {
            Matcher matcher = aliasPattern(normalized).matcher(text.plain());
            while (matcher.find()) {
                // "của nhà bếp" is possessive, not the front door.
                if (normalized.startsWith("cua ")
                        && text.marked().startsWith("của", text.plainToMarked(matcher.start()))) continue;
                // "cửa nhà vệ sinh" / "cửa nhà bếp" name the inner room, not the front door.
                if (normalized.equals("cua nha") && text.plain().substring(matcher.start())
                        .matches("(?s)^cua nha (?:tam|ve sinh|bep)\\b.*")) continue;
                // "rèm cửa chính" is a curtain, not the front door.
                if (normalized.startsWith("cua ") && followsCurtain(text.plain(), matcher.start())) continue;
                mentions.add(new RoomMention(matcher.start(), matcher.end(), room));
            }
        });
        // Bare "sanh" is accepted only when the whole suggestion is unaccented.
        String porchWords = text.marked().equals(text.raw()) ? "hiên|sảnh|sanh" : "hiên|sảnh";
        Matcher porch = Pattern.compile("(?<![\\p{L}])(?:" + porchWords + ")(?![\\p{L}])").matcher(text.marked());
        while (porch.find()) {
            mentions.add(new RoomMention(text.markedToPlain(porch.start()),
                    text.markedToPlain(porch.end()), "cửa nhà"));
        }
        // "rèm cửa sảnh" is a curtain: the entrance word does not choose the room.
        mentions.removeIf(mention -> mention.room().equals("cửa nhà")
                && text.plain().substring(0, mention.start()).matches("(?s).*\\brem cua (?:(?:chinh|ra vao|vao|tien) )*"));
        mentions.sort((a, b) -> Integer.compare(a.start(), b.start()));
        return mentions;
    }

    private List<String> targetsOf(NormalizedText normalized, List<RoomMention> rooms, String device,
                                   Occurrence found, String defaultRoom, Segment segment) {
        if (device.equals("door")) return List.of("cửa nhà");
        return roomsForPosition(normalized, rooms, found.start(), found.end(), defaultRoom, segment);
    }

    private List<String> roomsForPosition(NormalizedText normalized, List<RoomMention> rooms, int start, int end,
                                          String defaultRoom, Segment segment) {
        List<RoomMention> inside = rooms.stream()
                .filter(r -> r.start() >= segment.start() && r.end() <= segment.end()).toList();
        int closest = -1;
        int distance = Integer.MAX_VALUE;
        for (int i = 0; i < inside.size(); i++) {
            RoomMention room = inside.get(i);
            int currentDistance = end < room.start() ? room.start() - end : start > room.end() ? start - room.end() : 0;
            if (currentDistance < distance) {
                closest = i;
                distance = currentDistance;
            }
        }
        if (closest >= 0) {
            // "phòng khách và phòng bếp" targets both rooms.
            int from = closest;
            int to = closest;
            while (from > 0 && joinedByAnd(normalized, inside.get(from - 1), inside.get(from))) from--;
            while (to + 1 < inside.size() && joinedByAnd(normalized, inside.get(to), inside.get(to + 1))) to++;
            List<String> names = new ArrayList<>(inside.subList(from, to + 1).stream().map(RoomMention::room).toList());
            // "đèn phòng khách, phòng ngủ và phòng bếp"
            if (to == inside.size() - 1) names.addAll(listedRooms(normalized, rooms, segment.end()));
            return names.stream().distinct().toList();
        }
        List<String> neighbours = neighbourRooms(normalized, rooms, start, end);
        return neighbours.isEmpty() ? List.of(defaultRoom) : neighbours;
    }

    /** Rooms in the following comma clauses, as long as those clauses hold nothing but room names. */
    private List<String> listedRooms(NormalizedText normalized, List<RoomMention> rooms, int comma) {
        String text = normalized.plain();
        List<String> names = new ArrayList<>();
        while (comma < text.length() && text.charAt(comma) == ',') {
            Segment clause = clauseAt(text, comma + 1, comma + 1);
            int end = clause.end();
            Matcher connector = CONNECTOR.matcher(text).region(clause.start(), clause.end());
            while (connector.find()) {
                if (hasActionVerb(normalized, connector.end(), clause.end())) {
                    end = connector.start();
                    break;
                }
            }
            // "phòng ngủ: bật quạt" heads the next command.
            if (end == clause.end() && end < text.length() && text.charAt(end) == ':') break;
            StringBuilder rest = new StringBuilder(text.substring(clause.start(), end));
            List<String> found = new ArrayList<>();
            for (RoomMention room : rooms) {
                if (room.start() < clause.start() || room.end() > end) continue;
                found.add(room.room());
                for (int i = room.start(); i < room.end(); i++) rest.setCharAt(i - clause.start(), ' ');
            }
            if (found.isEmpty() || !rest.toString().matches(
                    "(?:\\s|\\b(?:va|ca|lan|cung|voi|luon|nua|o|khu|tang \\d+|X+ \\d+|di|nhe|ngay)\\b)*")) break;
            names.addAll(found);
            comma = end == clause.end() ? end : text.length();
        }
        return names;
    }

    private boolean joinedByAnd(NormalizedText normalized, RoomMention left, RoomMention right) {
        return right.start() >= left.end()
                && normalized.plain().substring(left.end(), right.start()).matches("\\s*va\\s*");
    }

    /** Rooms named by a room-only clause next to the command; the clause after it wins. */
    private List<String> neighbourRooms(NormalizedText normalized, List<RoomMention> rooms, int start, int end) {
        String text = normalized.plain();
        Segment clause = clauseAt(text, start, end);
        // A room on the far side of "và <verb>" belongs to the other command, so it does not block.
        Segment own = actionSegment(normalized, start, end);
        if (rooms.stream().anyMatch(r -> r.start() >= own.start() && r.end() <= own.end())) return List.of();
        List<Segment> neighbours = new ArrayList<>();
        int right = clause.end();
        // A room after this device in its own clause starts a list that belongs to that other command.
        if (right < text.length() && ROOM_SEPARATORS.indexOf(text.charAt(right)) >= 0
                && rooms.stream().noneMatch(r -> r.start() >= end && r.end() <= clause.end())) {
            neighbours.add(clauseAt(text, right + 1, right + 1));
        }
        int left = clause.start() - 1;
        if (left > 0 && ROOM_SEPARATORS.indexOf(text.charAt(left)) >= 0) neighbours.add(clauseAt(text, left, left));
        for (Segment other : neighbours) {
            List<String> names = rooms.stream().filter(r -> r.start() >= other.start() && r.end() <= other.end())
                    .map(RoomMention::room).distinct().toList();
            if (names.isEmpty()) continue;
            String part = text.substring(other.start(), other.end());
            if (USER_LOCATION.matcher(part).find() || KEEP_PHRASE.matcher(part).find()
                    || hasCurrentVerb(normalized, DEVICE_VERB, other)) continue;
            // "không phải phòng khách" excludes a room instead of naming it.
            if (Pattern.compile("(?<![\\p{L}])" + NEGATION + "(?![\\p{L}])")
                    .matcher(prefix(normalized, other.start(), other.end())).find()) continue;
            if (!hasDevice(normalized, rooms, other, false)) return names;
        }
        return List.of();
    }

    /** A verb that is not part of a state description such as "đang mở". */
    private boolean hasCurrentVerb(NormalizedText normalized, Pattern verbs, Segment clause) {
        Matcher matcher = verbs.matcher(normalized.plain()).region(clause.start(), clause.end());
        while (matcher.find()) {
            if (!isStateDescription(normalized, clause.start(), matcher.start())) return true;
        }
        return false;
    }

    private boolean hasDevice(NormalizedText normalized, List<RoomMention> rooms, Segment clause,
                              boolean ignoreLightModes) {
        for (DeviceTerm term : DEVICE_TERMS) {
            for (Occurrence found : occurrences(normalized, term)) {
                if (found.start() < clause.start() || found.end() > clause.end()) continue;
                if (skipOccurrence(normalized, rooms, term.device(), found.alias(), found.start(), found.end(), clause)) continue;
                if (ignoreLightModes && isLightMode(normalized, found.start(), clause)) continue;
                // "cửa nhà" without a door verb is a place, not the door itself.
                if (term.device().equals("door")
                        && rooms.stream().anyMatch(r -> r.start() == found.start() && r.room().equals("cửa nhà"))
                        && !hasCurrentVerb(normalized, DOOR_VERB, clause)) continue;
                return true;
            }
        }
        return false;
    }

    /** "đèn vàng ấm" or "đèn trắng" describes how a light should look; it is not another device. */
    private boolean isLightMode(NormalizedText normalized, int position, Segment clause) {
        if (LIGHT_MODE.matcher(normalized.plain()).region(position, clause.end()).lookingAt()) return true;
        Matcher white = WHITE_LAMP.matcher(normalized.plain()).region(position, clause.end());
        return white.lookingAt() && isWhite(normalized, white.start(1), clause.start(), clause.end());
    }

    /** Punctuation/conjunction clause, without splitting on "và" or "rồi". */
    private Segment clauseAt(String text, int start, int end) {
        int left = 0;
        int right = text.length();
        Matcher breaks = CLAUSE_BREAK.matcher(text);
        while (breaks.find()) {
            if (breaks.end() <= start) left = breaks.end();
            else if (breaks.start() >= end) {
                right = breaks.start();
                break;
            }
        }
        return new Segment(left, Math.max(left, right));
    }

    private List<String> targetRooms(List<RoomMention> mentions, String defaultRoom) {
        if (mentions.isEmpty()) return List.of(defaultRoom);
        return mentions.stream().map(mention -> mention.room()).distinct().toList();
    }

    private boolean isClearlyNoChange(NormalizedText text) {
        Matcher commands = NO_COMMAND.matcher(text.plain());
        boolean hasCommand = false;
        while (!hasCommand && commands.find()) {
            hasCommand = !isMotion(text, commands.start());
        }
        // Phrases are read from the unmasked text: "theo dõi" must still match.
        return !hasCommand && containsAny(text.raw(), "giu nguyen", "khong thay doi", "khong can dieu chinh",
                "khong can can thiep", "theo doi them", "tiep tuc theo doi", "giu trang thai hien tai",
                "khong co hanh dong cu the");
    }

    private boolean isMovieSuggestion(NormalizedText suggestion, SmartHomeOutput output) {
        int position = firstIndexOfAny(suggestion.plain(), "xem phim", "movie", "che do phim");
        if (position >= 0) return !movieCueCancelled(suggestion, position);
        NormalizedText reason = normalize(output.reason());
        int reasonPosition = firstIndexOfAny(reason.plain(), "xem phim", "movie", "che do phim");
        return reasonPosition >= 0 && !movieCueCancelled(reason, reasonPosition);
    }

    private boolean movieCueCancelled(NormalizedText text, int cuePosition) {
        Segment segment = actionSegment(text, cuePosition, cuePosition);
        return MOVIE_CANCEL.matcher(prefix(text, segment.start(), cuePosition)).find();
    }

    private boolean isRestSuggestion(NormalizedText suggestion, SmartHomeOutput output) {
        Boolean spoken = restCue(suggestion);
        if (spoken != null) return spoken;
        if (normalize(output.contextLabel()).plain().contains("nghi_ngoi_ngu_nghi")) return true;
        NormalizedText reason = normalize(output.reason());
        return Boolean.TRUE.equals(restCue(reason)) || reason.plain().contains("chuan bi ngu");
    }

    /** null: no rest phrase; false: every occurrence is negated. */
    private Boolean restCue(NormalizedText text) {
        Matcher matcher = REST_CUE.matcher(text.plain());
        Boolean result = null;
        while (matcher.find()) {
            if (!REST_CANCEL.matcher(prefix(text, 0, matcher.start())).find()) return true;
            result = false;
        }
        return result;
    }

    private boolean isCoolingSuggestion(NormalizedText suggestion, SmartHomeOutput output) {
        NormalizedText reason = normalize(output.reason());
        List<Integer> cues = cuePositions(suggestion, reason);
        if (!cues.isEmpty()) return cues.stream().anyMatch(position -> !isCoolingNegated(suggestion, position));
        Matcher matcher = Pattern.compile("phong qua nong|cam giac nong|giam nhiet|lam mat").matcher(reason.plain());
        while (matcher.find()) if (!isCoolingNegated(reason, matcher.start())) return true;
        return false;
    }

    private List<Integer> cuePositions(NormalizedText suggestion, NormalizedText reason) {
        List<Integer> positions = new ArrayList<>();
        Matcher cues = COOLING_CUE.matcher(suggestion.plain());
        while (cues.find()) positions.add(cues.start());
        if (HEAT_INTENT.matcher(suggestion.plain()).find() || HEAT_INTENT.matcher(reason.plain()).find()) {
            Matcher raise = AC_RAISE_CUE.matcher(suggestion.plain());
            while (raise.find()) positions.add(raise.start());
        }
        positions.sort(Integer::compare);
        return positions;
    }

    /** Non-negated cooling cues in the suggestion. */
    private List<Integer> coolingCues(NormalizedText suggestion, SmartHomeOutput output) {
        return cuePositions(suggestion, normalize(output.reason())).stream()
                .filter(position -> !isCoolingNegated(suggestion, position)).toList();
    }

    private boolean isCoolingNegated(NormalizedText text, int position) {
        return NEGATION_SUFFIX.matcher(prefix(text, 0, position)).find();
    }

    private boolean coolingPositionInSegment(NormalizedText text, SmartHomeOutput output, Segment segment) {
        return coolingCues(text, output).stream()
                .anyMatch(position -> position >= segment.start() && position < segment.end());
    }

    private boolean hasAlternative(String text) {
        return Pattern.compile("\\bhoac\\b").matcher(text).find();
    }

    private List<String> coolingRooms(NormalizedText normalized, List<RoomMention> rooms, int cue, String defaultRoom) {
        Segment segment = actionSegment(normalized, cue, cue);
        List<String> targets = rooms.stream().filter(room -> room.start() >= segment.start() && room.end() <= segment.end())
                .map(RoomMention::room).distinct().toList();
        if (targets.isEmpty()) targets = neighbourRooms(normalized, rooms, cue, cue);
        return targets.isEmpty() ? List.of(defaultRoom) : targets;
    }

    private List<String> movieRooms(NormalizedText normalized, List<RoomMention> rooms, String defaultRoom) {
        String text = normalized.plain();
        int position = firstIndexOfAny(text, "xem phim", "movie", "che do phim");
        if (position < 0) return List.of(defaultRoom);
        return roomsForPosition(normalized, rooms, position, position, defaultRoom,
                actionSegment(normalized, position, position));
    }

    private boolean isNegated(NormalizedText text, int segmentStart, int verbPosition) {
        return NEGATION_SUFFIX.matcher(prefix(text, segmentStart, verbPosition)).find();
    }

    private VerbMatch lastVerb(NormalizedText normalized, int from, int to) {
        Matcher matcher = ACTION_VERB.matcher(normalized.plain()).region(from, to);
        VerbMatch last = null;
        while (matcher.find()) {
            if (!isMotion(normalized, matcher.start())) last = new VerbMatch(matcher.group(1), matcher.start() - from);
        }
        return last;
    }

    private int firstIndexOfAny(String text, String... fragments) {
        int first = Integer.MAX_VALUE;
        for (String fragment : fragments) {
            int position = text.indexOf(fragment);
            if (position >= 0) first = Math.min(first, position);
        }
        return first == Integer.MAX_VALUE ? -1 : first;
    }

    private Pattern aliasPattern(String alias) {
        return Pattern.compile("(?<![a-z])" + Pattern.quote(alias) + "(?![a-z])");
    }

    private String supported(String room, String device, String state) {
        return MqttService.isAllowedCommand(room, device, state) ? state : null;
    }

    private boolean containsAny(String text, String... fragments) {
        for (String fragment : fragments) if (text.contains(fragment)) return true;
        return false;
    }

    private boolean supports(String room, String device) {
        return MqttService.ROOM_DEVICE_STATES.getOrDefault(room, Map.of()).containsKey(device);
    }

    private String key(String room, String device) { return room + "/" + device; }

    private String blankContrasted(String marked) {
        StringBuilder result = new StringBuilder(marked);
        Matcher contrast = CONTRAST.matcher(marked);
        while (contrast.find()) {
            // "tốt hơn là tắt đèn" recommends; "bật quạt hơn là bật điều hòa" compares.
            if (contrast.group().startsWith("h") && !followsCommand(marked, contrast.start())) continue;
            Matcher stop = CONTRAST_END.matcher(marked).region(contrast.end(), marked.length());
            int to = marked.length();
            while (stop.find()) {
                // "chứ không nên tắt": a connective right after the contrast does not end it.
                if (Character.isLetter(stop.group().charAt(0))
                        && marked.substring(contrast.end(), stop.start()).matches("\\s*(?:phải\\s*)?")) continue;
                to = stop.start();
                break;
            }
            for (int i = contrast.start(); i < to; i++) result.setCharAt(i, ' ');
        }
        return result.toString();
    }

    private boolean followsCommand(String marked, int position) {
        String before = marked.substring(0, position);
        Matcher stop = CONTRAST_END.matcher(before);
        int from = 0;
        while (stop.find()) from = stop.end();
        return MARKED_COMMAND.matcher(before.substring(from)).find();
    }

    private NormalizedText normalize(String text) {
        String marked = text == null ? "" : Normalizer.normalize(text, Normalizer.Form.NFC)
                .toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").trim();
        // Blank "(vị trí hiện tại: phòng ngủ)" so it adds no room, device or clause break.
        marked = PARENTHESES.matcher(marked).replaceAll(note -> LOCATION_NOTE.matcher(fold(note.group())).find()
                ? " ".repeat(note.group().length()) : Matcher.quoteReplacement(note.group()));
        marked = blankContrasted(marked);
        StringBuilder plain = new StringBuilder(marked.length());
        List<Integer> plainToMarked = new ArrayList<>();
        List<Integer> markedToPlain = new ArrayList<>();
        for (int markedIndex = 0; markedIndex < marked.length();) {
            int codePoint = marked.codePointAt(markedIndex);
            String original = new String(Character.toChars(codePoint));
            String folded = fold(original);
            int plainStart = plain.length();
            plain.append(folded);
            for (int i = 0; i < folded.length(); i++) plainToMarked.add(markedIndex);
            for (int i = 0; i < Character.charCount(codePoint); i++) markedToPlain.add(plainStart);
            markedIndex += Character.charCount(codePoint);
        }
        String raw = plain.toString();
        boolean accented = !marked.equals(raw);
        Matcher words = Pattern.compile("\\p{L}+").matcher(marked);
        while (words.find()) {
            String word = words.group();
            // Unaccented "con" inside an accented sentence is "con", not the break word "còn".
            if (!FALSE_HOMOPHONES.contains(word) && !(accented && (word.equals("con") || word.equals("nhung")))) continue;
            int from = markedToPlain.get(words.start());
            int to = words.end() < markedToPlain.size() ? markedToPlain.get(words.end()) : plain.length();
            for (int i = from; i < to; i++) plain.setCharAt(i, 'X');
        }
        return new NormalizedText(marked, plain.toString(), raw, plainToMarked.stream().mapToInt(Integer::intValue).toArray(),
                markedToPlain.stream().mapToInt(Integer::intValue).toArray());
    }

    private String fold(String text) {
        return Normalizer.normalize(text, Normalizer.Form.NFD).replaceAll("\\p{M}+", "").replace("đ", "d");
    }

    private record WholeHouse(boolean power, boolean lights, Set<String> excluded, NormalizedText remaining) {}
    private record DeviceTerm(String device, List<String> aliases) {}
    private record Occurrence(String alias, int start, int end) {}
    private record RoomMention(int start, int end, String room) {}
    private record AlternativeRange(int start, int end) {}
    private record Segment(int start, int end) {}
    private record VerbMatch(String value, int start) {}
    private record NormalizedText(String marked, String plain, String raw, int[] plainToMarkedIndexes, int[] markedToPlainIndexes) {
        private int plainToMarked(int index) {
            if (plainToMarkedIndexes.length == 0) return 0;
            if (index >= plainToMarkedIndexes.length) return marked.length();
            return plainToMarkedIndexes[Math.max(0, index)];
        }

        private int markedToPlain(int index) {
            if (markedToPlainIndexes.length == 0) return 0;
            if (index >= markedToPlainIndexes.length) return plain.length();
            return markedToPlainIndexes[Math.max(0, index)];
        }
    }
}