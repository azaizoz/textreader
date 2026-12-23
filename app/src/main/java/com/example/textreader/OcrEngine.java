package com.example.textreader;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.net.Uri;
import com.googlecode.tesseract.android.TessBaseAPI;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * Offline OCR with Tesseract (Arabic + French + English).
 * ML Kit has no Arabic script model on Android, so Tesseract is the
 * on-device engine that can read Arabic text from images.
 */
public final class OcrEngine {

    /** Combined languages: a photo may mix Arabic with French/English words. */
    public static final String LANGUAGES = "ara+fra+eng";

    private static final String[] TESSDATA_FILES = {
            "ara.traineddata", "fra.traineddata", "eng.traineddata"
    };
    private static final int MAX_DIMENSION = 3200;
    private static final int MIN_DIMENSION = 1400;

    private OcrEngine() {}

    public static class OcrResult {
        public final String text;
        public final boolean success;

        OcrResult(String text, boolean success) {
            this.text = text;
            this.success = success;
        }
    }

    /** Runs OCR on the image at {@code uri}. Call from a background thread. */
    public static OcrResult recognize(Context context, Uri uri) {
        Bitmap bitmap = null;
        TessBaseAPI api = null;
        try {
            bitmap = decodeForOcr(context, uri);
            if (bitmap == null) return new OcrResult("", false);

            File dataDir = ensureTessdata(context);
            api = new TessBaseAPI();
            if (!api.init(dataDir.getAbsolutePath(), LANGUAGES)) {
                return new OcrResult("", false);
            }
            api.setPageSegMode(TessBaseAPI.PageSegMode.PSM_AUTO);
            api.setImage(bitmap);
            String text = api.getUTF8Text();
            if (text == null) text = "";
            return new OcrResult(text.trim(), true);
        } catch (Exception e) {
            return new OcrResult("", false);
        } finally {
            if (api != null) {
                try { api.recycle(); } catch (Exception ignored) {}
            }
            if (bitmap != null && !bitmap.isRecycled()) bitmap.recycle();
        }
    }

    /** Copies bundled traineddata to app-private storage once. */
    private static File ensureTessdata(Context context) throws IOException {
        File dataDir = new File(context.getFilesDir(), "tesseract");
        File tessdataDir = new File(dataDir, "tessdata");
        if (!tessdataDir.exists() && !tessdataDir.mkdirs()) {
            throw new IOException("Cannot create tessdata directory");
        }
        for (String name : TESSDATA_FILES) {
            File target = new File(tessdataDir, name);
            if (target.exists() && target.length() > 0) continue;
            File temp = new File(tessdataDir, name + ".tmp");
            try (InputStream in = context.getAssets().open("tessdata/" + name);
                 OutputStream out = new FileOutputStream(temp)) {
                byte[] buffer = new byte[64 * 1024];
                int read;
                while ((read = in.read(buffer)) != -1) {
                    out.write(buffer, 0, read);
                }
            }
            if (!temp.renameTo(target)) {
                // Fall back: another copy may have won the race.
                temp.delete();
                if (!target.exists()) throw new IOException("Cannot install " + name);
            }
        }
        return dataDir;
    }

    /**
     * Decodes the image memory-safely: sampled down to a sane maximum,
     * EXIF rotation applied, small images scaled up (OCR likes ~300dpi).
     */
    private static Bitmap decodeForOcr(Context context, Uri uri) throws IOException {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        try (InputStream in = context.getContentResolver().openInputStream(uri)) {
            if (in == null) return null;
            BitmapFactory.decodeStream(in, null, bounds);
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;

        int sample = 1;
        int longest = Math.max(bounds.outWidth, bounds.outHeight);
        while (longest / (sample * 2) >= MAX_DIMENSION) sample *= 2;

        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = sample;
        options.inPreferredConfig = Bitmap.Config.ARGB_8888;
        Bitmap bitmap;
        try (InputStream in = context.getContentResolver().openInputStream(uri)) {
            if (in == null) return null;
            bitmap = BitmapFactory.decodeStream(in, null, options);
        }
        if (bitmap == null) return null;

        bitmap = applyExifRotation(context, uri, bitmap);
        bitmap = scaleToRange(bitmap);
        return bitmap;
    }

    private static Bitmap applyExifRotation(Context context, Uri uri, Bitmap bitmap) {
        int rotation = 0;
        try (InputStream in = context.getContentResolver().openInputStream(uri)) {
            if (in != null) {
                ExifInterface exif = new ExifInterface(in);
                int orientation = exif.getAttributeInt(
                        ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
                switch (orientation) {
                    case ExifInterface.ORIENTATION_ROTATE_90: rotation = 90; break;
                    case ExifInterface.ORIENTATION_ROTATE_180: rotation = 180; break;
                    case ExifInterface.ORIENTATION_ROTATE_270: rotation = 270; break;
                    default: rotation = 0;
                }
            }
        } catch (Exception ignored) {
            rotation = 0;
        }
        if (rotation == 0) return bitmap;
        Matrix matrix = new Matrix();
        matrix.postRotate(rotation);
        Bitmap rotated = Bitmap.createBitmap(
                bitmap, 0, 0, bitmap.getWidth(), bitmap.getHeight(), matrix, true);
        if (rotated != bitmap) bitmap.recycle();
        return rotated;
    }

    private static Bitmap scaleToRange(Bitmap bitmap) {
        int longest = Math.max(bitmap.getWidth(), bitmap.getHeight());
        float scale = 1f;
        if (longest > MAX_DIMENSION) {
            scale = (float) MAX_DIMENSION / longest;
        } else if (longest < MIN_DIMENSION) {
            scale = Math.min(2f, (float) MIN_DIMENSION / longest);
        }
        if (scale == 1f) return bitmap;
        int width = Math.max(1, Math.round(bitmap.getWidth() * scale));
        int height = Math.max(1, Math.round(bitmap.getHeight() * scale));
        Bitmap scaled = Bitmap.createScaledBitmap(bitmap, width, height, true);
        if (scaled != bitmap) bitmap.recycle();
        return scaled;
    }
}
