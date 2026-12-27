package org.onyx.einkcenter.note3;

import android.content.Context;
import android.content.SharedPreferences;
import android.provider.Settings;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;

/** Note 3 E-ink backend: mode/command files, frontlight sysfs, shared prefs. */
final class EinkBackend {
    static final String CONFIG_DIR = "/data/misc/note3-eink";
    static final String MODE_FILE = CONFIG_DIR + "/mode";
    static final String COMMAND_FILE = CONFIG_DIR + "/command";
    static final String PEN_FILE = CONFIG_DIR + "/pen";
    static final String BR_FILE = CONFIG_DIR + "/frontlight_br";
    static final String CT_FILE = CONFIG_DIR + "/frontlight_ct";
    static final String PAGE_REFRESH_FILE = CONFIG_DIR + "/page_refresh";
    static final int PAGE_REFRESH_DEFAULT = 10;
    static final int PAGE_REFRESH_MAX = 100;
    static final String BR_NODE = "/sys/class/backlight/onyx_bl_br/brightness";
    static final String CT_NODE = "/sys/class/backlight/onyx_bl_ct/brightness";
    static final int BR_MAX = 28;
    static final int CT_MAX = 24;
    /** Settings.System key for the warm frontlight channel (0..CT_MAX). */
    static final String SETTING_WARM = "note3_frontlight_warm";

    static final String[] MODES = {"quality", "regal", "balanced", "fast", "xmode", "du", "a2"};
    static final String[] MODE_LABELS = {"Quality", "Regal", "Balanced", "Fast", "XMode", "DU", "A2"};
    // Default full-refresh page count per refresh mode (0 = auto/always for GC16).
    static final int[] DEFAULT_MODE_PAGE_REFRESH = {0, 20, 15, 15, 20, 10, 10};
    static final String[] MODE_HINTS = {
            "Full GC16 every change. Crisp, slow (16-gray Bayer).",
            "GLD16. Smooth 16-gray gradients, no flash.",
            "AUTO (255), partial updates, 16-gray Bayer.",
            "GL16. Fast gray update, 16-gray Bayer.",
            "Wave 11, no dither. Auto Regal settle when idle.",
            "DU. Crisp B/W, auto contrast 133, Regal settle.",
            "A2 (wave 4). Fastest B/W, auto contrast 133, Regal settle.",
    };
    // Tokens after the mode word: flags temp wave scheme dither gamma contrast.
    // -1 lets EinkEpdSink choose the verified per-mode dither/gamma/contrast automatically.
    static final String DEFAULT_TAIL = "0x20000 40 -1 1 -1 -1 -1";

    static final String PREFS = "eink_note3";
    static final String KEY_BUBBLE = "bubble_enabled";
    static final String KEY_PEN_ENABLED = "pen_enabled";
    static final String KEY_BUBBLE_X = "bubble_x";
    static final String KEY_BUBBLE_Y = "bubble_y";
    static final String KEY_SLEEP = "sleep_enabled";
    static final String KEY_SLEEP_CYCLE = "sleep_cycle";
    static final String KEY_SLEEP_INDEX = "sleep_index";
    static final String KEY_SLEEP_LIST = "sleep_list";
    static final String KEY_SLEEP_VER = "sleep_ver";
    static final String KEY_SLEEP_STYLE = "sleep_style"; // "photo" or "info"
    static final String KEY_BACK_ENABLED = "back_enabled";
    static final String KEY_BACK_SINGLE = "back_single";
    static final String KEY_BACK_DOUBLE = "back_double";
    static final String KEY_BACK_LONG = "back_long";
    static final String KEY_PAGE_REFRESH = "page_refresh";
    static final String KEY_MODE_PAGE_REFRESH_PREFIX = "page_refresh_mode_";
    static final String KEY_GLOBAL_MODE = "global_mode";
    static final String KEY_SYSTEM_UI_MODE = "system_ui_mode";
    static final String APP_MODE_PREFIX = "app_mode_";
    static final String APP_PEN_PREFIX = "app_pen_";
    static final String PEN_ON_LINE = "1 0x60000 0\n";
    static final String PEN_OFF_LINE = "0 0x60000 0\n";

