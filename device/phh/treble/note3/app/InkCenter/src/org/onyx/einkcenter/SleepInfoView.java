package org.onyx.einkcenter.note3;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.os.BatteryManager;
import android.text.format.DateFormat;
import android.view.View;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Black-on-white info page used as the sleep screen (time, date, battery, weather). */
final class SleepInfoView extends View {
    private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final SleepWeather.Info mWeather;
    private final long mNow;
    private int mBatteryLevel = -1;
    private boolean mCharging;

    SleepInfoView(Context context) {
        super(context);
        setBackgroundColor(Color.WHITE);
        setContentDescription("Sleep screen");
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
        if (w <= 0 || h <= 0) return;
        float s = Math.min(w, h);
        canvas.drawColor(Color.WHITE);
        mPaint.setColor(Color.BLACK);

        // Battery, small, at the top.
        if (mBatteryLevel >= 0) {
            mPaint.setTextAlign(Paint.Align.CENTER);
            mPaint.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
            mPaint.setTextSize(s * 0.038f);
            String bat = (mCharging ? "Charging  " : "") + mBatteryLevel + " %";
            canvas.drawText(bat, w / 2f, s * 0.085f, mPaint);
        }

        // Big time and date.
        boolean is24 = DateFormat.is24HourFormat(getContext());
        String timePattern = DateFormat.getBestDateTimePattern(Locale.getDefault(),
                is24 ? "Hm" : "hm");
        String time = new SimpleDateFormat(timePattern, Locale.getDefault())
                .format(new Date(mNow));
        String datePattern = DateFormat.getBestDateTimePattern(Locale.getDefault(),
                "EEEEMMMMd");
        String date = new SimpleDateFormat(datePattern, Locale.getDefault())
                .format(new Date(mNow));

        mPaint.setTextAlign(Paint.Align.CENTER);
        mPaint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        float timeSize = s * 0.30f;
        mPaint.setTextSize(timeSize);
        float tw = mPaint.measureText(time);
        if (tw > w * 0.88f) {
            timeSize *= (w * 0.88f) / tw;
            mPaint.setTextSize(timeSize);
        }
        canvas.drawText(time, w / 2f, h * 0.40f, mPaint);

        mPaint.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        mPaint.setTextSize(s * 0.066f);
        canvas.drawText(date, w / 2f, h * 0.475f, mPaint);

        // Weather line, centred near the bottom.
        if (mWeather != null) {
            String temp = Math.round(mWeather.celsius) + "\u00b0C";
            String text = mWeather.city + "  \u00b7  " + temp + "  \u00b7  " + mWeather.condition;
            mPaint.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
            float textSize = s * 0.052f;
            mPaint.setTextSize(textSize);
            float maxW = w * 0.86f;
            float iconSize = textSize * 1.45f;
            float gap = textSize * 0.35f;
            float textW = mPaint.measureText(text);
            if (iconSize + gap + textW > maxW) {
                textSize *= (maxW - iconSize - gap) / textW;
                textSize = Math.max(textSize, s * 0.032f);
                mPaint.setTextSize(textSize);
                iconSize = textSize * 1.45f;
                gap = textSize * 0.35f;
                textW = mPaint.measureText(text);
            }
            float total = iconSize + gap + textW;
            float x0 = (w - total) / 2f;
            float baseline = h - s * 0.085f;
            drawWeatherIcon(canvas, x0 + iconSize / 2f, baseline - textSize * 0.32f,
                    iconSize, mWeather.code, mWeather.day);
            mPaint.setTextAlign(Paint.Align.LEFT);
            canvas.drawText(text, x0 + iconSize + gap, baseline, mPaint);
        }
    }

