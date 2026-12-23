package com.example.textreader;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.util.Xml;
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.text.PDFTextStripper;
import org.xmlpull.v1.XmlPullParser;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

public class FileTextExtractor {

    public static class ExtractionResult {
        public final String text;
        public final String fileName;
        public final String errorMessage;

        public ExtractionResult(String text, String fileName, String errorMessage) {
            this.text = text;
            this.fileName = fileName;
            this.errorMessage = errorMessage;
        }

        public boolean isSuccess() {
            return errorMessage == null && text != null && !text.trim().isEmpty();
        }
    }

    public static String getFileName(Context context, Uri uri) {
        String result = null;
        if ("content".equals(uri.getScheme())) {
            try (Cursor cursor = context.getContentResolver().query(uri, null, null, null, null)) {
                if (cursor != null && cursor.moveToFirst()) {
                    int nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                    if (nameIndex != -1) {
                        result = cursor.getString(nameIndex);
                    }
                }
            } catch (Exception ignored) { }
        }
        if (result == null && uri.getPath() != null) {
            result = uri.getPath();
            int cut = result.lastIndexOf('/');
            if (cut != -1) {
                result = result.substring(cut + 1);
            }
        }
        return result != null ? result : context.getString(R.string.file_fallback_name);
    }

    public static ExtractionResult extractText(Context context, Uri uri) {
        String fileName = getFileName(context, uri);
        String lowerName = fileName.toLowerCase();

        if (lowerName.endsWith(".doc") && !lowerName.endsWith(".docx")) {
            return new ExtractionResult(null, fileName, context.getString(R.string.error_doc_unsupported));
        }

        ContentResolver resolver = context.getContentResolver();

        try (InputStream is = resolver.openInputStream(uri)) {
            if (is == null) {
                return new ExtractionResult(null, fileName, context.getString(R.string.error_file_open));
            }

            String extractedText;
            if (lowerName.endsWith(".docx")) {
                extractedText = extractDocx(is);
            } else if (lowerName.endsWith(".pdf")) {
                extractedText = extractPdf(context, is);
            } else {
                extractedText = extractTxt(is);
            }

            if (extractedText.trim().isEmpty()) {
                return new ExtractionResult(null, fileName, context.getString(R.string.error_file_empty));
            }

            return new ExtractionResult(extractedText, fileName, null);

        } catch (SecurityException e) {
            return new ExtractionResult(null, fileName, context.getString(R.string.error_file_password));
        } catch (ScannedPdfException e) {
            return new ExtractionResult(null, fileName, context.getString(R.string.error_file_scanned));
        } catch (Exception e) {
            return new ExtractionResult(null, fileName, context.getString(R.string.error_file_read));
        }
    }

    private static String extractTxt(InputStream is) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int len;
        while ((len = is.read(buffer)) != -1) {
            baos.write(buffer, 0, len);
        }
        byte[] bytes = baos.toByteArray();
        String text = new String(bytes, StandardCharsets.UTF_8);
        if (text.startsWith("\uFEFF")) {
            text = text.substring(1);
        }
        return text;
    }

    private static String extractDocx(InputStream is) throws Exception {
        ZipInputStream zis = new ZipInputStream(is);
        ZipEntry entry;
        StringBuilder sb = new StringBuilder();
        boolean found = false;

        while ((entry = zis.getNextEntry()) != null) {
            if ("word/document.xml".equals(entry.getName())) {
                found = true;
                XmlPullParser parser = Xml.newPullParser();
                parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false);
                parser.setInput(zis, "UTF-8");

                int eventType = parser.getEventType();
                while (eventType != XmlPullParser.END_DOCUMENT) {
                    // Real Word files prefix tags (w:t, w:p, ...); with
                    // namespaces off the parser reports the prefixed name,
                    // so compare on the local part only.
                    String name = parser.getName();
                    if (name != null) {
                        int colon = name.indexOf(58);
                        if (colon >= 0) name = name.substring(colon + 1);
                    }
                    if (eventType == XmlPullParser.START_TAG) {
                        if ("t".equals(name)) {
                            String t = parser.nextText();
                            if (t != null) {
                                sb.append(t);
                            }
                        } else if ("tab".equals(name)) {
                            sb.append("\t");
                        } else if ("br".equals(name) || "cr".equals(name)) {
                            sb.append("\n");
                        }
                    } else if (eventType == XmlPullParser.END_TAG) {
                        if ("p".equals(name)) {
                            sb.append("\n");
                        }
                    }
                    eventType = parser.next();
                }
                break;
            }
        }

        if (!found) {
            throw new IOException("Invalid docx file");
        }

        return sb.toString();
    }

    private static String extractPdf(Context context, InputStream is) throws Exception {
        PDFBoxResourceLoader.init(context.getApplicationContext());
        try (PDDocument document = PDDocument.load(is)) {
            if (document.isEncrypted()) {
                throw new SecurityException("Password-protected PDF");
            }

            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);
            String text = stripper.getText(document);

            if (text == null || text.trim().isEmpty()) {
                throw new ScannedPdfException();
            }

            return text;
        }
    }

    private static class ScannedPdfException extends Exception { }
}