    private EinkBackend() {}

    static SharedPreferences prefs(Context c) {
        Context de = c.createDeviceProtectedStorageContext();
        return de.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static String sleepStyle(Context c) {
        return prefs(c).getString(KEY_SLEEP_STYLE, "photo");
    }

    static void setSleepStyle(Context c, String style) {
        prefs(c).edit().putString(KEY_SLEEP_STYLE, style).apply();
    }

    static boolean isMode(String mode) {
        if (mode == null) return false;
        for (String m : MODES) if (m.equals(mode)) return true;
        return false;
    }

    /** Default mode for apps without a per-app profile. Migrates from the mode file. */
    static String globalMode(Context c) {
        String mode = prefs(c).getString(KEY_GLOBAL_MODE, null);
        if (isMode(mode)) return mode;
        mode = currentMode();
        prefs(c).edit().putString(KEY_GLOBAL_MODE, mode).apply();
        return mode;
    }

    static void setGlobalMode(Context c, String mode) {
        if (!isMode(mode)) return;
        prefs(c).edit().putString(KEY_GLOBAL_MODE, mode).apply();
    }

    /** Fast mode used transiently for System UI (QS, Notification Shade, Volume, Recents). Empty = same as app. */
    static String systemUiMode(Context c) {
        String mode = prefs(c).getString(KEY_SYSTEM_UI_MODE, "a2");
        if (mode == null || mode.isEmpty()) return null;
        return isMode(mode) ? mode : "a2";
    }

    static void setSystemUiMode(Context c, String mode) {
        SharedPreferences.Editor ed = prefs(c).edit();
        if (mode == null || mode.isEmpty()) {
            ed.putString(KEY_SYSTEM_UI_MODE, "");
        } else if (isMode(mode)) {
            ed.putString(KEY_SYSTEM_UI_MODE, mode);
        } else {
            return;
        }
        ed.apply();
    }

    /** Per-app override, or null when the app follows the default mode. */
    static String appMode(Context c, String pkg) {
        if (pkg == null || pkg.isEmpty()) return null;
        String mode = prefs(c).getString(APP_MODE_PREFIX + pkg, null);
        return isMode(mode) ? mode : null;
    }

    static void setAppMode(Context c, String pkg, String mode) {
        if (pkg == null || pkg.isEmpty()) return;
        SharedPreferences.Editor ed = prefs(c).edit();
        if (mode == null) {
            ed.remove(APP_MODE_PREFIX + pkg);
        } else if (isMode(mode)) {
            ed.putString(APP_MODE_PREFIX + pkg, mode);
        } else {
            return;
        }
        ed.apply();
    }

    /** Master low-latency raw pen switch (floating panel toggle). */
    static boolean penEnabled(Context c) {
        return prefs(c).getBoolean(KEY_PEN_ENABLED, true);
    }

    static void setPenEnabled(Context c, boolean enabled) {
        prefs(c).edit().putBoolean(KEY_PEN_ENABLED, enabled).apply();
    }

    /** Per-app raw 1-bit fast-ink pen preview (defaults ON for every app; can be turned off per app). */
    static boolean appPenEnabled(Context c, String pkg) {
        if (pkg == null || pkg.isEmpty()) return false;
        SharedPreferences p = prefs(c);
        if (p.contains(APP_PEN_PREFIX + pkg)) {
            return p.getBoolean(APP_PEN_PREFIX + pkg, true);
        }
        return true;
    }

    static void setAppPenEnabled(Context c, String pkg, boolean enabled) {
        if (pkg == null || pkg.isEmpty()) return;
        prefs(c).edit().putBoolean(APP_PEN_PREFIX + pkg, enabled).apply();
    }

    static boolean writePenEnabled(boolean enabled) {
        return writeFile(new File(PEN_FILE), enabled ? PEN_ON_LINE : PEN_OFF_LINE);
    }

    static void syncPenForApp(Context c, String pkg) {
        writePenEnabled(penEnabled(c) && appPenEnabled(c, pkg));
    }

    static int penDisabledAppCount(Context c) {
        int count = 0;
        for (Map.Entry<String, ?> e : prefs(c).getAll().entrySet()) {
            String key = e.getKey();
            if (key == null || !key.startsWith(APP_PEN_PREFIX)) continue;
            if (Boolean.FALSE.equals(e.getValue())) count++;
        }
        return count;
    }

    static Map<String, String> appModes(Context c) {
        Map<String, String> out = new HashMap<>();
        for (Map.Entry<String, ?> e : prefs(c).getAll().entrySet()) {
            String key = e.getKey();
            if (key == null || !key.startsWith(APP_MODE_PREFIX)) continue;
            Object v = e.getValue();
            if (v instanceof String && isMode((String) v)) {
                out.put(key.substring(APP_MODE_PREFIX.length()), (String) v);
            }
        }
        return out;
    }

    static int defaultPageRefreshForMode(String mode) {
        for (int i = 0; i < MODES.length; i++) {
            if (MODES[i].equals(mode)) return DEFAULT_MODE_PAGE_REFRESH[i];
        }
        return PAGE_REFRESH_DEFAULT;
    }

    /** Full-refresh page interval for a specific refresh mode (not per app). */
    static int pageRefreshForMode(Context c, String mode) {
        if ("quality".equals(mode)) return 0;
        int def = defaultPageRefreshForMode(mode);
        int v = prefs(c).getInt(KEY_MODE_PAGE_REFRESH_PREFIX + mode, def);
        return clamp(v, 0, PAGE_REFRESH_MAX);
    }

    static String pageRefreshLabelForMode(String mode, int value) {
        if ("quality".equals(mode)) return "Always (GC16)";
        return pageRefreshLabel(value);
    }

    static void setPageRefreshForMode(Context c, String mode, int value) {
        if (!isMode(mode) || "quality".equals(mode)) return;
        value = clamp(value, 0, PAGE_REFRESH_MAX);
        prefs(c).edit().putInt(KEY_MODE_PAGE_REFRESH_PREFIX + mode, value).apply();
        if (mode.equals(currentMode())) {
            writePageRefreshConfig(c, value);
        }
    }

    /** Full-refresh page interval for the currently active refresh mode. */
    static int pageRefresh(Context c) {
        return pageRefreshForMode(c, currentMode());
    }

    static String pageRefreshLabel(int value) {
        if (value <= 0) return "Off (automatic)";
        return value == 1 ? "every page" : "every " + value + " pages";
    }

    static void setPageRefresh(Context c, int value) {
        setPageRefreshForMode(c, currentMode(), value);
    }

    static boolean writePageRefreshConfig(Context c, int value) {
        return writeFile(new File(PAGE_REFRESH_FILE), Integer.toString(value) + "\n");
    }

    /** Keep the E-ink sink's page_refresh file in sync with the active refresh mode. */
    static void syncPageRefreshConfig(Context c) {
        syncPageRefreshConfig(c, currentMode());
    }

    static void syncPageRefreshConfig(Context c, String activeMode) {
        writePageRefreshConfig(c, pageRefreshForMode(c, activeMode));
    }

    static File configDir() {
        File d = new File(CONFIG_DIR);
        if (!d.isDirectory()) d.mkdirs();
        return d;
    }

    static boolean writeFile(File file, String text) {
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write(text.getBytes("UTF-8"));
        } catch (Exception e) {
            return false;
        }
        // The EPD sink runs as uid system; keep config files world readable/writable.
        file.setReadable(true, false);
        file.setWritable(true, false);
        return true;
    }

