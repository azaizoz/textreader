package com.example.textreader;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

public class TextCleaner {

    private static final Map<String, String> ARABIC_PRONUNCIATION_MAP = new LinkedHashMap<>();

    static {
        ARABIC_PRONUNCIATION_MAP.put("windows", "ويندوز");
        ARABIC_PRONUNCIATION_MAP.put("android", "أندرويد");
        ARABIC_PRONUNCIATION_MAP.put("linux", "لينكس");
        ARABIC_PRONUNCIATION_MAP.put("youtube", "يوتيوب");
        ARABIC_PRONUNCIATION_MAP.put("zip", "زيب");
        ARABIC_PRONUNCIATION_MAP.put("exe", "إي إكس إي");
        ARABIC_PRONUNCIATION_MAP.put("build", "بيلد");
        ARABIC_PRONUNCIATION_MAP.put("release", "ريليز");
        ARABIC_PRONUNCIATION_MAP.put("pdf", "بي دي إف");
        ARABIC_PRONUNCIATION_MAP.put("txt", "تيكست");
        ARABIC_PRONUNCIATION_MAP.put("html", "إتش تي إم إل");
        ARABIC_PRONUNCIATION_MAP.put("app", "آب");
        ARABIC_PRONUNCIATION_MAP.put("google", "جوجل");
    }

    public static String cleanForSpeech(String input, boolean isArabicVoice) {
        if (input == null || input.trim().isEmpty()) {
            return "";
        }

        String text = input;

        String[] lines = text.split("\\r?\\n");
        StringBuilder processedLines = new StringBuilder();
        for (String line : lines) {
            String trimmed = line.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            trimmed = trimmed.replaceAll("^#+\\s*", "");
            trimmed = trimmed.replaceAll("^(?:[*\\-+]|\\d+[.)])\\s+", "");

            if (!trimmed.matches(".*[.,!?؟،؛]$")) {
                trimmed += "،";
            }

            if (processedLines.length() > 0) {
                processedLines.append(" ");
            }
            processedLines.append(trimmed);
        }

        text = processedLines.toString();

        text = text.replaceAll("_", " ");
        text = text.replaceAll("(?<=\\w)-(?=\\w)", " ");

        text = text.replaceAll("[#*`\\[\\]{}()\"']", "");
        text = text.replaceAll("[\\p{So}\\p{Cn}\\uD83C-\\uDBFF\\uDC00-\\uDFFF]", "");

        if (isArabicVoice) {
            text = text.replaceAll("~", " تقريباً ");
            text = text.replaceAll(">", " أكثر من ");
            text = text.replaceAll("<", " أقل من ");
            text = text.replaceAll("→|->", " ، ");
            text = text.replaceAll("(?i)\\bMB\\b", "ميغا");
            text = text.replaceAll("(?i)\\bGB\\b", "جيغا");

            for (Map.Entry<String, String> entry : ARABIC_PRONUNCIATION_MAP.entrySet()) {
                String term = entry.getKey();
                String replacement = entry.getValue();
                String regex = "(?i)\\b" + Pattern.quote(term) + "\\b";
                text = text.replaceAll(regex, replacement);
            }
        }

        text = text.replaceAll("\\s+", " ").trim();

        return text;
    }

    public static List<String> splitIntoChunks(String text, int maxLength) {
        List<String> chunks = new ArrayList<>();
        if (text == null || text.trim().isEmpty()) {
            return chunks;
        }

        if (text.length() <= maxLength) {
            chunks.add(text.trim());
            return chunks;
        }

        String[] sentences = text.split("(?<=[.!?؟،؛])\\s+");
        StringBuilder currentChunk = new StringBuilder();

        for (String sentence : sentences) {
            if (sentence.length() > maxLength) {
                if (currentChunk.length() > 0) {
                    chunks.add(currentChunk.toString().trim());
                    currentChunk.setLength(0);
                }
                String[] words = sentence.split("\\s+");
                for (String word : words) {
                    if (currentChunk.length() + word.length() + 1 > maxLength) {
                        chunks.add(currentChunk.toString().trim());
                        currentChunk.setLength(0);
                    }
                    if (currentChunk.length() > 0) {
                        currentChunk.append(" ");
                    }
                    currentChunk.append(word);
                }
            } else {
                if (currentChunk.length() + sentence.length() + 1 > maxLength) {
                    chunks.add(currentChunk.toString().trim());
                    currentChunk.setLength(0);
                }
                if (currentChunk.length() > 0) {
                    currentChunk.append(" ");
                }
                currentChunk.append(sentence);
            }
        }

        if (currentChunk.length() > 0) {
            chunks.add(currentChunk.toString().trim());
        }

        return chunks;
    }
}
