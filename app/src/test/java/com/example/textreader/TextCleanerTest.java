package com.example.textreader;

import org.junit.Test;
import java.util.List;
import static org.junit.Assert.*;

public class TextCleanerTest {

    @Test
    public void testCleanForSpeech_FileNameWithUnderscoreAndExe() {
        String input = "mon_campus.exe";
        String resultArabic = TextCleaner.cleanForSpeech(input, true);
        assertEquals("mon campus.إي إكس إي،", resultArabic);

        String resultEnglish = TextCleaner.cleanForSpeech(input, false);
        assertEquals("mon campus.exe،", resultEnglish);
    }

    @Test
    public void testCleanForSpeech_ArabicVoiceReplacements() {
        String input = "File size ~ 5 MB > 2 MB → 10 GB";
        String result = TextCleaner.cleanForSpeech(input, true);
        assertTrue(result.contains("تقريباً"));
        assertTrue(result.contains("ميغا"));
        assertTrue(result.contains("أكثر من"));
        assertTrue(result.contains("جيغا"));
    }

    @Test
    public void testCleanForSpeech_PronunciationDictionary() {
        String input = "Windows Android Linux YouTube zip build release";
        String result = TextCleaner.cleanForSpeech(input, true);
        assertEquals("ويندوز أندرويد لينكس يوتيوب زيب بيلد ريليز،", result);
    }

    @Test
    public void testCleanForSpeech_FormattingAndHeadings() {
        String input = "# Heading\n* Item 1\n* Item 2";
        String result = TextCleaner.cleanForSpeech(input, false);
        assertEquals("Heading، Item 1، Item 2،", result);
    }

    @Test
    public void testSplitIntoChunks_NoWordTruncation() {
        String text = "First sentence. Second sentence. Third sentence.";
        List<String> chunks = TextCleaner.splitIntoChunks(text, 20);
        assertFalse(chunks.isEmpty());
        for (String chunk : chunks) {
            assertTrue(chunk.length() <= 20);
        }
    }
}