    static String readFile(File file) {
        try (InputStream in = new FileInputStream(file)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[256];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return out.toString("UTF-8");
        } catch (Exception e) {
            return null;
        }
    }

    static String[] readModeTokens() {
        String text = readFile(new File(MODE_FILE));
        if (text != null) {
            text = text.trim();
            if (!text.isEmpty()) return text.split("\\s+");
        }
        return null;
    }

    static String currentMode() {
        String[] t = readModeTokens();
        if (t != null && t.length > 0) {
            for (String m : MODES) if (m.equals(t[0])) return m;
            // legacy/short names
            if (t[0].startsWith("q")) return "quality";
            if (t[0].startsWith("r")) return "regal";
            if (t[0].startsWith("b")) return "balanced";
            if (t[0].startsWith("f")) return "fast";
            if (t[0].startsWith("x")) return "xmode";
            if (t[0].startsWith("d")) return "du";
            if (t[0].startsWith("a")) return "a2";
        }
        return "balanced";
    }

    /** Write mode file with clean auto tail tokens so stale overrides never leak across modes. */
    static boolean writeMode(String mode) {
        if (!isMode(mode)) return false;
        String line = mode + " " + DEFAULT_TAIL + "\n";
        File dir = configDir();
        File tmp = new File(dir, "mode.tmp");
        if (!writeFile(tmp, line)) return false;
        File dst = new File(MODE_FILE);
        if (!tmp.renameTo(dst)) {
            if (!writeFile(dst, line)) return false;
            tmp.delete();
        }
        dst.setReadable(true, false);
        dst.setWritable(true, false);
        return true;
    }

