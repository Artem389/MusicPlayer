package com.artem389.musicplayer.data;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class LrcParser {
    private static final Pattern TIME_TAG =
            Pattern.compile("\\[(\\d{1,3}):(\\d{2})(?:[.:](\\d{1,3}))?]");

    private LrcParser() {
    }

    public static class Line {
        public long timeMs;
        public String text;
    }

    public static List<Line> parseTimed(String lrc) {
        List<Line> result = new ArrayList<>();
        if (lrc == null || lrc.trim().isEmpty()) {
            return result;
        }
        String[] lines = lrc.replace("\r\n", "\n").replace('\r', '\n').split("\n");
        for (String raw : lines) {
            String line = raw.trim();
            if (line.isEmpty()) {
                continue;
            }
            Matcher matcher = TIME_TAG.matcher(line);
            List<Long> times = new ArrayList<>();
            while (matcher.find()) {
                long minutes = parseLong(matcher.group(1));
                long seconds = parseLong(matcher.group(2));
                long millis = parseFraction(matcher.group(3));
                times.add(minutes * 60_000L + seconds * 1_000L + millis);
            }
            if (times.isEmpty()) {
                continue;
            }
            String text = TIME_TAG.matcher(line).replaceAll("").trim();
            text = text.replaceAll("\\[[^]]*]", "").trim();
            if (text.isEmpty()) {
                continue;
            }
            for (long time : times) {
                Line item = new Line();
                item.timeMs = time;
                item.text = text;
                result.add(item);
            }
        }
        result.sort(Comparator.comparingLong(item -> item.timeMs));
        return result;
    }

    private static long parseLong(String value) {
        if (value == null || value.isEmpty()) {
            return 0L;
        }
        return Long.parseLong(value);
    }

    private static long parseFraction(String value) {
        if (value == null || value.isEmpty()) {
            return 0L;
        }
        long number = Long.parseLong(value);
        if (value.length() == 1) {
            return number * 100L;
        }
        if (value.length() == 2) {
            return number * 10L;
        }
        return number;
    }

    public static String toPlainText(String lrc) {
        if (lrc == null || lrc.trim().isEmpty()) {
            return "";
        }
        StringBuilder result = new StringBuilder();
        String[] lines = lrc.replace("\r\n", "\n").replace('\r', '\n').split("\n");
        for (String line : lines) {
            String text = line.trim();
            if (text.isEmpty()) {
                continue;
            }
            text = text.replaceAll("\\[[0-9]{1,3}:[0-9]{2}(?:[.:][0-9]{1,3})?]", "");
            text = text.replaceAll("\\[[^]]*]", "").trim();
            if (text.isEmpty()) {
                continue;
            }
            if (result.length() > 0) {
                result.append('\n');
            }
            result.append(text);
        }
        return result.toString();
    }
}
