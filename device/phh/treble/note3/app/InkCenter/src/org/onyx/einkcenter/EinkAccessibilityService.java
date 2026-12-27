package org.onyx.einkcenter.note3;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.accessibilityservice.GestureDescription;
import android.graphics.Path;
import android.graphics.Rect;
import android.app.KeyguardManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.database.ContentObserver;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.os.FileObserver;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityWindowInfo;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import android.text.format.DateFormat;
import java.io.File;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Accessibility service hosting the floating E-ink Center (draggable bubble +
 * on-demand control panel) and the sleep-screen image overlay.
 */
public class EinkAccessibilityService extends AccessibilityService {
    private static final String TAG = "Note3EinkCenter";
    private static final int PAPER = 0xFFFEFEFE;
    private static final int INK = 0xFF000000;
    private static final int MUTED = 0xFF444444;
    private static final int SUBTLE = 0xFFE8E8E8;

    private static final long SLEEP_LEAD_MS = 1800;
    private static final long SLEEP_WATCHDOG_MS = 1000;
    private static final long SLEEP_STALE_MS = 3200;
    private static final long PREVIEW_MS = 4000;
    // A Back press that dismisses the sleep page must not run the configured
    // single/double/long gesture; swallow follow-up taps for this long too.
    private static final long BACK_WAKE_BLOCK_MS = 500;
    private static final String PANEL_DEFAULT = "__default__";

    private static EinkAccessibilityService sInstance;
    private boolean mDestroyed;

    private final Handler mMain = new Handler(Looper.getMainLooper());
    private WindowManager mWm;
    private PowerManager mPm;
    private KeyguardManager mKeyguard;
    private SharedPreferences mPrefs;
    private boolean mReceiverRegistered;

    private View mBubble;
    private WindowManager.LayoutParams mBubbleParams;
    private View mPanel;
    private boolean mPanelOpen;
    private long mBackWakeBlockUntil;
    private final Map<String, TextView> mModeButtons = new LinkedHashMap<>();
    private TextView mPanelHint;
    private TextView mSleepBtn;
    private TextView mBubbleBtn;
    private TextView mBrLabel;
    private TextView mWtLabel;
    private SeekBar mBrBar;
    private SeekBar mWtBar;
    private TextView mPenBtn;
    private TextView mVolLabel;
    private SeekBar mVolBar;
    private boolean mUpdatingPanel;
    private String mForegroundPackage;
    private boolean mSystemUiBoost;

    private View mSleepOverlay;
    private Bitmap mSleepBitmap;
    private boolean mSleepPreview;
    private long mSleepShownAt;
    private long mLastActivity = SystemClock.elapsedRealtime();
    private long mSleepGeneration;

    // Back-button gestures (KEY_BACK consumed via accessibility key filter).
    private static final long BACK_DOUBLE_MS = 350;
    private static final long BACK_LONG_MS = 600;
    private boolean mBackDown, mBackInLong, mBackDouble, mBackPendingSingle;
    private long mBackLastUp;
    private final Runnable mBackLong = this::onBackLong;
    private final Runnable mBackSingle = this::onBackSingle;

    private final Runnable mSleepCountdown = this::onSleepCountdown;
    private final Runnable mSleepWatchdog = this::onSleepWatchdog;
    private final Runnable mPreviewEnd = () -> removeSleepOverlay(true);
    private final Runnable mApplyFrontlight = this::applyFrontlightSettings;
    private ContentObserver mFrontlightObserver;
    private FileObserver mPowerObserver;
    private int mLastPowerReq;
    private int mPendingPowerAck;
    private long mLastDefaultCityTry = -600000L;

