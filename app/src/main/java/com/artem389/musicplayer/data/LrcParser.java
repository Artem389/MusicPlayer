package com.artem389.musicplayer.data;

public final class LrcParser {
    private LrcParser() {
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