    static boolean requestCleanup() {
        return writeFile(new File(COMMAND_FILE), "cleanup\n");
    }

    static int readIntFile(String path, int fallback) {
        String s = readFile(new File(path));
        if (s == null) return fallback;
        try {
            return Integer.parseInt(s.trim());
        } catch (Exception e) {
            return fallback;
        }
    }

    static int brightness() {
        int v = readIntFile(BR_NODE, readIntFile(BR_FILE, 0));
        return clamp(v, 0, BR_MAX);
    }

    static int warmth() {
        int v = readIntFile(CT_NODE, readIntFile(CT_FILE, 0));
        return clamp(v, 0, CT_MAX);
    }

    static boolean setBrightness(int value) {
        value = clamp(value, 0, BR_MAX);
        boolean ok = writeFile(new File(BR_NODE), Integer.toString(value));
        writeFile(new File(BR_FILE), Integer.toString(value));
        return ok;
    }

    static boolean setWarmth(int value) {
        value = clamp(value, 0, CT_MAX);
        boolean ok = writeFile(new File(CT_NODE), Integer.toString(value));
        writeFile(new File(CT_FILE), Integer.toString(value));
        return ok;
    }

    // Android's HLG-EOTF constants used by Settings.System.SCREEN_BRIGHTNESS.
    private static final double HLG_A = 0.17883277;
    private static final double HLG_B = 0.28466892;
    private static final double HLG_C = 0.55991073;
    // The stock slider writes SCREEN_BRIGHTNESS in its 1..255 range (verified on Note 3:
    // min=1, 10%=2, 25%=6, 50%=22, 75%=69, 90%=149, max=255).
    static final int SETTING_MIN = 1;
    static final int SETTING_MAX = 255;

    /**
     * Map the linear SCREEN_BRIGHTNESS setting (1..255) to cold frontlight 0..BR_MAX with the
     * inverse-HLG curve, so every position of the stock gamma-space brightness slider moves the
     * cold frontlight across its whole range instead of only near the end. Setting 1 is the
     * off/minimum slider position and maps to 0.
     */
    static int brightnessFromSettingValue(int v) {
        v = clamp(v, SETTING_MIN, SETTING_MAX);
        double norm = (v - SETTING_MIN) / (double) (SETTING_MAX - SETTING_MIN);
        double scaled = norm * 12.0;
        double gamma = scaled <= 1.0
                ? 0.5 * Math.sqrt(scaled)
                : HLG_A * Math.log(scaled - HLG_B) + HLG_C;
        gamma = Math.max(0.0, Math.min(1.0, gamma));
        return clamp((int) Math.round(gamma * BR_MAX), 0, BR_MAX);
    }

