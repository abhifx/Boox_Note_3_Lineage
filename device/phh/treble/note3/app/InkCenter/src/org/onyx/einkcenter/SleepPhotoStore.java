package org.onyx.einkcenter.note3;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.media.ExifInterface;
import android.net.Uri;
import android.text.TextUtils;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/** Sleep-screen photos: imported via SAF, stored device-protected, cycled on sleep. */
final class SleepPhotoStore {
    static final int PHOTO_W = 1404;
    static final int PHOTO_H = 1872;
    private static final String DIR_NAME = "sleep_photos";

    private SleepPhotoStore() {}

    static File photoDir(Context c) {
        Context de = c.createDeviceProtectedStorageContext();
        File dir = new File(de.getFilesDir(), DIR_NAME);
        if (!dir.isDirectory()) dir.mkdirs();
        return dir;
    }

    static List<String> photoList(Context c) {
        SharedPreferences p = EinkBackend.prefs(c);
        String raw = p.getString(EinkBackend.KEY_SLEEP_LIST, "");
        List<String> out = new ArrayList<>();
        if (TextUtils.isEmpty(raw)) return out;
        File dir = photoDir(c);
        for (String name : raw.split(";")) {
            String t = name.trim();
            if (t.isEmpty() || t.contains("/") || t.contains("..")) continue;
            if (new File(dir, t).isFile()) out.add(t);
        }
        return out;
    }

    static int count(Context c) {
        return photoList(c).size();
    }

    static boolean enabled(Context c) {
        return EinkBackend.prefs(c).getBoolean(EinkBackend.KEY_SLEEP, false);
    }

    static void setEnabled(Context c, boolean on) {
        EinkBackend.prefs(c).edit().putBoolean(EinkBackend.KEY_SLEEP, on).apply();
        bumpVersion(c);
    }

    static boolean cycle(Context c) {
        return EinkBackend.prefs(c).getBoolean(EinkBackend.KEY_SLEEP_CYCLE, true);
    }

    static void setCycle(Context c, boolean on) {
        EinkBackend.prefs(c).edit().putBoolean(EinkBackend.KEY_SLEEP_CYCLE, on).apply();
    }

    static void bumpVersion(Context c) {
        SharedPreferences p = EinkBackend.prefs(c);
        p.edit().putInt(EinkBackend.KEY_SLEEP_VER,
                p.getInt(EinkBackend.KEY_SLEEP_VER, 0) + 1).apply();
    }

    /** Import selected images, render to grayscale 1404x1872 PNGs. */
    static int importPhotos(Context c, List<Uri> uris) {
        if (uris == null || uris.isEmpty()) return 0;
        File dir = photoDir(c);
        List<String> list = new ArrayList<>(photoList(c));
        int imported = 0;
        long stamp = System.currentTimeMillis();
        for (int i = 0; i < uris.size(); i++) {
            Bitmap rendered = decodeAndRender(c, uris.get(i));
            if (rendered == null) continue;
            String name = "photo_" + stamp + "_" + i + ".png";
            File dst = new File(dir, name);
            try (FileOutputStream out = new FileOutputStream(dst)) {
                if (rendered.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                    list.add(name);
                    imported++;
                }
            } catch (Exception ignored) {
                dst.delete();
            } finally {
                rendered.recycle();
            }
        }
        if (imported > 0) {
            SharedPreferences p = EinkBackend.prefs(c);
            p.edit().putString(EinkBackend.KEY_SLEEP_LIST, TextUtils.join(";", list))
                    .putBoolean(EinkBackend.KEY_SLEEP, true)
                    .putInt(EinkBackend.KEY_SLEEP_INDEX, Math.max(0, list.size() - imported))
                    .apply();
            bumpVersion(c);
        }
        return imported;
    }

    static void clearPhotos(Context c) {
        File dir = photoDir(c);
        File[] files = dir.listFiles();
        if (files != null) {
            for (File f : files) f.delete();
        }
        EinkBackend.prefs(c).edit()
                .putString(EinkBackend.KEY_SLEEP_LIST, "")
                .putInt(EinkBackend.KEY_SLEEP_INDEX, 0)
                .putBoolean(EinkBackend.KEY_SLEEP, false)
                .apply();
        bumpVersion(c);
    }

