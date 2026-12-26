package org.onyx.einkcenter.note3;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.BatteryManager;
import android.text.TextPaint;
import android.text.TextUtils;
import android.text.format.DateFormat;
import android.view.View;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;

/**
 * Polaroid-style sleep page: the chosen photo in a white frame whose deeper bottom edge holds
 * the time, date, weather (icon + temperature + city/condition) and battery.
 */
final class SleepPhotoInfoView extends View {
    private static final float FRAME_SHARE = 0.08f;
    private static final float BOTTOM_SHARE = 0.19f;

    private final Bitmap mPhoto;
    private final SleepWeather.Info mWeather;
    private final long mNow;
    private int mBatteryLevel = -1;
    private boolean mCharging;

    private final Paint mPhotoPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mClockPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Rect mSrc = new Rect();
    private final Rect mDst = new Rect();
    private final Rect mBounds = new Rect();
    private final TextPaint mEllipsisPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);

    SleepPhotoInfoView(Context context, Bitmap photo) {
        super(context);
        mPhoto = photo;
        setBackgroundColor(Color.WHITE);
        setContentDescription("Sleep screen image");
        mNow = System.currentTimeMillis();
        SleepWeather.Info w = SleepWeather.load(context);
        if (w != null && mNow - w.fetchedMs > 12L * 60 * 60 * 1000) w = null;
        mWeather = w;
        try {
            Intent b = context.registerReceiver(null,
                    new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (b != null) {
                int level = b.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
                int scale = b.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
                if (level >= 0 && scale > 0) mBatteryLevel = Math.round(level * 100f / scale);
                int st = b.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
                mCharging = st == BatteryManager.BATTERY_STATUS_CHARGING
                        || st == BatteryManager.BATTERY_STATUS_FULL;
            }
        } catch (Throwable ignored) {}
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0 || mPhoto == null) return;
        canvas.drawColor(Color.WHITE);

        float u = Math.min(Math.min(w, h), h * 0.72f);
        float text = u * 0.036f;
        float small = u * 0.032f;
        int frame = Math.round(Math.min(w, h) * FRAME_SHARE);
        int bottom = Math.round(Math.min(w, h) * BOTTOM_SHARE);
        int dw = w - 2 * frame;
        int dh = h - frame - bottom;

        // Photo, centre-cropped into the frame.
        int pw = mPhoto.getWidth();
        int ph = mPhoto.getHeight();
        float scale = Math.max((float) dw / pw, (float) dh / ph);
        int cw = Math.min(pw, Math.round(dw / scale));
        int ch = Math.min(ph, Math.round(dh / scale));
        mSrc.set((pw - cw) / 2, (ph - ch) / 2, (pw - cw) / 2 + cw, (ph - ch) / 2 + ch);
        mDst.set(frame, frame, w - frame, h - bottom);
        canvas.drawBitmap(mPhoto, mSrc, mDst, mPhotoPaint);

        // Bottom frame.
        Typeface regular = Typeface.create("sans-serif", Typeface.NORMAL);
        Typeface medium = Typeface.create("sans-serif-medium", Typeface.NORMAL);
        float line = text * 1.75f;
        float cap = capForSize(medium, text);
        float base1 = h - bottom + (bottom - cap - line) / 2f + cap;
        float base2 = base1 + line;
        float x = frame;
        float right = w - frame;

        boolean is24 = DateFormat.is24HourFormat(getContext());
        Calendar now = Calendar.getInstance();
        now.setTimeInMillis(mNow);
        int hour = is24 ? now.get(Calendar.HOUR_OF_DAY) : now.get(Calendar.HOUR);
        if (!is24 && hour == 0) hour = 12;
        String time = String.format(Locale.ROOT, is24 ? "%02d:%02d" : "%d:%02d",
                hour, now.get(Calendar.MINUTE));
        String datePattern = DateFormat.getBestDateTimePattern(Locale.getDefault(), "EEEdMMM");
        String date = new SimpleDateFormat(datePattern, Locale.getDefault())
                .format(new Date(mNow));

        // Clock paint: digits span both lines.
        mClockPaint.setColor(Color.BLACK);
        mClockPaint.setTypeface(medium);
        mClockPaint.setTextAlign(Paint.Align.LEFT);
        mClockPaint.setTextSize(100f);
        mClockPaint.getTextBounds("0", 0, 1, mBounds);
        float clockSize = 100f * (line + cap) / Math.max(1, mBounds.height());
        mClockPaint.setTextSize(clockSize);
        float clockWidth = mClockPaint.measureText(time);

        // Line 1 fitting: date + weather + battery beside the clock.
        float text1 = text;
        float cap1 = cap;
        float gap = text * 0.9f;
        float dateW = measure(medium, text1, date);
        float weatherW = weatherWidth(cap1, text1);
        float batteryW = batteryWidth(cap1, text1);
        float over = x + clockWidth + gap + dateW
                + (weatherW > 0 ? gap * 0.75f + weatherW : 0f)
                + (batteryW > 0 ? gap * 0.75f + batteryW : 0f) + 2f - right;
        if (over > 0) {
            text1 = small;
            cap1 = capForSize(regular, text1);
            gap = text * 0.9f;
            dateW = measure(medium, text1, date);
            weatherW = weatherWidth(cap1, text1);
            batteryW = batteryWidth(cap1, text1);
            over = x + clockWidth + gap + dateW
                    + (weatherW > 0 ? gap * 0.75f + weatherW : 0f)
                    + (batteryW > 0 ? gap * 0.75f + batteryW : 0f) + 2f - right;
        }
        float drawClockSize = clockSize;
        if (over > 0) {
            drawClockSize = clockSize * Math.max(0.55f, 1f - over / Math.max(1f, clockWidth));
        }
        mClockPaint.setTextSize(drawClockSize);
        canvas.drawText(time, x, base2, mClockPaint);
        float afterClock = x + mClockPaint.measureText(time) + gap;

        // Date (semibold).
        mPaint.setColor(Color.BLACK);
        mPaint.setTypeface(medium);
        mPaint.setTextSize(text1);
        mPaint.setTextAlign(Paint.Align.LEFT);
        canvas.drawText(date, afterClock, base1, mPaint);

        // Battery on the right.
        if (batteryW > 0) {
            drawBattery(canvas, right - batteryW, base1, cap1, text1);
        }

        // Weather icon + temperature between the date and the battery.
        if (mWeather != null) {
            float weatherX = afterClock + dateW + gap * 0.75f;
            float avail = right - (batteryW > 0 ? batteryW + gap * 0.75f : 0f) - weatherX;
            mPaint.setTypeface(regular);
            mPaint.setTextSize(text1);
            String temp = Math.round(mWeather.celsius) + "\u00b0C";
            float tw = mPaint.measureText(temp);
            float iconSize = cap1 * 1.5f;
            if (iconSize + text1 * 0.35f + tw <= avail) {
                SleepInfoView.drawWeatherIcon(canvas, weatherX + iconSize / 2f,
                        base1 - cap1 / 2f, iconSize, mWeather.code, mWeather.day);
                canvas.drawText(temp, weatherX + iconSize + text1 * 0.35f, base1, mPaint);
            }
        }

        // Line 2: city and condition.
        if (mWeather != null) {
            mPaint.setTypeface(regular);
            mPaint.setTextSize(small);
            String line2 = mWeather.city + "  \u00b7  " + mWeather.condition;
            float avail2 = right - afterClock;
            if (avail2 > small * 2) {
                mEllipsisPaint.set(mPaint);
                CharSequence ell = TextUtils.ellipsize(line2, mEllipsisPaint, avail2,
                        TextUtils.TruncateAt.END);
                canvas.drawText(ell.toString(), afterClock, base2, mPaint);
            }
        }
    }

    private float capForSize(Typeface tf, float size) {
        mPaint.setTypeface(tf);
        mPaint.setTextSize(size);
        mPaint.getTextBounds("0", 0, 1, mBounds);
        return mBounds.height();
    }

    private float measure(Typeface tf, float size, String s) {
        mPaint.setTypeface(tf);
        mPaint.setTextSize(size);
        return mPaint.measureText(s);
    }

    private float weatherWidth(float cap, float textSize) {
        if (mWeather == null) return 0f;
        String temp = Math.round(mWeather.celsius) + "\u00b0C";
        return cap * 1.5f + textSize * 0.35f + measure(
                Typeface.create("sans-serif", Typeface.NORMAL), textSize, temp);
    }

    private float batteryWidth(float cap, float textSize) {
        if (mBatteryLevel < 0) return 0f;
        float h = cap * 1.25f;
        float w = h * 2.1f;
        return w + textSize * 0.45f + measure(
                Typeface.create("sans-serif", Typeface.NORMAL), textSize * 0.95f,
                mBatteryLevel + "%");
    }

    private void drawBattery(Canvas c, float x, float base, float cap, float textSize) {
        if (mBatteryLevel < 0) return;
        float h = cap * 1.25f;
        float w = h * 2.1f;
        float mid = base - cap / 2f;
        float top = mid - h / 2f;
        float stroke = Math.max(1.5f, cap * 0.09f);
        mStroke.setColor(Color.BLACK);
        mStroke.setStyle(Paint.Style.STROKE);
        mStroke.setStrokeWidth(stroke);
        mStroke.setStrokeCap(Paint.Cap.ROUND);
        mStroke.setStrokeJoin(Paint.Join.ROUND);
        c.drawRoundRect(new RectF(x, top, x + w, top + h), h * 0.12f, h * 0.12f, mStroke);
        float nubH = h * 0.42f;
        c.drawLine(x + w + stroke, mid - nubH / 2f, x + w + stroke, mid + nubH / 2f, mStroke);
        float inset = stroke * 1.4f;
        float fillW = (w - inset * 2) * Math.max(0, Math.min(100, mBatteryLevel)) / 100f;
        mStroke.setStyle(Paint.Style.FILL);
        if (fillW > 0) {
            c.drawRect(x + inset, top + inset, x + inset + fillW, top + h - inset, mStroke);
        }
        if (mCharging) {
            Path bolt = new Path();
            float cx = x + w / 2f;
            bolt.moveTo(cx + h * 0.10f, top - h * 0.05f);
            bolt.lineTo(cx - h * 0.14f, mid + h * 0.03f);
            bolt.lineTo(cx + h * 0.03f, mid + h * 0.03f);
            bolt.lineTo(cx - h * 0.10f, top + h * 1.05f);
            bolt.lineTo(cx + h * 0.16f, mid - h * 0.06f);
            bolt.lineTo(cx - h * 0.01f, mid - h * 0.06f);
            bolt.close();
            mStroke.setColor(Color.WHITE);
            c.drawPath(bolt, mStroke);
        }
        mPaint.setColor(Color.BLACK);
        mPaint.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        mPaint.setTextSize(textSize * 0.95f);
        mPaint.setTextAlign(Paint.Align.LEFT);
        c.drawText(mBatteryLevel + "%", x + w + stroke * 0.45f + textSize * 0.35f,
                base, mPaint);
    }
}