    private final BroadcastReceiver mVolumeReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (mPanelOpen) refreshPanelState();
        }
    };

    private final BroadcastReceiver mScreenReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            if (Intent.ACTION_SCREEN_OFF.equals(action)) {
                writeScreenState(0);
                mPendingPowerAck = 0;
                hidePanel();
                removeBubble();
                mMain.removeCallbacks(mApplyFrontlight);
                EinkBackend.writeHardware(0, 0);
            } else if (Intent.ACTION_SCREEN_ON.equals(action)
                    || Intent.ACTION_USER_PRESENT.equals(action)) {
                writeScreenState(1);
                mLastActivity = SystemClock.elapsedRealtime();
                removeSleepOverlay(true);
                showBubbleIfAllowed();
                scheduleSleepCountdown();
                maybeRefreshWeather();
                mMain.removeCallbacks(mApplyFrontlight);
                mMain.postDelayed(mApplyFrontlight, 200);
            }
        }
    };

    /** Apply Lineage's SCREEN_BRIGHTNESS (cold) and the warm setting to the Note 3 sysfs nodes. */
    private void applyFrontlightSettings() {
        if (mDestroyed) return;
        if (mPm != null && !mPm.isInteractive()) {
            EinkBackend.writeHardware(0, 0);
            return;
        }
        int br = EinkBackend.brightnessFromSetting(this);
        int wt = EinkBackend.warmFromSetting(this);
        EinkBackend.applyHardware(br, wt);
    }

    private void writeScreenState(int on) {
        EinkBackend.writeFile(new File(EinkBackend.CONFIG_DIR, "screen_on"), on + "\n");
    }

    private void ackPower(int seq, int shown) {
        EinkBackend.writeFile(new File(EinkBackend.CONFIG_DIR, "power_ack"),
                seq + " " + shown + "\n");
    }

    private void ackPendingPower(int shown) {
        if (mPendingPowerAck == 0) return;
        int seq = mPendingPowerAck;
        mPendingPowerAck = 0;
        ackPower(seq, shown);
    }

    /** Called from the power-remap daemon right before it forwards a short Power press. */
    private void onPowerRequest() {
        File f = new File(EinkBackend.CONFIG_DIR, "power_req");
        String s = EinkBackend.readFile(f);
        if (s == null) return;
        int seq;
        try { seq = Integer.parseInt(s.trim()); } catch (Exception e) { return; }
        if (seq <= 0 || seq == mLastPowerReq) return;
        mLastPowerReq = seq;
        if (mDestroyed || !SleepPhotoStore.enabled(this)
                || mPm == null || !mPm.isInteractive()) {
            ackPower(seq, 0);
            return;
        }
        if (mSleepOverlay != null) {
            ackPower(seq, 1);
            return;
        }
        mPendingPowerAck = seq;
        prepareAndShowSleepOverlay(false);
    }

    private void maybeRefreshWeather() {
        if (!SleepWeather.hasCity(this)) {
            long now = SystemClock.elapsedRealtime();
            if (now - mLastDefaultCityTry < 30000L) return;
            mLastDefaultCityTry = now;
            String q = SleepWeather.defaultCityForTimezone();
            if (q == null) return;
            SleepWeather.searchCity(getApplicationContext(), q, (ok, label) -> {
                if (ok) SleepWeather.refreshAsync(getApplicationContext(), () ->
                        mMain.post(() -> refreshInfoOverlay()));
            });
            return;
        }
        if (!SleepWeather.needsRefresh(this)) return;
        SleepWeather.refreshAsync(this, () -> mMain.post(this::refreshInfoOverlay));
    }

    private void refreshInfoOverlay() {
        if (mSleepOverlay instanceof SleepInfoView && mPm != null && mPm.isInteractive()) {
            boolean preview = mSleepPreview;
            removeSleepOverlay(false);
            prepareAndShowSleepOverlay(preview);
        }
    }

    private final SharedPreferences.OnSharedPreferenceChangeListener mPrefListener =
            (sharedPreferences, key) -> {
                if (EinkBackend.KEY_SLEEP.equals(key) || EinkBackend.KEY_SLEEP_VER.equals(key)
                        || EinkBackend.KEY_SLEEP_CYCLE.equals(key)) {
                    scheduleSleepCountdown();
                    refreshPanelState();
                } else if (EinkBackend.KEY_BUBBLE.equals(key)) {
                    if (EinkBackend.prefs(EinkAccessibilityService.this)
                            .getBoolean(EinkBackend.KEY_BUBBLE, true)) {
                        showBubbleIfAllowed();
                    } else {
                        removeBubble();
                    }
                    refreshPanelState();
                }
            };

    public static boolean openPanel(Context c) {
        EinkAccessibilityService s = sInstance;
        if (s == null || s.mDestroyed) return false;
        s.mMain.post(s::showPanel);
        return true;
    }

    public static boolean togglePanel(Context c) {
        EinkAccessibilityService s = sInstance;
        if (s == null || s.mDestroyed) return false;
        s.mMain.post(() -> {
            if (s.mPanelOpen) s.hidePanel();
            else s.showPanel();
        });
        return true;
    }

    public static boolean previewSleep(Context c) {
        EinkAccessibilityService s = sInstance;
        if (s == null || s.mDestroyed) return false;
        s.mMain.post(() -> s.prepareAndShowSleepOverlay(true));
        return true;
    }

    /** MainActivity is showing; its package should use the default mode, not a stale app override. */
    public static void noteMainActivityForeground(Context c) {
        EinkAccessibilityService s = sInstance;
        if (s == null || s.mDestroyed) return;
        s.mMain.post(() -> s.setForegroundPackage(s.getPackageName()));
    }

    private void setForegroundPackage(String pkg) {
        if (pkg == null || pkg.isEmpty()) return;
        boolean changed = !pkg.equals(mForegroundPackage);
        mForegroundPackage = pkg;
        applyModeForForeground();
        if (changed && mPanelOpen) refreshPanelState();
    }

    private void handleForegroundEvent(String pkg, CharSequence cls) {
        if (pkg == null || pkg.isEmpty()) return;
        // Own overlays (panel, sleep screen) and MainActivity update the target explicitly.
        if (pkg.equals(getPackageName())) return;
        String c = cls != null ? cls.toString().toLowerCase(java.util.Locale.ROOT) : "";
        if (c.contains("inputmethod") || c.contains("softinput") || c.contains("keyboard")) return;
        if (pkg.equals("com.android.systemui") || pkg.equals("android")) {
            updateSystemUiBoost(true);
            return;
        }
        if (pkg.equals("com.android.launcher3")
                && (c.contains("recents") || c.contains("overview"))) {
            setForegroundPackage(pkg);
            updateSystemUiBoost(true);
            return;
        }
        mSystemUiBoost = false;
        setForegroundPackage(pkg);
    }

    private void checkSystemUiWindows() {
        if (mDestroyed) return;
        if (mSleepOverlay != null && !mSleepPreview) return;
        if (mKeyguard != null && mKeyguard.isKeyguardLocked()) {
            updateSystemUiBoost(false);
            return;
        }
        boolean shadeOpen = false;
        try {
            DisplayMetrics dm = getResources().getDisplayMetrics();
            int minW = (dm.widthPixels * 3) / 4;
            int minH = (dm.heightPixels * 3) / 4;
            android.graphics.Rect br = new android.graphics.Rect();
            java.util.List<AccessibilityWindowInfo> wins = getWindows();
            if (wins != null) {
                for (AccessibilityWindowInfo w : wins) {
                    if (w == null) continue;
                    int wt = w.getType();
                    if (wt == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY) continue;
                    if (wt == AccessibilityWindowInfo.TYPE_SYSTEM
                            && (w.isFocused() || w.isActive())) {
                        w.getBoundsInScreen(br);
                        if (br.width() >= minW && br.height() >= minH) {
                            shadeOpen = true;
                            break;
                        }
                    }
                    CharSequence t = w.getTitle();
                    if (t != null) {
                        String s = t.toString().toLowerCase(java.util.Locale.ROOT);
                        if ((s.contains("notification") || s.contains("quick settings")
                                || s.contains("volume") || s.contains("recent")
                                || s.contains("overview"))
                                && (w.isFocused() || w.isActive())) {
                            shadeOpen = true;
                            break;
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
            return;
        }
        updateSystemUiBoost(shadeOpen);
    }

    private void updateSystemUiBoost(boolean on) {
        if (on && mKeyguard != null && mKeyguard.isKeyguardLocked()) on = false;
        if (on && mPm != null && !mPm.isInteractive()) on = false;
        if (mSystemUiBoost == on) return;
        mSystemUiBoost = on;
        android.util.Log.i(TAG, "systemUiBoost=" + on + " fg=" + mForegroundPackage);
        applyModeForForeground();
    }

    private String effectiveModeFor(String pkg) {
        if (pkg != null && !pkg.equals(getPackageName())) {
            String m = EinkBackend.appMode(this, pkg);
            if (m != null) return m;
        }
        return EinkBackend.globalMode(this);
    }

    private void applyModeForForeground() {
        String want;
        if (mSystemUiBoost) {
            String sui = EinkBackend.systemUiMode(this);
            want = sui != null ? sui : effectiveModeFor(mForegroundPackage);
        } else {
            want = effectiveModeFor(mForegroundPackage);
        }
        if (!want.equals(EinkBackend.currentMode())) {
            EinkBackend.writeMode(want);
        }
        EinkBackend.syncPageRefreshConfig(this, want);
        EinkBackend.syncPenForApp(this, mSystemUiBoost ? null : mForegroundPackage);
    }

    private String foregroundLabel() {
        String pkg = mForegroundPackage;
        if (pkg == null) return "Default";
        if (pkg.equals(getPackageName())) return "E-ink Center";
        try {
            android.content.pm.ApplicationInfo ai = getPackageManager().getApplicationInfo(pkg, 0);
            return getPackageManager().getApplicationLabel(ai).toString();
        } catch (Throwable t) {
            return pkg;
        }
    }

    private void setPanelMode(String mode) {
        String pkg = mForegroundPackage;
        if (pkg == null || pkg.equals(getPackageName())) {
            EinkBackend.setGlobalMode(this, mode);
        } else {
            EinkBackend.setAppMode(this, pkg, mode);
        }
        applyModeForForeground();
        refreshPanelState();
    }

    private void clearPanelAppMode() {
        String pkg = mForegroundPackage;
        if (pkg != null && !pkg.equals(getPackageName())) {
            EinkBackend.setAppMode(this, pkg, null);
        }
        applyModeForForeground();
        refreshPanelState();
    }

    public static void settingsChanged(Context c) {
        EinkBackend.syncPageRefreshConfig(c);
        EinkAccessibilityService s = sInstance;
        if (s == null || s.mDestroyed) return;
        s.mMain.post(() -> {
            s.scheduleSleepCountdown();
            s.refreshPanelState();
            s.maybeRefreshWeather();
            if (EinkBackend.prefs(c).getBoolean(EinkBackend.KEY_BUBBLE, true)) {
                s.showBubbleIfAllowed();
            } else {
                s.removeBubble();
            }
        });
    }

    @Override
    public void onCreate() {
        super.onCreate();
        mWm = getSystemService(WindowManager.class);
        mPm = getSystemService(PowerManager.class);
        mKeyguard = getSystemService(KeyguardManager.class);
        mPrefs = EinkBackend.prefs(this);
        mPrefs.registerOnSharedPreferenceChangeListener(mPrefListener);
        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_SCREEN_OFF);
        f.addAction(Intent.ACTION_SCREEN_ON);
        f.addAction(Intent.ACTION_USER_PRESENT);
        registerReceiver(mScreenReceiver, f, Context.RECEIVER_NOT_EXPORTED);
        registerReceiver(mVolumeReceiver,
                new IntentFilter("android.media.VOLUME_CHANGED_ACTION"),
                Context.RECEIVER_NOT_EXPORTED);
        mReceiverRegistered = true;
        mFrontlightObserver = new ContentObserver(mMain) {
            @Override public void onChange(boolean selfChange) {
                mMain.removeCallbacks(mApplyFrontlight);
                mMain.postDelayed(mApplyFrontlight, 30);
            }
        };
        getContentResolver().registerContentObserver(
                Settings.System.getUriFor(Settings.System.SCREEN_BRIGHTNESS), false,
                mFrontlightObserver);
        getContentResolver().registerContentObserver(
                Settings.System.getUriFor(EinkBackend.SETTING_WARM), false,
                mFrontlightObserver);
        File req = new File(EinkBackend.CONFIG_DIR, "power_req");
        EinkBackend.configDir();
        EinkBackend.syncPageRefreshConfig(this);
        if (!req.exists()) EinkBackend.writeFile(req, "0\n");
        String curReq = EinkBackend.readFile(req);
        if (curReq != null) {
            try { mLastPowerReq = Integer.parseInt(curReq.trim()); } catch (Exception ignored) {}
        }
        mPowerObserver = new FileObserver(req,
                FileObserver.CLOSE_WRITE | FileObserver.MODIFY) {
            @Override public void onEvent(int event, String path) {
                mMain.post(EinkAccessibilityService.this::onPowerRequest);
            }
        };
        try { mPowerObserver.startWatching(); } catch (Throwable ignored) {}
        writeScreenState(mPm != null && mPm.isInteractive() ? 1 : 0);
        maybeRefreshWeather();
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        sInstance = this;
        try {
            AccessibilityServiceInfo info = getServiceInfo();
            if (info != null) {
                info.flags |= AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS
                        | AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS;
                setServiceInfo(info);
            }
        } catch (Throwable ignored) {}
        mLastActivity = SystemClock.elapsedRealtime();
        showBubbleIfAllowed();
        scheduleSleepCountdown();
        // Boot may connect before the keyguard is dismissed / screen on; retry.
        mMain.postDelayed(this::showBubbleIfAllowed, 2000);
        mMain.postDelayed(this::showBubbleIfAllowed, 6000);
        mMain.postDelayed(mApplyFrontlight, 300);
        EinkBackend.syncPageRefreshConfig(this);
        EinkBackend.globalMode(this);
        applyModeForForeground();
        writeScreenState(mPm != null && mPm.isInteractive() ? 1 : 0);
        maybeRefreshWeather();
    }

    @Override
    public void onDestroy() {
        mDestroyed = true;
        if (sInstance == this) sInstance = null;
        cancelBack();
        mMain.removeCallbacksAndMessages(null);
        hidePanel();
        removeBubble();
        removeSleepOverlay(false);
        if (mReceiverRegistered) {
            unregisterReceiver(mScreenReceiver);
            try { unregisterReceiver(mVolumeReceiver); } catch (Throwable ignored) {}
            mReceiverRegistered = false;
        }
        if (mPrefs != null) mPrefs.unregisterOnSharedPreferenceChangeListener(mPrefListener);
        if (mFrontlightObserver != null) {
            try { getContentResolver().unregisterContentObserver(mFrontlightObserver); } catch (Throwable ignored) {}
            mFrontlightObserver = null;
        }
        if (mPowerObserver != null) {
            try { mPowerObserver.stopWatching(); } catch (Throwable ignored) {}
            mPowerObserver = null;
        }
        super.onDestroy();
    }

    @Override
    public void onInterrupt() {}

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null) return;
        int type = event.getEventType();
        boolean interaction = type == AccessibilityEvent.TYPE_VIEW_CLICKED
                || type == AccessibilityEvent.TYPE_VIEW_LONG_CLICKED
                || type == AccessibilityEvent.TYPE_VIEW_SELECTED
                || type == AccessibilityEvent.TYPE_VIEW_SCROLLED
                || type == AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED;
        boolean user = interaction || type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED;
        if (type == AccessibilityEvent.TYPE_WINDOWS_CHANGED) {
            checkSystemUiWindows();
            return;
        }
        if (user) {
            // Adding our own full-screen sleep overlay emits a window-state
            // change; do not let that dismiss the sleep screen immediately.
            if (mSleepOverlay != null && !mSleepPreview && !interaction) return;
            if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
                CharSequence pkg = event.getPackageName();
                if (pkg != null) handleForegroundEvent(pkg.toString(), event.getClassName());
            }
            noteUserActivity();
        }
    }

    @Override
    protected boolean onKeyEvent(KeyEvent event) {
        if (event == null) return false;
        if (event.getKeyCode() == KeyEvent.KEYCODE_BACK) {
            long now = SystemClock.uptimeMillis();
            if (mSleepOverlay != null && !mSleepPreview) {
                // Sleep page visible just before the screen turns off (or while
                // the display is still on): Back wakes/dismisses the sleep page
                // instead of running an assigned Back gesture.
                if (event.getAction() == KeyEvent.ACTION_DOWN
                        && event.getRepeatCount() == 0) {
                    cancelBack();
                    mBackWakeBlockUntil = now + BACK_WAKE_BLOCK_MS;
                    noteUserActivity();
                }
                return true;
            }
            if (now < mBackWakeBlockUntil) {
                cancelBack();
                return true;
            }
            if (!EinkBackend.prefs(this).getBoolean(EinkBackend.KEY_BACK_ENABLED, true)) {
                return false;
            }
            if (mPm != null && !mPm.isInteractive()) return false;
            handleBackKey(event);
            return true;
        }
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            noteUserActivity();
        }
        return false;
    }

    private void handleBackKey(KeyEvent event) {
        if (event.isCanceled() || (event.getFlags() & KeyEvent.FLAG_CANCELED) != 0) {
            cancelBack();
            return;
        }
        switch (event.getAction()) {
            case KeyEvent.ACTION_DOWN: {
                if (event.getRepeatCount() != 0 || mBackDown) return;
                boolean second = mBackPendingSingle && mBackLastUp != 0
                        && event.getEventTime() - mBackLastUp >= 0
                        && event.getEventTime() - mBackLastUp <= BACK_DOUBLE_MS;
                if (mBackPendingSingle) {
                    mBackPendingSingle = false;
                    mMain.removeCallbacks(mBackSingle);
                    if (!second) dispatchBack("single");
                }
                mBackDown = true;
                mBackInLong = false;
                mBackDouble = second;
                if (second) {
                    dispatchBack("double");
                } else {
                    mMain.postDelayed(mBackLong, BACK_LONG_MS);
                }
                break;
            }
            case KeyEvent.ACTION_UP: {
                if (!mBackDown) return;
                mBackDown = false;
                mMain.removeCallbacks(mBackLong);
                if (!mBackInLong && !mBackDouble) {
                    mBackPendingSingle = true;
                    mBackLastUp = event.getEventTime();
                    mMain.postDelayed(mBackSingle, BACK_DOUBLE_MS);
                } else {
                    mBackPendingSingle = false;
                    mBackLastUp = 0;
                }
                break;
            }
            default:
                break;
        }
    }

    private void onBackLong() {
        if (mBackDown && !mBackInLong && !mBackDouble) {
            mBackInLong = true;
            dispatchBack("long");
        }
    }

    private void onBackSingle() {
        if (mBackPendingSingle) {
            mBackPendingSingle = false;
            mBackLastUp = 0;
            dispatchBack("single");
        }
    }

    private void cancelBack() {
        mMain.removeCallbacks(mBackLong);
        mMain.removeCallbacks(mBackSingle);
        mBackDown = false;
        mBackInLong = false;
        mBackDouble = false;
        mBackPendingSingle = false;
        mBackLastUp = 0;
    }

    private void dispatchBack(String press) {
        String key = "single".equals(press) ? EinkBackend.KEY_BACK_SINGLE
                : "double".equals(press) ? EinkBackend.KEY_BACK_DOUBLE
                                         : EinkBackend.KEY_BACK_LONG;
        String def = "single".equals(press) ? "back" : "double".equals(press) ? "home" : "panel";
        String action = EinkBackend.prefs(this).getString(key, def);
        if (action == null) action = def;
        noteUserActivity();
        switch (action) {
            case "home":
                performGlobalAction(GLOBAL_ACTION_HOME);
                break;
            case "recents":
                performGlobalAction(GLOBAL_ACTION_RECENTS);
                break;
            case "page_next":
                tapEdge(true);
                break;
            case "page_prev":
                tapEdge(false);
                break;
            case "panel":
                showPanel();
                break;
            case "cleanup":
                EinkBackend.requestCleanup();
                toast("E-ink refresh requested");
                break;
            case "vol_up": {
                AudioManager am = getSystemService(AudioManager.class);
                if (am != null) am.adjustStreamVolume(AudioManager.STREAM_MUSIC,
                        AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI);
                break;
            }
            case "vol_down": {
                AudioManager am = getSystemService(AudioManager.class);
                if (am != null) am.adjustStreamVolume(AudioManager.STREAM_MUSIC,
                        AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI);
                break;
            }
            case "power":
                performGlobalAction(GLOBAL_ACTION_POWER_DIALOG);
                break;
            case "lock":
                if (SleepPhotoStore.enabled(this) && mPm != null && mPm.isInteractive()) {
                    prepareAndShowSleepOverlay(false);
                    mMain.postDelayed(() -> performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN), 800);
                } else {
                    performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN);
                }
                break;
            case "sleep_toggle":
                SleepPhotoStore.setEnabled(this, !SleepPhotoStore.enabled(this));
                settingsChanged(this);
                scheduleSleepCountdown();
                refreshPanelState();
                break;
            case "none":
                break;
            case "back":
            default:
                performGlobalAction(GLOBAL_ACTION_BACK);
                break;
        }
    }

    private void tapEdge(boolean next) {
        if (mWm == null) return;
        Rect bounds = mWm.getCurrentWindowMetrics().getBounds();
        float x = bounds.left + bounds.width() * (next ? 0.90f : 0.10f);
        float y = bounds.top + bounds.height() * 0.50f;
        Path path = new Path();
        path.moveTo(x, y);
        GestureDescription.StrokeDescription stroke =
                new GestureDescription.StrokeDescription(path, 0, 10);
        GestureDescription gesture = new GestureDescription.Builder()
                .addStroke(stroke)
                .build();
        dispatchGesture(gesture, null, null);
    }

    private void noteUserActivity() {
        mLastActivity = SystemClock.elapsedRealtime();
        if (mSleepOverlay != null && !mSleepPreview) {
            removeSleepOverlay(true);
        }
        showBubbleIfAllowed();
        scheduleSleepCountdown();
    }

    // ------------------------------------------------------------ sleep screen

    private void scheduleSleepCountdown() {
        mSleepGeneration++;
        mMain.removeCallbacks(mSleepCountdown);
        if (mDestroyed || !SleepPhotoStore.enabled(this)) return;
        if (mPm != null && !mPm.isInteractive()) return;
        long timeout;
        try {
            timeout = Settings.System.getLong(getContentResolver(),
                    Settings.System.SCREEN_OFF_TIMEOUT, 60_000);
        } catch (Throwable ignored) {
            timeout = 60_000;
        }
        long elapsed = SystemClock.elapsedRealtime() - mLastActivity;
        long delay = Math.max(500, timeout - SLEEP_LEAD_MS - elapsed);
        mMain.postDelayed(mSleepCountdown, delay);
    }

    private void onSleepCountdown() {
        if (mDestroyed || !SleepPhotoStore.enabled(this)) return;
        if (mPm != null && !mPm.isInteractive()) return;
        long timeout;
        try {
            timeout = Settings.System.getLong(getContentResolver(),
                    Settings.System.SCREEN_OFF_TIMEOUT, 60_000);
        } catch (Throwable ignored) {
            timeout = 60_000;
        }
        long elapsed = SystemClock.elapsedRealtime() - mLastActivity;
        if (elapsed < timeout - SLEEP_LEAD_MS - 500) {
            scheduleSleepCountdown();
            return;
        }
        prepareAndShowSleepOverlay(false);
    }

    private void prepareAndShowSleepOverlay(boolean preview) {
        if (mDestroyed) { ackPendingPower(0); return; }
        if (!preview && !SleepPhotoStore.enabled(this)) { ackPendingPower(0); return; }
        if (mPm != null && !mPm.isInteractive()) { ackPendingPower(0); return; }
        if (mSleepOverlay != null) { ackPendingPower(preview ? 0 : 1); return; }
        final long gen = ++mSleepGeneration;
        mMain.removeCallbacks(mSleepCountdown);
        final boolean usePhoto = "photo".equals(EinkBackend.sleepStyle(this))
                && SleepPhotoStore.count(this) > 0;
        new Thread(() -> {
            Bitmap bmp = usePhoto ? SleepPhotoStore.load(this, !preview) : null;
            mMain.post(() -> {
                if (mDestroyed || gen != mSleepGeneration) {
                    if (bmp != null) bmp.recycle();
                    ackPendingPower(0);
                    return;
                }
                if (!preview && !SleepPhotoStore.enabled(this)) {
                    if (bmp != null) bmp.recycle();
                    ackPendingPower(0);
                    return;
                }
                showSleepOverlay(bmp, preview);
            });
        }, "EinkSleepPhoto").start();
    }

    private void showSleepOverlay(Bitmap bmp, boolean preview) {
        if (mSleepOverlay != null) { ackPendingPower(preview ? 0 : 1); return; }
        View view;
        if (bmp != null) {
            mSleepBitmap = bmp;
            SleepPhotoInfoView pv = new SleepPhotoInfoView(this, bmp);
            pv.setContentDescription("Sleep screen image");
            view = pv;
        } else {
            SleepInfoView info = new SleepInfoView(this);
            info.setContentDescription("Sleep screen");
            view = info;
        }
        WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.OPAQUE);
        params.gravity = Gravity.TOP | Gravity.LEFT;
        params.windowAnimations = 0;
        if (android.os.Build.VERSION.SDK_INT >= 31) params.setCanPlayMoveAnimation(false);
        params.setTitle("EinkCenterSleepScreen");
        try {
            params.setFitInsetsTypes(0);
        } catch (Throwable ignored) {}
        try {
            mWm.addView(view, params);
            mSleepOverlay = view;
            mSleepPreview = preview;
            mSleepShownAt = SystemClock.elapsedRealtime();
            mMain.removeCallbacks(mSleepWatchdog);
            mMain.removeCallbacks(mPreviewEnd);
            if (preview) {
                mMain.postDelayed(mPreviewEnd, PREVIEW_MS);
            } else {
                mMain.postDelayed(mSleepWatchdog, SLEEP_WATCHDOG_MS);
            }
            ackPendingPower(preview ? 0 : 1);
        } catch (Throwable t) {
            if (mSleepBitmap != null) {
                mSleepBitmap.recycle();
                mSleepBitmap = null;
            }
            ackPendingPower(0);
        }
    }

    private void removeSleepOverlay(boolean restoreBubble) {
        mMain.removeCallbacks(mSleepWatchdog);
        mMain.removeCallbacks(mPreviewEnd);
        View old = mSleepOverlay;
        mSleepOverlay = null;
        boolean wasPreview = mSleepPreview;
        mSleepPreview = false;
        if (old != null) {
            try {
                if (old.isAttachedToWindow()) mWm.removeViewImmediate(old);
            } catch (Throwable ignored) {}
        }
        if (mSleepBitmap != null) {
            mSleepBitmap.recycle();
            mSleepBitmap = null;
        }
        if (restoreBubble) {
            showBubbleIfAllowed();
            if (!wasPreview) {
                mLastActivity = SystemClock.elapsedRealtime();
                scheduleSleepCountdown();
            }
        }
    }

    private void onSleepWatchdog() {
        if (mDestroyed || mSleepOverlay == null || mSleepPreview) return;
        boolean interactive = mPm != null && mPm.isInteractive();
        boolean stale = SystemClock.elapsedRealtime() - mSleepShownAt >= SLEEP_STALE_MS;
        if (mSleepOverlay == null || !mSleepOverlay.isAttachedToWindow()
                || (stale && interactive)) {
            removeSleepOverlay(true);
            return;
        }
        mMain.postDelayed(mSleepWatchdog, SLEEP_WATCHDOG_MS);
    }

    // ------------------------------------------------------------ floating bubble

    private boolean interactiveAndUnlocked() {
        if (mPm != null && !mPm.isInteractive()) return false;
        if (mKeyguard != null && mKeyguard.isKeyguardLocked()) return false;
        return true;
    }

    private void showBubbleIfAllowed() {
        if (mDestroyed || mPanelOpen || mSleepOverlay != null) return;
        if (!interactiveAndUnlocked()) return;
        if (!EinkBackend.prefs(this).getBoolean(EinkBackend.KEY_BUBBLE, true)) return;
        if (mBubble != null) return;
        int size = dp(58);
        TextView bubble = new TextView(this);
        bubble.setText("E");
        bubble.setTextColor(Color.WHITE);
        bubble.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24);
        bubble.setTypeface(Typeface.DEFAULT_BOLD);
        bubble.setGravity(Gravity.CENTER);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(INK);
        bubble.setBackground(bg);
        bubble.setContentDescription("E-ink Center");

        DisplayMetrics dm = getResources().getDisplayMetrics();
        int x = mPrefs.getInt(EinkBackend.KEY_BUBBLE_X, dm.widthPixels - size - dp(4));
        int y = mPrefs.getInt(EinkBackend.KEY_BUBBLE_Y, dm.heightPixels / 2);
        x = EinkBackend.clamp(x, 0, Math.max(0, dm.widthPixels - size));
        y = EinkBackend.clamp(y, 0, Math.max(0, dm.heightPixels - size));
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                size, size,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.LEFT;
        lp.x = x;
        lp.y = y;
        lp.windowAnimations = 0;
        lp.setTitle("EinkCenterBubble");
        try {
            lp.setFitInsetsTypes(0);
        } catch (Throwable ignored) {}
        bubble.setOnTouchListener(new BubbleTouch());
        try {
            mWm.addView(bubble, lp);
            mBubble = bubble;
            mBubbleParams = lp;
        } catch (Throwable ignored) {}
    }

    private void removeBubble() {
        View old = mBubble;
        mBubble = null;
        mBubbleParams = null;
        if (old != null) {
            try {
                if (old.isAttachedToWindow()) mWm.removeViewImmediate(old);
            } catch (Throwable ignored) {}
        }
    }

    private final class BubbleTouch implements View.OnTouchListener {
        private float mDownRawX, mDownRawY;
        private int mStartX, mStartY;
        private boolean mMoved;
        private boolean mLongPressed;
        private final Runnable mLongPress = () -> {
            mLongPressed = true;
            openMainActivity(null);
        };

        @Override
        public boolean onTouch(View v, MotionEvent ev) {
            if (mBubbleParams == null) return false;
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    mDownRawX = ev.getRawX();
                    mDownRawY = ev.getRawY();
                    mStartX = mBubbleParams.x;
                    mStartY = mBubbleParams.y;
                    mMoved = false;
                    mLongPressed = false;
                    mMain.postDelayed(mLongPress, 600);
                    noteUserActivity();
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    float dx = ev.getRawX() - mDownRawX;
                    float dy = ev.getRawY() - mDownRawY;
                    int slop = ViewConfiguration.get(EinkAccessibilityService.this)
                            .getScaledTouchSlop();
                    if (Math.abs(dx) > slop || Math.abs(dy) > slop) {
                        mMoved = true;
                        mMain.removeCallbacks(mLongPress);
                    }
                    if (mMoved && mBubbleParams != null) {
                        DisplayMetrics dm = getResources().getDisplayMetrics();
                        int size = dp(58);
                        int nx = EinkBackend.clamp(mStartX + (int) dx, 0,
                                Math.max(0, dm.widthPixels - size));
                        int ny = EinkBackend.clamp(mStartY + (int) dy, 0,
                                Math.max(0, dm.heightPixels - size));
                        mBubbleParams.x = nx;
                        mBubbleParams.y = ny;
                        try {
                            mWm.updateViewLayout(v, mBubbleParams);
                        } catch (Throwable ignored) {}
                    }
                    return true;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    mMain.removeCallbacks(mLongPress);
                    if (mMoved && mBubbleParams != null) {
                        mPrefs.edit()
                                .putInt(EinkBackend.KEY_BUBBLE_X, mBubbleParams.x)
                                .putInt(EinkBackend.KEY_BUBBLE_Y, mBubbleParams.y)
                                .apply();
                    } else if (!mLongPressed && ev.getActionMasked() == MotionEvent.ACTION_UP) {
                        togglePanel(null);
                    }
                    return true;
                default:
                    return false;
            }
        }
    }

    // ------------------------------------------------------------ floating panel

    private void showPanel() {
        if (mDestroyed || mPanelOpen || mSleepOverlay != null) return;
        removeBubble();
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(18);
        content.setPadding(pad, pad, pad, pad);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(PAPER);
        bg.setStroke(dp(2), INK);
        bg.setCornerRadius(dp(2));
        content.setBackground(bg);
        content.setOnTouchListener((v, e) -> {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) noteUserActivity();
            return false;
        });

        // Header
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = label("E-ink Center", 26, INK, true);
        header.addView(title, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView close = pillButton("Close", false, this::hidePanel);
        header.addView(close);
        content.addView(header);

        mPanelHint = label("", 15, MUTED, false);
        mPanelHint.setPadding(0, dp(2), 0, dp(8));
        content.addView(mPanelHint);

        // Per-app mode grid: 4 + 4 (the last cell clears the app override)
        mModeButtons.clear();
        int panelCells = EinkBackend.MODES.length + 1;
        for (int rowStart = 0; rowStart < panelCells; rowStart += 4) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (int i = rowStart; i < Math.min(rowStart + 4, panelCells); i++) {
                final boolean isDefaultCell = i >= EinkBackend.MODES.length;
                final String key = isDefaultCell ? PANEL_DEFAULT : EinkBackend.MODES[i];
                TextView b = new TextView(this);
                b.setText(isDefaultCell ? "Use default" : EinkBackend.MODE_LABELS[i]);
                b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
                b.setTypeface(Typeface.DEFAULT_BOLD);
                b.setGravity(Gravity.CENTER);
                b.setMinHeight(dp(52));
                b.setPadding(dp(4), dp(6), dp(4), dp(6));
                b.setOnClickListener(v -> {
                    noteUserActivity();
                    if (isDefaultCell) {
                        clearPanelAppMode();
                    } else {
                        setPanelMode(key);
                    }
                });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                lp.setMargins(dp(3), dp(3), dp(3), dp(3));
                row.addView(b, lp);
                mModeButtons.put(key, b);
            }
            content.addView(row);
        }

        // Action row 1
        LinearLayout actions1 = new LinearLayout(this);
        actions1.setOrientation(LinearLayout.HORIZONTAL);
        TextView clean = actionButton("Clean screen", () -> {
            noteUserActivity();
            if (EinkBackend.requestCleanup()) toast("Cleanup requested");
            else toast("Could not write command file");
        });
        mSleepBtn = actionButton("Sleep screen", () -> {
            noteUserActivity();
            boolean next = !SleepPhotoStore.enabled(this);
            if (next && SleepPhotoStore.count(this) == 0) {
                toast("Add sleep images in Settings first");
            }
            SleepPhotoStore.setEnabled(this, next);
            refreshPanelState();
            scheduleSleepCountdown();
        });
        actions1.addView(clean, rowLp(3));
        actions1.addView(mSleepBtn, rowLp(3));
        content.addView(actions1);

        // Action row 2
        LinearLayout actions2 = new LinearLayout(this);
        actions2.setOrientation(LinearLayout.HORIZONTAL);
        TextView add = actionButton("Add images", () -> {
            noteUserActivity();
            hidePanel();
            openMainActivity(MainActivity.ACTION_ADD_PHOTOS);
        });
        TextView preview = actionButton("Preview sleep", () -> {
            noteUserActivity();
            hidePanel();
            prepareAndShowSleepOverlay(true);
        });
        actions2.addView(add, rowLp(3));
        actions2.addView(preview, rowLp(3));
        content.addView(actions2);

        // Master low-latency raw pen toggle
        LinearLayout penRow = new LinearLayout(this);
        penRow.setOrientation(LinearLayout.HORIZONTAL);
        mPenBtn = actionButton("Low-latency pen: ON", () -> {
            noteUserActivity();
            boolean next = !EinkBackend.penEnabled(this);
            EinkBackend.setPenEnabled(this, next);
            if (!next || mSystemUiBoost) {
                EinkBackend.writePenEnabled(false);
            } else if (mForegroundPackage == null
                    || mForegroundPackage.equals(getPackageName())) {
                // Panel opened from E-ink Center before an app is tracked:
                // enable raw pen immediately; the next foreground event syncs
                // any per-app override.
                EinkBackend.writePenEnabled(true);
            } else {
                EinkBackend.syncPenForApp(this, mForegroundPackage);
            }
            refreshPanelState();
        });
        penRow.addView(mPenBtn, rowLp(3));
        content.addView(penRow);

        // Frontlight
        mBrLabel = label("Brightness", 16, INK, true);
        mBrLabel.setPadding(0, dp(8), 0, 0);
        content.addView(mBrLabel);
        mBrBar = new SeekBar(this);
        mBrBar.setMax(EinkBackend.BR_MAX);
        mBrBar.setOnSeekBarChangeListener(new SimpleSeek() {
            @Override public void onProgressChanged(SeekBar bar, int value, boolean fromUser) {
                mBrLabel.setText("Brightness  " + value + " / " + EinkBackend.BR_MAX);
                if (fromUser && !mUpdatingPanel) {
                    noteUserActivity();
                    EinkBackend.setBrightness(EinkAccessibilityService.this, value);
                }
            }
        });
        content.addView(mBrBar);

        mWtLabel = label("Warmth", 16, INK, true);
        mWtLabel.setPadding(0, dp(6), 0, 0);
        content.addView(mWtLabel);
        mWtBar = new SeekBar(this);
        mWtBar.setMax(EinkBackend.CT_MAX);
        mWtBar.setOnSeekBarChangeListener(new SimpleSeek() {
            @Override public void onProgressChanged(SeekBar bar, int value, boolean fromUser) {
                mWtLabel.setText("Warmth  " + value + " / " + EinkBackend.CT_MAX);
                if (fromUser && !mUpdatingPanel) {
                    noteUserActivity();
                    EinkBackend.setWarmth(EinkAccessibilityService.this, value);
                }
            }
        });
        content.addView(mWtBar);

        // Media volume
        AudioManager volumeManager = getSystemService(AudioManager.class);
        final int volMax = Math.max(1, volumeManager != null
                ? volumeManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC) : 1);
        mVolLabel = label("Volume", 16, INK, true);
        mVolLabel.setPadding(0, dp(8), 0, 0);
        content.addView(mVolLabel);
        mVolBar = new SeekBar(this);
        mVolBar.setMax(volMax);
        mVolBar.setOnSeekBarChangeListener(new SimpleSeek() {
            @Override public void onProgressChanged(SeekBar bar, int value, boolean fromUser) {
                mVolLabel.setText("Volume  " + value + " / " + volMax);
                if (fromUser && !mUpdatingPanel) {
                    noteUserActivity();
                    AudioManager am = getSystemService(AudioManager.class);
                    if (am != null) {
                        try {
                            am.setStreamVolume(AudioManager.STREAM_MUSIC, value, 0);
                        } catch (Throwable ignored) {}
                    }
                }
            }
        });
        content.addView(mVolBar);

        // Bottom row
        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.HORIZONTAL);
        mBubbleBtn = actionButton("Bubble", () -> {
            noteUserActivity();
            boolean on = !EinkBackend.prefs(this)
                    .getBoolean(EinkBackend.KEY_BUBBLE, true);
            EinkBackend.prefs(this).edit().putBoolean(EinkBackend.KEY_BUBBLE, on).apply();
            refreshPanelState();
            if (on) showBubbleIfAllowed();
        });
        TextView settings = actionButton("Settings", () -> {
            noteUserActivity();
            hidePanel();
            openMainActivity(null);
        });
        bottom.addView(mBubbleBtn, rowLp(3));
        bottom.addView(settings, rowLp(3));
        content.addView(bottom);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.TRANSPARENT);
        scroll.addView(content);
        scroll.setOnTouchListener((v, e) -> {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) noteUserActivity();
            return false;
        });

        DisplayMetrics dm = getResources().getDisplayMetrics();
        int width = Math.min(dm.widthPixels - dp(24), dp(820));
        // Full-screen transparent overlay so a tap outside the panel is caught
        // and dismisses it instead of reaching the app underneath.
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.TRANSPARENT);
        FrameLayout.LayoutParams panelLp = new FrameLayout.LayoutParams(
                width, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        root.addView(scroll, panelLp);
        final boolean[] outsideDown = {false};
        root.setOnTouchListener((v, e) -> {
            float x = e.getX();
            float y = e.getY();
            boolean inside = x >= scroll.getLeft() && x < scroll.getRight()
                    && y >= scroll.getTop() && y < scroll.getBottom();
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    if (!inside) {
                        outsideDown[0] = true;
                        noteUserActivity();
                        return true;
                    }
                    outsideDown[0] = false;
                    return true;
                case MotionEvent.ACTION_MOVE:
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (outsideDown[0]) {
                        outsideDown[0] = false;
                        if (e.getActionMasked() == MotionEvent.ACTION_UP) hidePanel();
                    }
                    return true;
                default:
                    return false;
            }
        });
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.LEFT;
        lp.windowAnimations = 0;
        lp.setTitle("EinkCenterPanel");
        try {
            lp.setFitInsetsTypes(0);
        } catch (Throwable ignored) {}
        try {
            mWm.addView(root, lp);
            mPanel = root;
            mPanelOpen = true;
            refreshPanelState();
        } catch (Throwable t) {
            mPanel = null;
            mPanelOpen = false;
            showBubbleIfAllowed();
        }
    }

    private void hidePanel() {
        View old = mPanel;
        mPanel = null;
        mPanelOpen = false;
        if (old != null) {
            try {
                if (old.isAttachedToWindow()) mWm.removeViewImmediate(old);
            } catch (Throwable ignored) {}
        }
        showBubbleIfAllowed();
    }

    private void refreshPanelState() {
        if (!mPanelOpen || mPanel == null) return;
        mUpdatingPanel = true;
        String cur = EinkBackend.currentMode();
        String pkg = mForegroundPackage;
        String profile = (pkg != null && !pkg.equals(getPackageName()))
                ? EinkBackend.appMode(this, pkg) : null;
        for (Map.Entry<String, TextView> e : mModeButtons.entrySet()) {
            if (PANEL_DEFAULT.equals(e.getKey())) {
                boolean on = profile == null;
                stylePill(e.getValue(), on);
                e.getValue().setText(on ? "\u25B6 Use default" : "Use default");
            } else {
                boolean on = e.getKey().equals(cur);
                stylePill(e.getValue(), on);
                e.getValue().setText(on ? "\u25B6 " + EinkBackend.modeLabel(e.getKey())
                        : EinkBackend.modeLabel(e.getKey()));
            }
        }
        if (mPanelHint != null) {
            int n = SleepPhotoStore.count(this);
            String appLine;
            if (pkg == null) {
                appLine = "App: default ("
                        + EinkBackend.modeLabel(EinkBackend.globalMode(this)) + ")";
            } else if (pkg.equals(getPackageName())) {
                appLine = "App: E-ink Center (default mode)";
            } else {
                appLine = "App: " + foregroundLabel() + (profile == null
                        ? " (default " + EinkBackend.modeLabel(EinkBackend.globalMode(this)) + ")"
                        : " (" + EinkBackend.modeLabel(profile) + " saved)");
            }
            mPanelHint.setText(appLine + "\n" + EinkBackend.modeHint(cur) + "\nSleep images: "
                    + n + (SleepPhotoStore.enabled(this) ? " (on)" : " (off)")
                    + "\nPage refresh: "
                    + EinkBackend.pageRefreshLabel(EinkBackend.pageRefresh(this)));
        }
        if (mSleepBtn != null) {
            boolean on = SleepPhotoStore.enabled(this);
            mSleepBtn.setText("Sleep screen: " + (on ? "ON" : "OFF"));
            stylePill(mSleepBtn, on);
        }
        if (mBubbleBtn != null) {
            boolean on = EinkBackend.prefs(this).getBoolean(EinkBackend.KEY_BUBBLE, true);
            mBubbleBtn.setText("Bubble: " + (on ? "ON" : "OFF"));
            stylePill(mBubbleBtn, on);
        }
        if (mBrBar != null) {
            int br = EinkBackend.brightness();
            mBrBar.setProgress(br);
            mBrLabel.setText("Brightness  " + br + " / " + EinkBackend.BR_MAX);
        }
        if (mWtBar != null) {
            int wt = EinkBackend.warmth();
            mWtBar.setProgress(wt);
            mWtLabel.setText("Warmth  " + wt + " / " + EinkBackend.CT_MAX);
        }
        if (mPenBtn != null) {
            boolean on = EinkBackend.penEnabled(this);
            mPenBtn.setText("Low-latency pen: " + (on ? "ON" : "OFF"));
            stylePill(mPenBtn, on);
        }
        if (mVolBar != null) {
            AudioManager am = getSystemService(AudioManager.class);
            int vmax = Math.max(1, am != null
                    ? am.getStreamMaxVolume(AudioManager.STREAM_MUSIC) : 1);
            int vol = am != null ? am.getStreamVolume(AudioManager.STREAM_MUSIC) : 0;
            vol = Math.max(0, Math.min(vmax, vol));
            mVolBar.setMax(vmax);
            mVolBar.setProgress(vol);
            mVolLabel.setText("Volume  " + vol + " / " + vmax);
        }
        mUpdatingPanel = false;
    }

    private TextView actionButton(String text, Runnable onClick) {
        TextView b = new TextView(this);
        b.setText(text);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(dp(48));
        b.setPadding(dp(4), dp(6), dp(4), dp(6));
        b.setOnClickListener(v -> onClick.run());
        stylePill(b, false);
        return b;
    }

    private TextView pillButton(String text, boolean selected, Runnable onClick) {
        TextView b = new TextView(this);
        b.setText(text);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(14), dp(8), dp(14), dp(8));
        b.setOnClickListener(v -> onClick.run());
        stylePill(b, selected);
        return b;
    }

    private void stylePill(TextView v, boolean selected) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(selected ? INK : PAPER);
        g.setStroke(dp(2), INK);
        g.setCornerRadius(dp(2));
        v.setBackground(g);
        v.setTextColor(selected ? Color.WHITE : INK);
    }

    private LinearLayout.LayoutParams rowLp(int marginDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMargins(dp(marginDp), dp(marginDp), dp(marginDp), dp(marginDp));
        return lp;
    }

    private TextView label(String text, int sizeSp, int color, boolean bold) {
        TextView v = new TextView(this);
        v.setText(text);
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp);
        v.setTextColor(color);
        if (bold) v.setTypeface(Typeface.DEFAULT_BOLD);
        return v;
    }

    private void openMainActivity(String action) {
        Intent i = new Intent(this, MainActivity.class);
        if (action != null) i.setAction(action);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        try {
            startActivity(i);
        } catch (Throwable ignored) {}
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