    /** Load a photo; advance picks the next one when cycle is on. */
    static Bitmap load(Context c, boolean advance) {
        List<String> list = photoList(c);
        if (list.isEmpty()) return null;
        SharedPreferences p = EinkBackend.prefs(c);
        int cur = p.getInt(EinkBackend.KEY_SLEEP_INDEX, 0);
        if (cur < 0 || cur >= list.size()) cur = 0;
        int idx;
        if (advance) {
            if (cycle(c)) {
                idx = (cur + 1) % list.size();
                p.edit().putInt(EinkBackend.KEY_SLEEP_INDEX, idx).apply();
            } else {
                idx = cur;
            }
        } else {
            idx = cur;
        }
        File f = new File(photoDir(c), list.get(idx));
        try {
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
            Bitmap bmp = BitmapFactory.decodeFile(f.getAbsolutePath(), opts);
            if (bmp != null) return bmp;
        } catch (Throwable ignored) {}
        return null;
    }

    private static Bitmap decodeAndRender(Context c, Uri uri) {
        try {
            int orientation = ExifInterface.ORIENTATION_NORMAL;
            try (InputStream is = c.getContentResolver().openInputStream(uri)) {
                if (is == null) return null;
                ExifInterface exif = new ExifInterface(is);
                orientation = exif.getAttributeInt(ExifInterface.TAG_ORIENTATION,
                        ExifInterface.ORIENTATION_NORMAL);
            } catch (Exception ignored) {}

            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            try (InputStream is = c.getContentResolver().openInputStream(uri)) {
                if (is == null) return null;
                BitmapFactory.decodeStream(is, null, bounds);
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;

            int sample = 1;
            while (bounds.outWidth / (sample * 2) >= PHOTO_W
                    && bounds.outHeight / (sample * 2) >= PHOTO_H) {
                sample *= 2;
            }
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sample;
            opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
            Bitmap decoded;
            try (InputStream is = c.getContentResolver().openInputStream(uri)) {
                if (is == null) return null;
                decoded = BitmapFactory.decodeStream(is, null, opts);
            }
            if (decoded == null) return null;
            try {
                Matrix m = new Matrix();
                switch (orientation) {
                    case ExifInterface.ORIENTATION_ROTATE_90: m.postRotate(90); break;
                    case ExifInterface.ORIENTATION_ROTATE_180: m.postRotate(180); break;
                    case ExifInterface.ORIENTATION_ROTATE_270: m.postRotate(270); break;
                    case ExifInterface.ORIENTATION_FLIP_HORIZONTAL: m.postScale(-1, 1); break;
                    case ExifInterface.ORIENTATION_FLIP_VERTICAL: m.postScale(1, -1); break;
                    default: break;
                }
                if (!m.isIdentity()) {
                    Bitmap rot = Bitmap.createBitmap(decoded, 0, 0, decoded.getWidth(),
                            decoded.getHeight(), m, true);
                    if (rot != decoded) {
                        decoded.recycle();
                        decoded = rot;
                    }
                }
                return render(decoded);
            } finally {
                decoded.recycle();
            }
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** Center-crop full bleed to 1404x1872, grayscale with mild contrast. */
    private static Bitmap render(Bitmap src) {
        Bitmap out = Bitmap.createBitmap(PHOTO_W, PHOTO_H, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        canvas.drawColor(Color.WHITE);
        float scale = Math.max(PHOTO_W / (float) src.getWidth(),
                PHOTO_H / (float) src.getHeight());
        float dw = src.getWidth() * scale;
        float dh = src.getHeight() * scale;
        RectF dst = new RectF((PHOTO_W - dw) / 2f, (PHOTO_H - dh) / 2f,
                (PHOTO_W + dw) / 2f, (PHOTO_H + dh) / 2f);
        Paint p = new Paint(Paint.FILTER_BITMAP_FLAG);
        ColorMatrix cm = new ColorMatrix();
        cm.setSaturation(0);
        cm.postConcat(new ColorMatrix(new float[] {
                1.15f, 0, 0, 0, -18,
                0, 1.15f, 0, 0, -18,
                0, 0, 1.15f, 0, -18,
                0, 0, 0, 1, 0
        }));
        p.setColorFilter(new ColorMatrixColorFilter(cm));
        canvas.drawBitmap(src, null, dst, p);
        return out;
    }
}
