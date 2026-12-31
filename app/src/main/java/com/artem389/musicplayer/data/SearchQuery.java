package com.artem389.musicplayer.data;

public final class SearchQuery {
    private SearchQuery() {
    }

    public static String buildFtsQuery(String normalized) {
        if (normalized == null || normalized.trim().isEmpty()) {
            return "";
        }
        StringBuilder result = new StringBuilder();
        StringBuilder token = new StringBuilder();
        for (int i = 0; i < normalized.length(); i++) {
            char value = normalized.charAt(i);
            if (Character.isLetterOrDigit(value)) {
                token.append(value);
            } else {
                appendToken(result, token);
            }
        }
        appendToken(result, token);
        return result.toString();
    }

    private static void appendToken(StringBuilder result, StringBuilder token) {
        if (token.length() == 0) {
            return;
        }
        if (result.length() > 0) {
            result.append(' ');
        }
        result.append(token).append('*');
        token.setLength(0);
    }
}
