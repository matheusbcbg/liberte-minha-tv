package io.freemytv;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class HdmiPresetsTest {
    private static int assertions;

    private static void check(boolean condition, String reason) {
        assertions++;
        if (!condition) throw new AssertionError(reason);
    }

    private static void same(Object actual, Object expected, String reason) {
        check(expected == null ? actual == null : expected.equals(actual),
                reason + ": expected " + expected + " but was " + actual);
    }

    public static void main(String[] args) {
        // 1. Full 12-preset catalog + generic fallback asset.
        List<HdmiPresets.Preset> all = HdmiPresets.all();
        same(all.size(), 12, "catalog has 12 presets");
        String[] expectedIds = {
            "ps5", "switch2", "switch1", "xbox", "pc", "steam_deck",
            "apple_tv", "streaming", "soundbar", "cable", "mac", "console"
        };
        for (String id : expectedIds) {
            HdmiPresets.Preset p = HdmiPresets.byId(id);
            check(p != null, "preset exists: " + id);
            same(p.id, id, "preset id matches");
            check(p.label != null && !p.label.isEmpty(), "preset has label: " + id);
            check(p.fallbackSymbol != null && !p.fallbackSymbol.isEmpty(), "preset has fallback symbol: " + id);
            check((p.accentColor & 0xFF000000) == 0xFF000000, "preset has opaque accent color: " + id);
            check(p.tokens != null && p.tokens.length > 0, "preset has match tokens: " + id);
        }
        same(HdmiPresets.GENERIC_ASSET, "hdmi", "generic asset fallback");
        check(HdmiPresets.byId(null) == null, "null id returns null");
        check(HdmiPresets.byId("unknown_device") == null, "unknown id returns null");

        // 2. Ordered match(label): Switch 2 MUST beat Switch 1; brand/device keywords match accurately.
        same(HdmiPresets.match("Nintendo Switch 2").id, "switch2", "Nintendo Switch 2 -> switch2");
        same(HdmiPresets.match("Switch 2").id, "switch2", "Switch 2 -> switch2");
        same(HdmiPresets.match("switch2").id, "switch2", "switch2 -> switch2");
        same(HdmiPresets.match("NINTENDO SWITCH 2 Dock").id, "switch2", "case-insensitive Switch 2");
        same(HdmiPresets.match("Nintendo Switch").id, "switch1", "Nintendo Switch -> switch1");
        same(HdmiPresets.match("Switch OLED").id, "switch1", "Switch OLED -> switch1");
        same(HdmiPresets.match("PS5").id, "ps5", "PS5 -> ps5");
        same(HdmiPresets.match("PlayStation 5").id, "ps5", "PlayStation 5 -> ps5");
        same(HdmiPresets.match("PlayStation 4 Pro").id, "ps5", "PS4 -> ps5");
        same(HdmiPresets.match("Windows PC").id, "pc", "Windows PC -> pc");
        same(HdmiPresets.match("PC").id, "pc", "PC -> pc");
        same(HdmiPresets.match("Desktop").id, "pc", "Desktop -> pc");
        same(HdmiPresets.match("Xbox Series X").id, "xbox", "Xbox Series X -> xbox");
        same(HdmiPresets.match("Steam Deck").id, "steam_deck", "Steam Deck -> steam_deck");
        same(HdmiPresets.match("Apple TV 4K").id, "apple_tv", "Apple TV 4K -> apple_tv");
        same(HdmiPresets.match("Chromecast with Google TV").id, "streaming", "Chromecast -> streaming");
        same(HdmiPresets.match("JBL Soundbar").id, "soundbar", "Soundbar -> soundbar");
        same(HdmiPresets.match("HDMI eARC").id, "soundbar", "eARC -> soundbar");
        same(HdmiPresets.match("Claro TV Decoder").id, "cable", "Decoder -> cable");
        same(HdmiPresets.match("Mac mini").id, "mac", "Mac mini -> mac");
        same(HdmiPresets.match("Retro Console").id, "console", "Retro Console -> console");

        // Non-matching / word-boundary safety.
        check(HdmiPresets.match(null) == null, "null label -> null");
        check(HdmiPresets.match("") == null, "empty label -> null");
        check(HdmiPresets.match("HDMI 1") == null, "generic HDMI 1 -> null");
        check(HdmiPresets.match("HDMI 4") == null, "generic HDMI 4 -> null");
        check(HdmiPresets.match("Macro Lens") == null, "Macro must not match mac");
        check(HdmiPresets.match("Arcade") == null, "Arcade must not match arc/soundbar");
        check(HdmiPresets.match("Specs") == null, "Specs must not match pc");

        // 3. Label precedence: savedCustomName > savedPreset > tvCustomLabel > cecLabel > "HDMI " + portNumber.
        same(HdmiPresets.resolveLabel("Sala PS5", "switch2", "Nintendo Switch 2", "TV Game", "Xbox", 1),
                "Sala PS5", "custom name wins over everything");
        same(HdmiPresets.resolveLabel("   ", "pc", "PC com Windows", "TV Input", "PS5", 2),
                "PC com Windows", "resolved preset label wins over TV custom & CEC");
        same(HdmiPresets.resolveLabel(null, "ps5", null, "TV Input", "Xbox", 1),
                "PlayStation 5", "preset default label used when resolvedPresetLabel is null");
        same(HdmiPresets.resolveLabel(null, null, null, "Meu Console", "Xbox", 2),
                "Meu Console", "tvCustomLabel wins over cecLabel");
        same(HdmiPresets.resolveLabel(null, "", null, "  ", "PlayStation 5", 3),
                "PlayStation 5", "cecLabel wins over HDMI port number");
        same(HdmiPresets.resolveLabel(null, null, null, null, null, 2),
                "HDMI 2", "unconfigured falls back to HDMI n");
        same(HdmiPresets.resolveLabel("", "nonexistent", null, "", "", 4),
                "HDMI 4", "unknown preset falls back to HDMI n");

        // 4. Asset resolution precedence: savedPresetId > match(tvCustomLabel) > (connected ? match(cecLabel) : null) > "hdmi".
        same(HdmiPresets.resolveAssetId("switch2", "PlayStation 5", "Xbox", false),
                "switch2", "saved preset wins even when disconnected");
        same(HdmiPresets.resolveAssetId(null, "Windows PC", "Xbox", false),
                "pc", "tvCustomLabel match works even when disconnected");
        same(HdmiPresets.resolveAssetId(null, null, "PlayStation 5", true),
                "ps5", "cecLabel match applies when connected");
        same(HdmiPresets.resolveAssetId(null, null, "PlayStation 5", false),
                "hdmi", "cecLabel ignored when disconnected");
        same(HdmiPresets.resolveAssetId(null, "HDMI 1", "HDMI 1", true),
                "hdmi", "unrecognized connected port uses generic hdmi asset");
        same(HdmiPresets.resolveAssetId("unknown", null, null, false),
                "hdmi", "unknown preset without match uses generic hdmi asset");

        // 5. Percent-escaped encodeMap / decodeMap round-trips and corrupt resilience.
        Map<String, String> original = new LinkedHashMap<>();
        original.put("input:com.mediatek.tvinput/.hdmi.HDMIInputService/HW15", "ps5");
        original.put("input:odd/id:with,special=chars%and|pipes", "Sala / TV: 100%, A=B|C");
        original.put("input:unicode", "Videogame do Matheus 🎮");
        original.put("input:multiline", "Line1\nLine2\r");
        String encoded = HdmiPresets.encodeMap(original);
        check(encoded != null && !encoded.isEmpty(), "encoded map is non-empty");
        Map<String, String> decoded = HdmiPresets.decodeMap(encoded);
        same(decoded, original, "encodeMap/decodeMap round-trip");

        check(HdmiPresets.decodeMap(null).isEmpty(), "decodeMap(null) is empty");
        check(HdmiPresets.decodeMap("").isEmpty(), "decodeMap(\"\") is empty");
        check(HdmiPresets.decodeMap(",,,=bad,bad%zz=x").isEmpty(), "corrupt-only map returns empty");
        Map<String, String> partial = HdmiPresets.decodeMap("goodKey=ps5,brokenNoEquals,bad%2=x,otherKey=switch2");
        same(partial.size(), 2, "corrupt entries skipped while valid entries kept");
        same(partial.get("goodKey"), "ps5", "valid entry 1 preserved");
        same(partial.get("otherKey"), "switch2", "valid entry 2 preserved");
        same(HdmiPresets.encodeMap(new LinkedHashMap<String, String>()), "", "empty map encodes to empty string");

        // 6. Menu scroll window math (scrollForFocus).
        same(HdmiPresets.scrollForFocus(0, 0, 15, 10), 0, "focus 0 stays at top 0");
        same(HdmiPresets.scrollForFocus(9, 0, 15, 10), 0, "focus 9 fits inside [0..9]");
        same(HdmiPresets.scrollForFocus(10, 0, 15, 10), 1, "focus 10 scrolls down to [1..10]");
        same(HdmiPresets.scrollForFocus(14, 1, 15, 10), 5, "focus 14 jumps to bottom window [5..14]");
        same(HdmiPresets.scrollForFocus(5, 5, 15, 10), 5, "focus at currentTop stays");
        same(HdmiPresets.scrollForFocus(4, 5, 15, 10), 4, "focus above currentTop scrolls up");
        same(HdmiPresets.scrollForFocus(2, 10, 15, 10), 2, "over-scrolled currentTop clamped and adjusted");
        same(HdmiPresets.scrollForFocus(7, 3, 8, 10), 0, "totalRows <= maxVisible always returns 0");
        same(HdmiPresets.scrollForFocus(-2, 4, 15, 10), 0, "negative focus clamped to 0");
        same(HdmiPresets.scrollForFocus(99, 0, 15, 10), 5, "oversized focus clamped to last window");
        same(HdmiPresets.scrollForFocus(0, 0, 0, 10), 0, "empty rows returns 0");

        System.out.println("HdmiPresets: " + assertions + " assertions passed");
    }
}
