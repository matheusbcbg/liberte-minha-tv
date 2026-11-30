package io.freemytv;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Curated HDMI device & console presets, keyword auto-matching, label/asset precedence,
 * map serialization and menu scroll math. Pure Java (zero android.* or org.json.* imports).
 */
final class HdmiPresets {
    private HdmiPresets() {}

    static final String GENERIC_ASSET = "hdmi";

    static final class Preset {
        final String id;
        final String label;
        final boolean localizable;
        final int accentColor;
        final String fallbackSymbol;
        final String[] tokens;

        Preset(String id, String label, boolean localizable, int accentColor, String fallbackSymbol, String... tokens) {
            this.id = id;
            this.label = label;
            this.localizable = localizable;
            this.accentColor = accentColor;
            this.fallbackSymbol = fallbackSymbol;
            this.tokens = tokens;
        }
    }

    // Order matters for match(): specific models (e.g. switch2) precede broader ones (switch1, console).
    private static final List<Preset> PRESETS = Collections.unmodifiableList(Arrays.asList(
        new Preset("ps5", "PlayStation 5", false, 0xFF0070D1, "gamepad",
                "ps5", "playstation 5", "playstation", "ps4", "ps3", "dualsense"),
        new Preset("switch2", "Nintendo Switch 2", false, 0xFFE60012, "gamepad",
                "nintendo switch 2", "nintendo switch-2", "switch 2", "switch-2", "switch2"),
        new Preset("switch1", "Nintendo Switch", false, 0xFFE60012, "gamepad",
                "nintendo switch", "switch oled", "switch lite", "switch 1", "switch"),
        new Preset("xbox", "Xbox", false, 0xFF107C10, "gamepad",
                "xbox series x", "xbox series s", "xbox one", "xbox 360", "series x", "series s", "xbox"),
        new Preset("pc", "Windows PC", true, 0xFF0078D4, "tv",
                "windows pc", "windows", "pc", "desktop", "computer", "computador", "htpc", "laptop", "notebook", "gpu", "nvidia", "amd", "geforce"),
        new Preset("steam_deck", "Steam Deck", false, 0xFF1A9FFF, "gamepad",
                "steam deck", "steamdeck", "steamos", "rog ally", "legion go"),
        new Preset("apple_tv", "Apple TV", false, 0xFF8E8E93, "play",
                "apple tv", "appletv"),
        new Preset("streaming", "Streaming Stick", true, 0xFF5E5CE6, "play",
                "nvidia shield", "chromecast", "fire tv", "firetv", "roku", "shield", "mi box", "tv box", "tvbox", "google tv", "android tv", "stick", "streaming"),
        new Preset("soundbar", "Soundbar / Audio", true, 0xFFFF9F0A, "speaker",
                "soundbar", "sound bar", "receiver", "denon", "yamaha", "marantz", "onkyo", "bose", "sonos", "jbl", "audio", "home theater", "earc", "arc"),
        new Preset("cable", "TV Decoder", true, 0xFF30B0C7, "tv",
                "cable", "set-top", "decoder", "decodificador", "tuner", "sky", "claro", "vivo", "iptv"),
        new Preset("mac", "Mac", false, 0xFF64D2FF, "tv",
                "macbook", "imac", "mac mini", "mac studio", "mac"),
        new Preset("console", "Game Console", true, 0xFFBF5AF2, "gamepad",
                "wii u", "wii", "super nintendo", "nintendo entertainment system", "snes", "nintendo 64", "n64", "gamecube", "nes", "console", "game", "retro", "atari", "sega")
    ));

    private static final Map<String, Preset> BY_ID;
    static {
        Map<String, Preset> m = new LinkedHashMap<>();
        for (Preset p : PRESETS) m.put(p.id, p);
        BY_ID = Collections.unmodifiableMap(m);
    }

    static List<Preset> all() {
        return PRESETS;
    }

    static Preset byId(String id) {
        if (id == null || id.isEmpty()) return null;
        return BY_ID.get(id);
    }

    static Preset match(String label) {
        if (label == null) return null;
        String lower = label.trim().toLowerCase(Locale.ROOT);
        if (lower.isEmpty()) return null;
        if (containsToken(lower, "nvidia shield") || containsToken(lower, "shield")) {
            return byId("streaming");
        }
        for (Preset p : PRESETS) {
            for (String token : p.tokens) {
                if (containsToken(lower, token)) return p;
            }
        }
        if (containsToken(lower, "nintendo")) return byId("switch1");
        return null;
    }

    private static boolean containsToken(String text, String token) {
        int from = 0;
        int len = token.length();
        while (from <= text.length() - len) {
            int idx = text.indexOf(token, from);
            if (idx < 0) return false;
            boolean leftOk = idx == 0 || !Character.isLetterOrDigit(text.charAt(idx - 1));
            int end = idx + len;
            boolean rightOk = end == text.length() || !Character.isLetterOrDigit(text.charAt(end));
            if (leftOk && rightOk) return true;
            from = idx + 1;
        }
        return false;
    }

