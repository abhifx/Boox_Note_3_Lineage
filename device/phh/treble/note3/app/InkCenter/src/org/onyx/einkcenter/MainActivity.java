package org.onyx.einkcenter.note3;

import android.app.Activity;
import android.content.ClipData;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * E-ink Center for the Onyx Note 3: refresh modes, cleanup, dual frontlight,
 * floating E-ink Center controls, and sleep-screen image picker/cycler.
 */
public class MainActivity extends Activity {
    public static final String ACTION_ADD_PHOTOS = "org.onyx.einkcenter.note3.ADD_PHOTOS";
    private static final int REQ_PICK_PHOTOS = 1001;

    private SharedPreferences mPrefs;
    private TextView mStatus;
    private TextView mModeHint;
    private Button mAppProfilesBtn;
    private Button mFastInkBtn;
    private Button mSystemUiModeBtn;
    private Button mPageRefreshBtn;
    private final Button[] mModePageRefreshButtons = new Button[EinkBackend.MODES.length];
    private final Button[] mModeButtons = new Button[EinkBackend.MODES.length];
    private SeekBar mBrBar, mWtBar;
    private TextView mBrLabel, mWtLabel;
    private TextView mSleepStatus;
    private Button mSleepBtn, mCycleBtn, mBubbleBtn;
    private Button mSleepStyleBtn, mWeatherCityBtn;
    private Button mBackEnabledBtn, mBackSingleBtn, mBackDoubleBtn, mBackLongBtn;
    private TextView mServiceStatus;
    private String mCurrentMode = "balanced";

    static final String[] BACK_KEYS = {"back", "home", "recents", "page_next", "page_prev",
            "vol_up", "vol_down", "power", "lock", "panel", "cleanup", "sleep_toggle", "none"};
    static final String[] BACK_LABELS = {"Back", "Home", "Recents", "Page next", "Page previous",
            "Volume Up", "Volume Down", "Power menu", "Lock screen", "Open E-ink Center",
            "E-ink refresh", "Toggle sleep screen", "None"};