    static void drawWeatherIcon(Canvas c, float cx, float cy, float size, int code,
                                boolean day) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(Color.BLACK);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(2f, size * 0.055f));
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        float u = size / 2f;

        if (code == 0 || code == 1) {
            if (day) {
                c.drawCircle(cx, cy, u * 0.38f, p);
                for (int i = 0; i < 8; i++) {
                    double a = Math.PI * i / 4.0;
                    c.drawLine(cx + (float) Math.cos(a) * u * 0.62f,
                            cy + (float) Math.sin(a) * u * 0.62f,
                            cx + (float) Math.cos(a) * u * 0.88f,
                            cy + (float) Math.sin(a) * u * 0.88f, p);
                }
            } else {
                Path moon = new Path();
                moon.addCircle(cx, cy, u * 0.62f, Path.Direction.CW);
                moon.addCircle(cx + u * 0.34f, cy - u * 0.18f, u * 0.56f, Path.Direction.CCW);
                p.setStyle(Paint.Style.FILL);
                c.drawPath(moon, p);
            }
            return;
        }
        if (code == 2) {
            drawSun(c, cx - u * 0.28f, cy - u * 0.30f, u * 0.55f, p, day);
            drawCloud(c, cx + u * 0.10f, cy + u * 0.12f, u * 1.05f, p);
            return;
        }
        if (code == 45 || code == 48) {
            drawCloud(c, cx, cy - u * 0.20f, u * 1.15f, p);
            c.drawLine(cx - u * 0.62f, cy + u * 0.36f, cx + u * 0.62f, cy + u * 0.36f, p);
            c.drawLine(cx - u * 0.45f, cy + u * 0.66f, cx + u * 0.45f, cy + u * 0.66f, p);
            return;
        }
        float cloudY = (code >= 51 && code <= 57) || (code >= 61 && code <= 67)
                || (code >= 71 && code <= 77) || (code >= 80 && code <= 86)
                || code >= 95 ? cy - u * 0.28f : cy;
        drawCloud(c, cx, cloudY, u * 1.15f, p);
        if (code >= 51 && code <= 57) {
            c.drawPoint(cx - u * 0.35f, cy + u * 0.44f, p);
            c.drawPoint(cx, cy + u * 0.54f, p);
            c.drawPoint(cx + u * 0.35f, cy + u * 0.44f, p);
        } else if ((code >= 61 && code <= 67) || (code >= 80 && code <= 82)) {
            c.drawLine(cx - u * 0.37f, cy + u * 0.38f, cx - u * 0.48f, cy + u * 0.72f, p);
            c.drawLine(cx + u * 0.02f, cy + u * 0.38f, cx - u * 0.09f, cy + u * 0.72f, p);
            c.drawLine(cx + u * 0.41f, cy + u * 0.38f, cx + u * 0.30f, cy + u * 0.72f, p);
        } else if ((code >= 71 && code <= 77) || code == 85 || code == 86) {
            for (int i = -1; i <= 1; i++) {
                float x = cx + i * u * 0.42f;
                float y = cy + u * 0.53f;
                c.drawLine(x - u * 0.10f, y, x + u * 0.10f, y, p);
                c.drawLine(x, y - u * 0.10f, x, y + u * 0.10f, p);
            }
        } else if (code >= 95) {
            Path bolt = new Path();
            bolt.moveTo(cx + u * 0.08f, cy + u * 0.30f);
            bolt.lineTo(cx - u * 0.18f, cy + u * 0.60f);
            bolt.lineTo(cx + u * 0.02f, cy + u * 0.60f);
            bolt.lineTo(cx - u * 0.10f, cy + u * 0.88f);
            c.drawPath(bolt, p);
        }
    }

    private static void drawSun(Canvas c, float cx, float cy, float r, Paint p, boolean day) {
        if (!day) return;
        c.drawCircle(cx, cy, r * 0.42f, p);
        for (int i = 0; i < 8; i++) {
            double a = Math.PI * i / 4.0;
            c.drawLine(cx + (float) Math.cos(a) * r * 0.62f,
                    cy + (float) Math.sin(a) * r * 0.62f,
                    cx + (float) Math.cos(a) * r * 0.88f,
                    cy + (float) Math.sin(a) * r * 0.88f, p);
        }
    }

    private static void drawCloud(Canvas c, float cx, float cy, float size, Paint p) {
        float s = size;
        Path path = new Path();
        path.moveTo(cx - s * 0.34f, cy + s * 0.18f);
        path.cubicTo(cx - s * 0.58f, cy + s * 0.18f, cx - s * 0.58f, cy - s * 0.12f,
                cx - s * 0.30f, cy - s * 0.12f);
        path.cubicTo(cx - s * 0.24f, cy - s * 0.44f, cx + s * 0.24f, cy - s * 0.44f,
                cx + s * 0.28f, cy - s * 0.12f);
        path.cubicTo(cx + s * 0.58f, cy - s * 0.12f, cx + s * 0.58f, cy + s * 0.18f,
                cx + s * 0.32f, cy + s * 0.18f);
        c.drawPath(path, p);
    }
}
