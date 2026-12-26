package org.onyx.einkcenter.note3;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.Locale;

/** Small Open-Meteo client for the sleep-screen weather footer (no API key). */
final class SleepWeather {
    static final String CITY_KEY = "sleep_weather_city";   // "lat;lon;name"
    static final String DATA_KEY = "sleep_weather_data";   // "name;tempC;code;day;fetchedMs;condition"
    private static final long REFRESH_MS = 30 * 60 * 1000L;
    private static final int TIMEOUT_MS = 8000;

    static final class Info {
        String city;
        double celsius;
        int code;
        boolean day;
        long fetchedMs;
        String condition;
    }

    interface CityCallback { void onResult(boolean ok, String label); }
    interface Done { void onDone(); }

    private SleepWeather() {}

    static Info load(Context c) {
        SharedPreferences p = EinkBackend.prefs(c);
        String s = p.getString(DATA_KEY, null);
        if (s == null) return null;
        String[] f = s.split(";", 6);
        if (f.length != 6) return null;
        try {
            Info i = new Info();
            i.city = f[0];
            i.celsius = Double.parseDouble(f[1]);
            i.code = Integer.parseInt(f[2]);
            i.day = "1".equals(f[3]);
            i.fetchedMs = Long.parseLong(f[4]);
            i.condition = f[5];
            if (i.city.isEmpty() || i.condition.isEmpty()) return null;
            return i;
        } catch (Throwable t) {
            return null;
        }
    }

    static void clearData(Context c) {
        EinkBackend.prefs(c).edit().remove(DATA_KEY).apply();
    }

    static void clearCity(Context c) {
        EinkBackend.prefs(c).edit().remove(CITY_KEY).remove(DATA_KEY).apply();
    }

    static boolean hasCity(Context c) {
        return cityName(c) != null;
    }

    static String cityName(Context c) {
        String s = EinkBackend.prefs(c).getString(CITY_KEY, null);
        if (s == null) return null;
        String[] f = s.split(";", 3);
        if (f.length != 3 || f[2].isEmpty()) return null;
        return f[2];
    }

    static String defaultCityForTimezone() {
        String tz = java.util.TimeZone.getDefault().getID();
        if (tz == null) return null;
        if (tz.equals("Asia/Shanghai") || tz.equals("Asia/Chongqing")) return "Shanghai";
        if (tz.equals("Asia/Kolkata") || tz.equals("Asia/Calcutta")) return "New Delhi";
        if (tz.equals("Asia/Tokyo")) return "Tokyo";
        if (tz.equals("Europe/London")) return "London";
        if (tz.equals("Europe/Berlin")) return "Berlin";
        if (tz.equals("America/New_York")) return "New York";
        if (tz.equals("America/Chicago")) return "Chicago";
        if (tz.equals("America/Los_Angeles")) return "Los Angeles";
        if (tz.equals("Australia/Sydney")) return "Sydney";
        return null;
    }

    static boolean needsRefresh(Context c) {
        if (!hasCity(c)) return false;
        Info i = load(c);
        if (i == null) return true;
        long age = System.currentTimeMillis() - i.fetchedMs;
        return age < 0 || age > REFRESH_MS;
    }

    static String conditionForCode(int code) {
        if (code == 0 || code == 1) return "Clear";
        if (code == 2) return "Partly cloudy";
        if (code == 3) return "Cloudy";
        if (code == 45 || code == 48) return "Fog";
        if (code >= 51 && code <= 57) return "Drizzle";
        if (code >= 61 && code <= 67) return "Rain";
        if (code >= 71 && code <= 77) return "Snow";
        if (code >= 80 && code <= 82) return "Showers";
        if (code == 85 || code == 86) return "Snow showers";
        if (code >= 95) return "Thunderstorm";
        return "Weather";
    }

    static void searchCity(Context c, String query, CityCallback cb) {
        Handler main = new Handler(Looper.getMainLooper());
        new Thread(() -> {
            boolean ok = false;
            String label = null;
            try {
                String lang = Locale.getDefault().getLanguage();
                String url = "https://geocoding-api.open-meteo.com/v1/search?name="
                        + URLEncoder.encode(query, "UTF-8")
                        + "&count=1&format=json&language=" + URLEncoder.encode(lang, "UTF-8");
                String body = get(url);
                JSONObject root = new JSONObject(body);
                JSONArray results = root.optJSONArray("results");
                if (results != null && results.length() > 0) {
                    JSONObject r = results.getJSONObject(0);
                    String name = r.optString("name", "").replace(";", ",");
                    double lat = r.optDouble("latitude", Double.NaN);
                    double lon = r.optDouble("longitude", Double.NaN);
                    if (!name.isEmpty() && Double.isFinite(lat) && Double.isFinite(lon)) {
                        EinkBackend.prefs(c).edit().putString(CITY_KEY,
                                lat + ";" + lon + ";" + name).remove(DATA_KEY).apply();
                        ok = true;
                        label = name;
                    }
                }
            } catch (Throwable ignored) {}
            final boolean okF = ok;
            final String labelF = label;
            main.post(() -> cb.onResult(okF, labelF));
        }, "EinkWeatherSearch").start();
    }

    static void refreshAsync(Context c, Done done) {
        Context app = c.getApplicationContext();
        Handler main = new Handler(Looper.getMainLooper());
        new Thread(() -> {
            refreshBlocking(app);
            if (done != null) main.post(done::onDone);
        }, "EinkWeather").start();
    }

    private static boolean refreshBlocking(Context c) {
        String city = EinkBackend.prefs(c).getString(CITY_KEY, null);
        if (city == null) return false;
        String[] f = city.split(";", 3);
        if (f.length != 3) return false;
        try {
            double lat = Double.parseDouble(f[0]);
            double lon = Double.parseDouble(f[1]);
            String name = f[2];
            String url = String.format(Locale.ROOT,
                    "https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f"
                            + "&current=temperature_2m,weather_code,is_day&timezone=auto",
                    lat, lon);
            JSONObject cur = new JSONObject(get(url)).getJSONObject("current");
            double temp = cur.getDouble("temperature_2m");
            if (!Double.isFinite(temp)) return false;
            int code = cur.optInt("weather_code", -1);
            boolean day = cur.optInt("is_day", 1) != 0;
            String data = name + ";" + String.format(Locale.ROOT, "%.1f", temp) + ";"
                    + code + ";" + (day ? "1" : "0") + ";" + System.currentTimeMillis() + ";"
                    + conditionForCode(code);
            EinkBackend.prefs(c).edit().putString(DATA_KEY, data).apply();
            // Make it available to whatever reads the same config in another process too.
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private static String get(String url) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setConnectTimeout(TIMEOUT_MS);
        conn.setReadTimeout(TIMEOUT_MS);
        conn.setRequestProperty("User-Agent", "Note3EinkCenter/2.4");
        try (InputStream in = conn.getInputStream()) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            int total = 0;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > 256 * 1024) throw new IllegalStateException("response too large");
                out.write(buf, 0, n);
            }
            return out.toString("UTF-8");
        } finally {
            conn.disconnect();
        }
    }
}