    static final int[] PAGE_REFRESH_VALUES = {0, 1, 3, 5, 10, 15, 20, 30, 50, 100};
    static final String[] PAGE_REFRESH_LABELS = {
            "Off (automatic cleanup)", "Every page", "Every 3 pages", "Every 5 pages",
            "Every 10 pages", "Every 15 pages", "Every 20 pages", "Every 30 pages",
            "Every 50 pages", "Every 100 pages"};

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        mPrefs = EinkBackend.prefs(this);
        EinkBackend.configDir();
        EinkBackend.syncPageRefreshConfig(this);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.WHITE);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(24);
        root.setPadding(pad, pad, pad, pad);
        scroll.addView(root, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView title = new TextView(this);
        title.setText("E-ink Center");
        title.setTextSize(32);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(Color.BLACK);
        root.addView(title);

        mStatus = new TextView(this);
        mStatus.setTextSize(17);
        mStatus.setTextColor(Color.DKGRAY);
        mStatus.setPadding(0, dp(4), 0, dp(10));
        root.addView(mStatus);

        // ------------------------------------------------ refresh modes
        root.addView(section("Default refresh mode"));
        TextView modeNote = new TextView(this);
        modeNote.setTextSize(15);
        modeNote.setTextColor(Color.DKGRAY);
        modeNote.setPadding(0, 0, 0, dp(4));
        modeNote.setText("Used by the UI and any app without its own mode. "
                + "Open E-ink Center in an app to override that app.");
        root.addView(modeNote);
        mModeHint = new TextView(this);
        mModeHint.setTextSize(17);
        mModeHint.setTextColor(Color.DKGRAY);
        mModeHint.setPadding(0, 0, 0, dp(8));
        root.addView(mModeHint);
        int rows = (EinkBackend.MODES.length + 1) / 2;
        for (int row = 0; row < rows; row++) {
            LinearLayout line = new LinearLayout(this);
            line.setOrientation(LinearLayout.HORIZONTAL);
            for (int col = 0; col < 2; col++) {
                final int idx = row * 2 + col;
                if (idx >= EinkBackend.MODES.length) break;
                Button b = new Button(this);
                b.setText(EinkBackend.MODE_LABELS[idx]);
                b.setTextSize(21);
                b.setAllCaps(false);
                b.setMinHeight(dp(76));
                b.setOnClickListener(v -> setMode(EinkBackend.MODES[idx]));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                lp.setMargins(dp(4), dp(4), dp(4), dp(4));
                line.addView(b, lp);
                mModeButtons[idx] = b;
            }
            root.addView(line);
        }

        mAppProfilesBtn = bigButton("Per-app refresh modes: 0 set", v -> chooseAppProfiles());
        root.addView(mAppProfilesBtn, fullLp(4));

        mFastInkBtn = bigButton("Per-app fast-ink (0 ms pen): 1 on", v -> chooseFastInkApps());
        root.addView(mFastInkBtn, fullLp(4));

        mSystemUiModeBtn = bigButton("System UI / QS / Recents: A2",
                v -> chooseSystemUiMode());
        root.addView(mSystemUiModeBtn, fullLp(4));

        Button clean = bigButton("Clean screen now", v -> {
            if (EinkBackend.requestCleanup()) toast("Cleanup requested");
            else toast("Could not write command file");
        });
        root.addView(clean, fullLp(8));

        mPageRefreshBtn = bigButton("Page refresh (current mode)",
                v -> choosePageRefreshForMode(EinkBackend.currentMode()));
        root.addView(mPageRefreshBtn, fullLp(4));
        TextView pageNote = new TextView(this);
        pageNote.setTextSize(14);
        pageNote.setTextColor(Color.GRAY);
        pageNote.setPadding(0, 0, 0, dp(4));
        pageNote.setText("Set per refresh mode (applies automatically whenever that mode is active). "
                + "Higher values mean fewer flashes; 0 uses automatic cleanup.");
        root.addView(pageNote);
        int prRows = (EinkBackend.MODES.length + 1) / 2;
        for (int row = 0; row < prRows; row++) {
            LinearLayout line = new LinearLayout(this);
            line.setOrientation(LinearLayout.HORIZONTAL);
            for (int col = 0; col < 2; col++) {
                final int idx = row * 2 + col;
                if (idx >= EinkBackend.MODES.length) break;
                final String modeKey = EinkBackend.MODES[idx];
                Button b = new Button(this);
                b.setTextSize(15);
                b.setAllCaps(false);
                b.setMinHeight(dp(56));
                b.setOnClickListener(v -> choosePageRefreshForMode(modeKey));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                lp.setMargins(dp(3), dp(3), dp(3), dp(3));
                line.addView(b, lp);
                mModePageRefreshButtons[idx] = b;
            }
            root.addView(line);
        }

        // ------------------------------------------------ frontlight
        root.addView(section("Frontlight"));
        mBrLabel = valueLabel();
        root.addView(mBrLabel);
        mBrBar = new SeekBar(this);
        mBrBar.setMax(EinkBackend.BR_MAX);
        mBrBar.setOnSeekBarChangeListener(new SimpleSeek() {
            @Override public void onProgressChanged(SeekBar bar, int value, boolean fromUser) {
                mBrLabel.setText("Brightness  " + value + " / " + EinkBackend.BR_MAX);
                if (fromUser) EinkBackend.setBrightness(MainActivity.this, value);
            }
        });
        root.addView(mBrBar);

        mWtLabel = valueLabel();
        root.addView(mWtLabel);
        mWtBar = new SeekBar(this);
        mWtBar.setMax(EinkBackend.CT_MAX);
        mWtBar.setOnSeekBarChangeListener(new SimpleSeek() {
            @Override public void onProgressChanged(SeekBar bar, int value, boolean fromUser) {
                mWtLabel.setText("Warmth  " + value + " / " + EinkBackend.CT_MAX);
                if (fromUser) EinkBackend.setWarmth(MainActivity.this, value);
            }
        });
        root.addView(mWtBar);

        LinearLayout flPresets = new LinearLayout(this);
        flPresets.setOrientation(LinearLayout.HORIZONTAL);
        flPresets.setPadding(0, dp(6), 0, dp(4));
        String[] flNames = {"Off", "Dim", "Read", "Warm", "Bright"};
        int[] flBr = {0, 4, 10, 14, 24};
        int[] flWt = {0, 2, 6, 14, 4};
        for (int i = 0; i < flNames.length; i++) {
            final int bVal = flBr[i];
            final int wVal = flWt[i];
            Button pb = new Button(this);
            pb.setText(flNames[i]);
            pb.setTextSize(15);
            pb.setAllCaps(false);
            pb.setMinHeight(dp(50));
            pb.setOnClickListener(v -> {
                EinkBackend.setBrightness(MainActivity.this, bVal);
                EinkBackend.setWarmth(MainActivity.this, wVal);
                updateUi();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.setMargins(dp(3), 0, dp(3), 0);
            flPresets.addView(pb, lp);
        }
        root.addView(flPresets);

        // ------------------------------------------------ sleep screen
        root.addView(section("Sleep screen / screensaver"));
        mSleepStatus = new TextView(this);
        mSleepStatus.setTextSize(17);
        mSleepStatus.setTextColor(Color.DKGRAY);
        mSleepStatus.setPadding(0, 0, 0, dp(6));
        root.addView(mSleepStatus);

        mSleepBtn = bigButton("Sleep screen: OFF", v -> {
            boolean next = !SleepPhotoStore.enabled(this);
            if (next && SleepPhotoStore.count(this) == 0) {
                toast("Add images first");
                pickPhotos();
                return;
            }
            SleepPhotoStore.setEnabled(this, next);
            EinkAccessibilityService.settingsChanged(this);
            updateUi();
        });
        root.addView(mSleepBtn, fullLp(4));

        Button add = bigButton("Add images (pick multiple)", v -> pickPhotos());
        root.addView(add, fullLp(4));

        mCycleBtn = bigButton("Cycle images on each sleep: ON", v -> {
            SleepPhotoStore.setCycle(this, !SleepPhotoStore.cycle(this));
            EinkAccessibilityService.settingsChanged(this);
            updateUi();
        });
        root.addView(mCycleBtn, fullLp(4));

        mSleepStyleBtn = bigButton("Sleep style: Photo + info", v -> {
            String cur = EinkBackend.sleepStyle(this);
            EinkBackend.setSleepStyle(this, "info".equals(cur) ? "photo" : "info");
            EinkAccessibilityService.settingsChanged(this);
            updateUi();
        });
        root.addView(mSleepStyleBtn, fullLp(4));

        mWeatherCityBtn = bigButton("Sleep weather city: Off", v -> editWeatherCity());
        root.addView(mWeatherCityBtn, fullLp(4));

        Button refreshWeather = bigButton("Refresh weather now", v -> {
            if (!SleepWeather.hasCity(this)) { toast("Set weather city first"); return; }
            toast("Refreshing weather…");
            SleepWeather.refreshAsync(getApplicationContext(), () -> runOnUiThread(() -> {
                updateUi();
                toast(SleepWeather.load(getApplicationContext()) != null
                        ? "Weather updated" : "Weather update failed");
            }));
        });
        root.addView(refreshWeather, fullLp(4));

        Button preview = bigButton("Preview sleep screen", v -> {
            if (!EinkAccessibilityService.previewSleep(this)) {
                toast("Enable the E-ink floating service first");
            }
        });
        root.addView(preview, fullLp(4));

        Button clear = bigButton("Clear sleep images", v -> {
            SleepPhotoStore.clearPhotos(this);
            EinkAccessibilityService.settingsChanged(this);
            updateUi();
        });
        root.addView(clear, fullLp(4));

        // ------------------------------------------------ back button gestures
        root.addView(section("Back button gestures"));
        TextView backNote = new TextView(this);
        backNote.setTextSize(15);
        backNote.setTextColor(Color.DKGRAY);
        backNote.setPadding(0, 0, 0, dp(6));
        backNote.setText("Single, double and long press on the hardware/Back key.");
        root.addView(backNote);

        mBackEnabledBtn = bigButton("Back gestures: ON", v -> {
            boolean on = !mPrefs.getBoolean(EinkBackend.KEY_BACK_ENABLED, true);
            mPrefs.edit().putBoolean(EinkBackend.KEY_BACK_ENABLED, on).apply();
            updateUi();
        });
        root.addView(mBackEnabledBtn, fullLp(4));

        mBackSingleBtn = bigButton("Single press: Back",
                v -> chooseBackAction(EinkBackend.KEY_BACK_SINGLE, "Single press"));
        root.addView(mBackSingleBtn, fullLp(4));

        mBackDoubleBtn = bigButton("Double press: Home",
                v -> chooseBackAction(EinkBackend.KEY_BACK_DOUBLE, "Double press"));
        root.addView(mBackDoubleBtn, fullLp(4));

        mBackLongBtn = bigButton("Long press: Open E-ink Center",
                v -> chooseBackAction(EinkBackend.KEY_BACK_LONG, "Long press"));
        root.addView(mBackLongBtn, fullLp(4));

        // ------------------------------------------------ floating center
        root.addView(section("Floating E-ink Center"));
        mServiceStatus = new TextView(this);
        mServiceStatus.setTextSize(17);
        mServiceStatus.setTextColor(Color.DKGRAY);
        mServiceStatus.setPadding(0, 0, 0, dp(6));
        root.addView(mServiceStatus);

        mBubbleBtn = bigButton("Floating bubble: ON", v -> {
            boolean on = !mPrefs.getBoolean(EinkBackend.KEY_BUBBLE, true);
            mPrefs.edit().putBoolean(EinkBackend.KEY_BUBBLE, on).apply();
            EinkAccessibilityService.settingsChanged(this);
            updateUi();
        });
        root.addView(mBubbleBtn, fullLp(4));

        Button openPanel = bigButton("Open floating panel", v -> {
            if (!EinkAccessibilityService.openPanel(this)) {
                toast("Enable the E-ink floating service first");
            }
        });
        root.addView(openPanel, fullLp(4));

        Button enable = bigButton("Enable floating service (Accessibility)", v -> {
            try {
                startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
            } catch (Throwable t) {
                toast("Could not open Accessibility settings");
            }
        });
        root.addView(enable, fullLp(4));

        TextView note = new TextView(this);
        note.setTextSize(14);
        note.setTextColor(Color.GRAY);
        note.setPadding(0, dp(16), 0, dp(8));
        note.setText("Backend: " + EinkBackend.CONFIG_DIR
                + "\nSleep images are stored inside the app's device-protected storage.");
        root.addView(note);

        setContentView(scroll);

        if (ACTION_ADD_PHOTOS.equals(getIntent().getAction())) {
            getIntent().setAction(null);
            scroll.post(this::pickPhotos);
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (intent != null && ACTION_ADD_PHOTOS.equals(intent.getAction())) {
            intent.setAction(null);
            pickPhotos();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        EinkAccessibilityService.noteMainActivityForeground(this);
        EinkAccessibilityService.settingsChanged(this);
        updateUi();
    }

    private void pickPhotos() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("image/*");
        intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        try {
            startActivityForResult(intent, REQ_PICK_PHOTOS);
        } catch (Throwable t) {
            toast("No document picker available");
        }
    }

    @Override
    @SuppressWarnings("deprecation")
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_PICK_PHOTOS || resultCode != RESULT_OK || data == null) return;
        List<Uri> uris = new ArrayList<>();
        ClipData clip = data.getClipData();
        if (clip != null) {
            for (int i = 0; i < clip.getItemCount(); i++) {
                Uri u = clip.getItemAt(i).getUri();
                if (u != null) uris.add(u);
            }
        } else if (data.getData() != null) {
            uris.add(data.getData());
        }
        if (uris.isEmpty()) return;
        toast("Importing " + uris.size() + " image(s)…");
        new Thread(() -> {
            int count = SleepPhotoStore.importPhotos(getApplicationContext(), uris);
            runOnUiThread(() -> {
                toast(count > 0 ? "Added " + count + " sleep image(s)"
                        : "Could not import images");
                EinkAccessibilityService.settingsChanged(this);
                updateUi();
            });
        }, "EinkImportPhotos").start();
    }

    private void setMode(String mode) {
        mCurrentMode = mode;
        EinkBackend.setGlobalMode(this, mode);
        if (!EinkBackend.writeMode(mode)) {
            toast("Could not write mode file");
        }
        EinkBackend.syncPageRefreshConfig(this, mode);
        updateUi();
    }

    private void updateUi() {
        String cur = EinkBackend.globalMode(this);
        mCurrentMode = cur;
        for (int i = 0; i < EinkBackend.MODES.length; i++) {
            boolean on = EinkBackend.MODES[i].equals(cur);
            Button b = mModeButtons[i];
            if (b == null) continue;
            styleButton(b, on);
            b.setText(on ? "\u25B6 " + EinkBackend.MODE_LABELS[i]
                    : EinkBackend.MODE_LABELS[i]);
        }
        mStatus.setText("Default mode: " + EinkBackend.modeLabel(cur)
                + "  \u00b7  auto dither & contrast");
        mModeHint.setText(EinkBackend.modeHint(cur));
        Map<String, String> profiles = EinkBackend.appModes(this);
        mAppProfilesBtn.setText("Per-app refresh modes: " + profiles.size() + " set");
        int penOff = EinkBackend.penDisabledAppCount(this);
        mFastInkBtn.setText("Per-app fast-ink (0 ms pen): "
                + (penOff == 0 ? "all apps on" : penOff + " off"));
        String suiMode = EinkBackend.systemUiMode(this);
        mSystemUiModeBtn.setText("System UI / QS / Recents: "
                + (suiMode == null ? "Same as app" : EinkBackend.modeLabel(suiMode)));
        String activeMode = EinkBackend.currentMode();
        mPageRefreshBtn.setText("Active (" + EinkBackend.modeLabel(activeMode) + ") refresh: "
                + EinkBackend.pageRefreshLabelForMode(activeMode,
                EinkBackend.pageRefreshForMode(this, activeMode)));
        for (int i = 0; i < EinkBackend.MODES.length; i++) {
            Button b = mModePageRefreshButtons[i];
            if (b == null) continue;
            String m = EinkBackend.MODES[i];
            int val = EinkBackend.pageRefreshForMode(this, m);
            String shortVal = "quality".equals(m) ? "GC16"
                    : (val <= 0 ? "Auto" : (val + " pg"));
            b.setText(EinkBackend.MODE_LABELS[i] + ": " + shortVal);
            styleButton(b, m.equals(activeMode));
        }

        int br = EinkBackend.brightness();
        int wt = EinkBackend.warmth();
        mBrBar.setProgress(br);
        mWtBar.setProgress(wt);
        mBrLabel.setText("Brightness  " + br + " / " + EinkBackend.BR_MAX);
        mWtLabel.setText("Warmth  " + wt + " / " + EinkBackend.CT_MAX);

        int n = SleepPhotoStore.count(this);
        boolean sleepOn = SleepPhotoStore.enabled(this);
        mSleepStatus.setText("Images: " + n + "   Sleep screen: "
                + (sleepOn ? "ON" : "OFF"));
        mSleepBtn.setText("Sleep screen: " + (sleepOn ? "ON" : "OFF"));
        styleButton(mSleepBtn, sleepOn);
        boolean cyc = SleepPhotoStore.cycle(this);
        mCycleBtn.setText("Cycle images on each sleep: " + (cyc ? "ON" : "OFF"));
        boolean infoStyle = "info".equals(EinkBackend.sleepStyle(this));
        mSleepStyleBtn.setText("Sleep style: " + (infoStyle ? "Info page" : "Photo + info"));
        styleButton(mSleepStyleBtn, infoStyle);
        String city = SleepWeather.cityName(this);
        if (city == null) {
            mWeatherCityBtn.setText("Sleep weather city: Off");
        } else {
            SleepWeather.Info wi = SleepWeather.load(this);
            String desc = city;
            if (wi != null) {
                desc += "  (" + Math.round(wi.celsius) + "\u00b0C, " + wi.condition + ")";
            }
            mWeatherCityBtn.setText("Sleep weather city: " + desc);
        }
        styleButton(mWeatherCityBtn, city != null);

        boolean bubble = mPrefs.getBoolean(EinkBackend.KEY_BUBBLE, true);
        mBubbleBtn.setText("Floating bubble: " + (bubble ? "ON" : "OFF"));
        styleButton(mBubbleBtn, bubble);
        boolean backOn = mPrefs.getBoolean(EinkBackend.KEY_BACK_ENABLED, true);
        mBackEnabledBtn.setText("Back gestures: " + (backOn ? "ON" : "OFF"));
        styleButton(mBackEnabledBtn, backOn);
        mBackSingleBtn.setText("Single press: " + backActionLabel(
                mPrefs.getString(EinkBackend.KEY_BACK_SINGLE, "back")));
        mBackDoubleBtn.setText("Double press: " + backActionLabel(
                mPrefs.getString(EinkBackend.KEY_BACK_DOUBLE, "home")));
        mBackLongBtn.setText("Long press: " + backActionLabel(
                mPrefs.getString(EinkBackend.KEY_BACK_LONG, "panel")));
        boolean svc = isAccessibilityServiceEnabled();
        mServiceStatus.setText("Floating service: " + (svc ? "ENABLED" : "DISABLED")
                + "\nEnable it in Accessibility if disabled.");
    }

    private String backActionLabel(String key) {
        for (int i = 0; i < BACK_KEYS.length; i++) {
            if (BACK_KEYS[i].equals(key)) return BACK_LABELS[i];
        }
        return "Back";
    }

    private void editWeatherCity() {
        final EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setHint("City name");
        String cur = SleepWeather.cityName(this);
        if (cur != null) input.setText(cur);
        int pad = dp(16);
        android.widget.FrameLayout box = new android.widget.FrameLayout(this);
        box.setPadding(pad, pad / 2, pad, 0);
        box.addView(input, new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        new android.app.AlertDialog.Builder(this)
                .setTitle("Sleep weather city")
                .setView(box)
                .setPositiveButton("Save", (d, w) -> {
                    String q = input.getText().toString().trim();
                    if (q.isEmpty()) {
                        SleepWeather.clearCity(this);
                        EinkAccessibilityService.settingsChanged(this);
                        updateUi();
                        return;
                    }
                    toast("Looking up " + q + "…");
                    SleepWeather.searchCity(getApplicationContext(), q, (ok, label) ->
                            runOnUiThread(() -> {
                                if (!ok) {
                                    toast("City not found");
                                    return;
                                }
                                toast("Weather city: " + label);
                                EinkAccessibilityService.settingsChanged(this);
                                SleepWeather.refreshAsync(getApplicationContext(),
                                        () -> runOnUiThread(this::updateUi));
                                updateUi();
                            }));
                })
                .setNeutralButton("Off", (d, w) -> {
                    SleepWeather.clearCity(this);
                    EinkAccessibilityService.settingsChanged(this);
                    updateUi();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void chooseAppProfiles() {
        Intent launch = new Intent(Intent.ACTION_MAIN);
        launch.addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> ris;
        try {
            ris = getPackageManager().queryIntentActivities(launch, 0);
        } catch (Throwable t) {
            ris = new ArrayList<>();
        }
        List<String[]> apps = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (ResolveInfo ri : ris) {
            if (ri == null || ri.activityInfo == null) continue;
            String pkg = ri.activityInfo.packageName;
            if (pkg == null || pkg.equals(getPackageName()) || !seen.add(pkg)) continue;
            String label;
            try {
                label = ri.loadLabel(getPackageManager()).toString();
            } catch (Throwable t) {
                label = pkg;
            }
            apps.add(new String[]{pkg, label});
        }
        apps.sort((a, b) -> a[1].compareToIgnoreCase(b[1]));
        if (apps.isEmpty()) {
            toast("No apps found");
            return;
        }
        String defLabel = EinkBackend.modeLabel(EinkBackend.globalMode(this));
        String[] items = new String[apps.size()];
        for (int i = 0; i < apps.size(); i++) {
            String pkg = apps.get(i)[0];
            String prof = EinkBackend.appMode(this, pkg);
            items[i] = apps.get(i)[1] + "  \u2014  " + (prof == null
                    ? "Default (" + defLabel + ")" : EinkBackend.modeLabel(prof));
        }
        new android.app.AlertDialog.Builder(this)
                .setTitle("Per-app refresh mode")
                .setItems(items, (dialog, which) -> {
                    String[] app = apps.get(which);
                    chooseAppMode(app[0], app[1]);
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void chooseAppMode(String pkg, String label) {
        String cur = EinkBackend.appMode(this, pkg);
        int checked = 0;
        for (int i = 0; i < EinkBackend.MODES.length; i++) {
            if (EinkBackend.MODES[i].equals(cur)) checked = i + 1;
        }
        String defaultLabel = "Use default ("
                + EinkBackend.modeLabel(EinkBackend.globalMode(this)) + ")";
        String[] options = new String[EinkBackend.MODES.length + 1];
        options[0] = defaultLabel;
        for (int i = 0; i < EinkBackend.MODES.length; i++) {
            options[i + 1] = EinkBackend.MODE_LABELS[i];
        }
        new android.app.AlertDialog.Builder(this)
                .setTitle(label)
                .setSingleChoiceItems(options, checked, (dialog, which) -> {
                    if (which == 0) {
                        EinkBackend.setAppMode(this, pkg, null);
                        toast(label + ": default mode");
                    } else {
                        String mode = EinkBackend.MODES[which - 1];
                        EinkBackend.setAppMode(this, pkg, mode);
                        toast(label + ": " + EinkBackend.MODE_LABELS[which - 1]);
                    }
                    dialog.dismiss();
                    updateUi();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void chooseFastInkApps() {
        Intent launch = new Intent(Intent.ACTION_MAIN);
        launch.addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> ris;
        try {
            ris = getPackageManager().queryIntentActivities(launch, 0);
        } catch (Throwable t) {
            ris = new ArrayList<>();
        }
        List<String[]> apps = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (ResolveInfo ri : ris) {
            if (ri == null || ri.activityInfo == null) continue;
            String pkg = ri.activityInfo.packageName;
            if (pkg == null || pkg.equals(getPackageName()) || !seen.add(pkg)) continue;
            String label;
            try {
                label = ri.loadLabel(getPackageManager()).toString();
            } catch (Throwable t) {
                label = pkg;
            }
            apps.add(new String[]{pkg, label});
        }
        apps.sort((a, b) -> a[1].compareToIgnoreCase(b[1]));
        if (apps.isEmpty()) {
            toast("No apps found");
            return;
        }
        String[] names = new String[apps.size()];
        boolean[] checked = new boolean[apps.size()];
        for (int i = 0; i < apps.size(); i++) {
            names[i] = apps.get(i)[1];
            checked[i] = EinkBackend.appPenEnabled(this, apps.get(i)[0]);
        }
        final List<String[]> list = apps;
        new android.app.AlertDialog.Builder(this)
                .setTitle("Fast-ink (0 ms raw pen preview)")
                .setMultiChoiceItems(names, checked, (dialog, which, isChecked) -> {
                    EinkBackend.setAppPenEnabled(this, list.get(which)[0], isChecked);
                })
                .setPositiveButton("Done", (dialog, which) -> updateUi())
                .show();
    }

    private void chooseSystemUiMode() {
        String cur = EinkBackend.systemUiMode(this);
        int checked = 0;
        String[] options = new String[EinkBackend.MODES.length + 1];
        options[0] = "Same as current app";
        for (int i = 0; i < EinkBackend.MODES.length; i++) {
            options[i + 1] = EinkBackend.MODE_LABELS[i];
            if (EinkBackend.MODES[i].equals(cur)) checked = i + 1;
        }
        new android.app.AlertDialog.Builder(this)
                .setTitle("System UI / QS / Shade / Recents mode")
                .setSingleChoiceItems(options, checked, (dialog, which) -> {
                    if (which == 0) {
                        EinkBackend.setSystemUiMode(this, null);
                        toast("System UI: same as app");
                    } else {
                        EinkBackend.setSystemUiMode(this, EinkBackend.MODES[which - 1]);
                        toast("System UI: " + EinkBackend.MODE_LABELS[which - 1]);
                    }
                    dialog.dismiss();
                    updateUi();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void choosePageRefreshForMode(String mode) {
        if ("quality".equals(mode)) {
            toast("Quality uses full GC16 on every update");
            return;
        }
        int cur = EinkBackend.pageRefreshForMode(this, mode);
        int checked = 0;
        for (int i = 0; i < PAGE_REFRESH_VALUES.length; i++) {
            if (PAGE_REFRESH_VALUES[i] == cur) checked = i;
        }
        String label = EinkBackend.modeLabel(mode);
        new android.app.AlertDialog.Builder(this)
                .setTitle(label + ": full refresh after how many pages?")
                .setSingleChoiceItems(PAGE_REFRESH_LABELS, checked, (dialog, which) -> {
                    EinkBackend.setPageRefreshForMode(this, mode, PAGE_REFRESH_VALUES[which]);
                    EinkAccessibilityService.settingsChanged(this);
                    dialog.dismiss();
                    updateUi();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void chooseBackAction(String prefKey, String title) {
        String current = mPrefs.getString(prefKey, null);
        int checked = 0;
        for (int i = 0; i < BACK_KEYS.length; i++) {
            if (BACK_KEYS[i].equals(current)) checked = i;
        }
        new android.app.AlertDialog.Builder(this)
                .setTitle(title)
                .setSingleChoiceItems(BACK_LABELS, checked, (dialog, which) -> {
                    mPrefs.edit().putString(prefKey, BACK_KEYS[which]).apply();
                    dialog.dismiss();
                    updateUi();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private boolean isAccessibilityServiceEnabled() {
        try {
            String enabled = Settings.Secure.getString(getContentResolver(),
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            if (enabled == null) return false;
            String pkg = getPackageName();
            return enabled.contains(pkg + "/" + EinkAccessibilityService.class.getName())
                    || enabled.contains(pkg + "/." + EinkAccessibilityService.class.getSimpleName());
        } catch (Throwable t) {
            return false;
        }
    }

    private Button bigButton(String text, View.OnClickListener click) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(21);
        b.setAllCaps(false);
        b.setMinHeight(dp(76));
        b.setOnClickListener(click);
        styleButton(b, false);
        return b;
    }

    private void styleButton(Button b, boolean selected) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(selected ? Color.BLACK : Color.WHITE);
        g.setStroke(dp(2), Color.BLACK);
        g.setCornerRadius(dp(2));
        b.setBackground(g);
        b.setTextColor(selected ? Color.WHITE : Color.BLACK);
    }

    private LinearLayout.LayoutParams fullLp(int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(4), dp(topDp), dp(4), dp(4));
        return lp;
    }

    private TextView section(String text) {
        TextView v = new TextView(this);
        v.setText(text);
        v.setTextSize(24);
        v.setTypeface(Typeface.DEFAULT_BOLD);
        v.setTextColor(Color.BLACK);
        v.setPadding(0, dp(18), 0, dp(8));
        return v;
    }

    private TextView valueLabel() {
        TextView v = new TextView(this);
        v.setTextSize(17);
        v.setTextColor(Color.DKGRAY);
        v.setPadding(0, dp(8), 0, 0);
        return v;
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private abstract static class SimpleSeek implements SeekBar.OnSeekBarChangeListener {
        @Override public void onStartTrackingTouch(SeekBar bar) {}
        @Override public void onStopTrackingTouch(SeekBar bar) {}
    }
}