    static String resolveLabel(String savedCustomName, String savedPresetId, String resolvedPresetLabel,
                               String tvCustomLabel, String cecLabel, int portNumber) {
        String custom = trimToNull(savedCustomName);
        if (custom != null) return custom;
        Preset saved = byId(savedPresetId);
        if (saved != null) {
            String presetLabel = trimToNull(resolvedPresetLabel);
            return presetLabel != null ? presetLabel : saved.label;
        }
        String tvCustom = trimToNull(tvCustomLabel);
        if (tvCustom != null) return tvCustom;
        String cec = trimToNull(cecLabel);
        if (cec != null) return cec;
        return "HDMI " + Math.max(1, portNumber);
    }

    static String resolveAssetId(String savedPresetId, String tvCustomLabel, String cecLabel, boolean connected) {
        return resolveAssetId(savedPresetId, null, tvCustomLabel, cecLabel, connected);
    }

    static String resolveAssetId(String savedPresetId, String savedCustomName, String tvCustomLabel,
                                 String cecLabel, boolean connected) {
        Preset saved = byId(savedPresetId);
        if (saved != null) return saved.id;
        Preset fromSavedName = match(savedCustomName);
        if (fromSavedName != null) return fromSavedName.id;
        Preset fromCustom = match(tvCustomLabel);
        if (fromCustom != null) return fromCustom.id;
        if (connected) {
            Preset fromCec = match(cecLabel);
            if (fromCec != null) return fromCec.id;
        }
        return GENERIC_ASSET;
    }

    static int scrollForFocus(int focus, int currentTop, int totalRows, int maxVisible) {
        if (totalRows <= 0 || maxVisible <= 0 || totalRows <= maxVisible) return 0;
        int f = Math.max(0, Math.min(totalRows - 1, focus));
        int top = Math.max(0, Math.min(totalRows - maxVisible, currentTop));
        if (f < top) top = f;
        else if (f >= top + maxVisible) top = f - maxVisible + 1;
        return top;
    }

    static String encodeMap(Map<String, String> map) {
        if (map == null || map.isEmpty()) return "";
        StringBuilder b = new StringBuilder();
        for (Map.Entry<String, String> e : map.entrySet()) {
            String k = e.getKey(), v = e.getValue();
            if (k == null || k.isEmpty() || v == null) continue;
            if (b.length() > 0) b.append(',');
            b.append(escape(k)).append('=').append(escape(v));
        }
        return b.toString();
    }

    static Map<String, String> decodeMap(String raw) {
        Map<String, String> out = new LinkedHashMap<>();
        if (raw == null || raw.isEmpty()) return out;
        int start = 0;
        for (int i = 0; i <= raw.length(); i++) {
            if (i == raw.length() || raw.charAt(i) == ',') {
                String entry = raw.substring(start, i);
                start = i + 1;
                if (entry.isEmpty()) continue;
                int eq = entry.indexOf('=');
                if (eq <= 0) continue;
                try {
                    String k = unescape(entry.substring(0, eq));
                    String v = unescape(entry.substring(eq + 1));
                    if (!k.isEmpty()) out.put(k, v);
                } catch (IllegalArgumentException ignored) {
                    // Corrupt entry skipped so remaining valid entries survive.
                }
            }
        }
        return out;
    }

    private static String escape(String s) {
        StringBuilder b = null;
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            String rep = ch == '%' ? "%25" : ch == ',' ? "%2C" : ch == '=' ? "%3D"
                    : ch == '|' ? "%7C" : ch == ':' ? "%3A" : ch == '\n' ? "%0A"
                    : ch == '\r' ? "%0D" : null;
            if (rep == null) {
                if (b != null) b.append(ch);
                continue;
            }
            if (b == null) b = new StringBuilder(s.length() + 8).append(s, 0, i);
            b.append(rep);
        }
        return b == null ? s : b.toString();
    }

    private static String unescape(String s) {
        if (s.indexOf('%') < 0) return s;
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch != '%') {
                b.append(ch);
                continue;
            }
            if (i + 2 >= s.length()) throw new IllegalArgumentException("escape");
            int hi = Character.digit(s.charAt(i + 1), 16), lo = Character.digit(s.charAt(i + 2), 16);
            if (hi < 0 || lo < 0) throw new IllegalArgumentException("escape");
            b.append((char) (hi * 16 + lo));
            i += 2;
        }
        return b.toString();
    }

    private static String trimToNull(String s) {
        if (s == null) return null;
        String t = s.trim();
        return t.isEmpty() ? null : t;
    }
}