    /** Forward-HLG counterpart: cold frontlight 0..BR_MAX -> SCREEN_BRIGHTNESS 1..255. */
    static int settingFromBrightness(int code) {
        code = clamp(code, 0, BR_MAX);
        if (code <= 0) return SETTING_MIN;
        double gamma = (double) code / BR_MAX;
        double scaled = gamma <= 0.5
                ? (gamma / 0.5) * (gamma / 0.5)
                : Math.exp((gamma - HLG_C) / HLG_A) + HLG_B;
        double norm = Math.max(0.0, Math.min(1.0, scaled / 12.0));
        int setting = (int) Math.round(SETTING_MIN + (SETTING_MAX - SETTING_MIN) * norm);
        // Levels 1 and 2 of the 28-step cold frontlight are below the granularity of the
        // SCREEN_BRIGHTNESS setting; use the lowest nonzero setting (which maps to 3).
        return code > 0 ? Math.max(2, clamp(setting, 0, SETTING_MAX)) : SETTING_MIN;
    }

    /** Cold frontlight from Lineage's SCREEN_BRIGHTNESS setting (0..255 -> 0..BR_MAX). */
    static int brightnessFromSetting(Context c) {
        try {
            int v = Settings.System.getInt(c.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS);
            return brightnessFromSettingValue(v);
        } catch (Throwable t) {
            return clamp(readIntFile(BR_FILE, 14), 0, BR_MAX);
        }
    }

    /** Warm frontlight from Settings.System; seeds the setting from the saved value on first boot. */
    static int warmFromSetting(Context c) {
        int v;
        try {
            v = Settings.System.getInt(c.getContentResolver(), SETTING_WARM);
        } catch (Throwable t) {
            v = clamp(readIntFile(CT_FILE, 2), 0, CT_MAX);
            try {
                Settings.System.putInt(c.getContentResolver(), SETTING_WARM, v);
            } catch (Throwable ignored) {}
        }
        return clamp(v, 0, CT_MAX);
    }

    /** Write the cold/warm sysfs nodes only (used for screen-off blanking). */
    static void writeHardware(int br, int wt) {
        writeFile(new File(BR_NODE), Integer.toString(clamp(br, 0, BR_MAX)));
        writeFile(new File(CT_NODE), Integer.toString(clamp(wt, 0, CT_MAX)));
    }

    /** Apply both sysfs nodes and save the values for the boot restore script. */
    static void applyHardware(int br, int wt) {
        br = clamp(br, 0, BR_MAX);
        wt = clamp(wt, 0, CT_MAX);
        writeHardware(br, wt);
        writeFile(new File(BR_FILE), Integer.toString(br));
        writeFile(new File(CT_FILE), Integer.toString(wt));
    }

    /** App/frontlight UI change: keep hardware and Lineage settings in sync. */
    static boolean setBrightness(Context c, int value) {
        value = clamp(value, 0, BR_MAX);
        boolean ok = writeFile(new File(BR_NODE), Integer.toString(value));
        writeFile(new File(BR_FILE), Integer.toString(value));
        try {
            Settings.System.putInt(c.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS,
                    settingFromBrightness(value));
        } catch (Throwable ignored) {}
        return ok;
    }

    static boolean setWarmth(Context c, int value) {
        value = clamp(value, 0, CT_MAX);
        boolean ok = writeFile(new File(CT_NODE), Integer.toString(value));
        writeFile(new File(CT_FILE), Integer.toString(value));
        try {
            Settings.System.putInt(c.getContentResolver(), SETTING_WARM, value);
        } catch (Throwable ignored) {}
        return ok;
    }

    static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    static String modeHint(String mode) {
        for (int i = 0; i < MODES.length; i++) {
            if (MODES[i].equals(mode)) return MODE_HINTS[i];
        }
        return "";
    }

    static String modeLabel(String mode) {
        for (int i = 0; i < MODES.length; i++) {
            if (MODES[i].equals(mode)) return MODE_LABELS[i];
        }
        return mode;
    }
}
