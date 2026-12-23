package com.example.textreader;

import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.util.Log;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.googlecode.tesseract.android.TessBaseAPI;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import org.junit.Test;
import org.junit.runner.RunWith;

/** On-device OCR quality check with generated sample images. */
@RunWith(AndroidJUnit4.class)
public class OcrEngineTest {

    private Uri sampleUri(String assetName) throws Exception {
        Context testContext = InstrumentationRegistry.getInstrumentation().getContext();
        Context appContext = ApplicationProvider.getApplicationContext();
        File out = new File(appContext.getCacheDir(), assetName);
        try (InputStream in = testContext.getAssets().open(assetName);
             OutputStream os = new FileOutputStream(out)) {
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) != -1) os.write(buffer, 0, read);
        }
        return Uri.fromFile(out);
    }

    private String recognizeWithLanguage(Context context, Uri uri, String language)
            throws Exception {
        Bitmap bitmap;
        try (InputStream in = context.getContentResolver().openInputStream(uri)) {
            bitmap = BitmapFactory.decodeStream(in);
        }
        TessBaseAPI api = new TessBaseAPI();
        try {
            File dataDir = new File(context.getFilesDir(), "tesseract");
            assertTrue(api.init(dataDir.getAbsolutePath(), language));
            api.setPageSegMode(TessBaseAPI.PageSegMode.PSM_AUTO);
            api.setImage(bitmap);
            String text = api.getUTF8Text();
            Log.i("OcrTest", "lang=" + language + " confidence=" + api.meanConfidence());
            return text == null ? "" : text.trim();
        } finally {
            api.recycle();
            if (bitmap != null) bitmap.recycle();
        }
    }

    @Test
    public void arabicSample_combinedAndArabicOnly() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        Uri uri = sampleUri("arabic.png");

        long start = System.currentTimeMillis();
        OcrEngine.OcrResult combined = OcrEngine.recognize(context, uri);
        long combinedMs = System.currentTimeMillis() - start;
        Log.i("OcrTest", "ARABIC combined ara+fra+eng (" + combinedMs + "ms):\n" + combined.text);

        start = System.currentTimeMillis();
        String arabicOnly = recognizeWithLanguage(context, uri, "ara");
        long araMs = System.currentTimeMillis() - start;
        Log.i("OcrTest", "ARABIC ara only (" + araMs + "ms):\n" + arabicOnly);

        assertTrue(combined.success);
        assertTrue("combined OCR should read القراءة: " + combined.text,
                combined.text.contains("القراءة") || combined.text.contains("المعرفة"));
    }

    @Test
    public void latinSample_combined() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        Uri uri = sampleUri("latin.png");
        long start = System.currentTimeMillis();
        OcrEngine.OcrResult result = OcrEngine.recognize(context, uri);
        long ms = System.currentTimeMillis() - start;
        Log.i("OcrTest", "LATIN combined ara+fra+eng (" + ms + "ms):\n" + result.text);
        String latinOnly = recognizeWithLanguage(context, uri, "fra+eng");
        Log.i("OcrTest", "LATIN fra+eng:\n" + latinOnly);
        String arabicOnLatin = recognizeWithLanguage(context, uri, "ara");
        Log.i("OcrTest", "LATIN ara:\n" + arabicOnLatin);
        Uri arUri = sampleUri("arabic.png");
        String latinOnArabic = recognizeWithLanguage(context, arUri, "fra+eng");
        Log.i("OcrTest", "ARABIC fra+eng:\n" + latinOnArabic);
        assertTrue(result.success);
        assertTrue(latinOnly.toLowerCase().contains("lecture")
                || latinOnly.toLowerCase().contains("student"));
    }
}
