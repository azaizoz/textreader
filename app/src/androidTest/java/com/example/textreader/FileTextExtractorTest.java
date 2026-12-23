package com.example.textreader;

import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.net.Uri;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.tom_roush.pdfbox.android.PDFBoxResourceLoader;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.pdmodel.PDPage;
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream;
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Import smoke tests: TXT, DOCX and a real generated PDF. */
@RunWith(AndroidJUnit4.class)
public class FileTextExtractorTest {

    private Context context() {
        return ApplicationProvider.getApplicationContext();
    }

    @Test
    public void extractsTxt() throws Exception {
        File file = new File(context().getCacheDir(), "sample.txt");
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write("Hello TextReader".getBytes(StandardCharsets.UTF_8));
        }
        FileTextExtractor.ExtractionResult result =
                FileTextExtractor.extractText(context(), Uri.fromFile(file));
        assertTrue(result.isSuccess());
        assertTrue(result.text.contains("Hello TextReader"));
    }

    @Test
    public void extractsDocx() throws Exception {
        File file = new File(context().getCacheDir(), "sample.docx");
        String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                + "<w:document xmlns:w=\"http://schemas.openxmlformats.org/"
                + "wordprocessingml/2006/main\"><w:body><w:p><w:r>"
                + "<w:t>Docx sample text</w:t></w:r></w:p></w:body></w:document>";
        try (ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(file))) {
            zip.putNextEntry(new ZipEntry("word/document.xml"));
            zip.write(xml.getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        FileTextExtractor.ExtractionResult result =
                FileTextExtractor.extractText(context(), Uri.fromFile(file));
        assertTrue(String.valueOf(result.errorMessage) + " / " + result.text, result.isSuccess());
        assertTrue(result.text.contains("Docx sample text"));
    }

    @Test
    public void extractsPdf() throws Exception {
        PDFBoxResourceLoader.init(context());
        File file = new File(context().getCacheDir(), "sample.pdf");
        try (PDDocument document = new PDDocument()) {
            PDPage page = new PDPage();
            document.addPage(page);
            try (PDPageContentStream content =
                         new PDPageContentStream(document, page)) {
                content.beginText();
                content.setFont(PDType1Font.HELVETICA, 14);
                content.newLineAtOffset(72, 720);
                content.showText("Pdf sample text");
                content.endText();
            }
            document.save(file);
        }
        FileTextExtractor.ExtractionResult result =
                FileTextExtractor.extractText(context(), Uri.fromFile(file));
        assertTrue(result.isSuccess());
        assertTrue(result.text.contains("Pdf sample text"));
    }
}
