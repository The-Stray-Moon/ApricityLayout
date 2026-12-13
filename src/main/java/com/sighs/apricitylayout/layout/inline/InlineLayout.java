package com.sighs.apricitylayout.layout.inline;


import com.sighs.apricitylayout.api.content.InlineContent.WhiteSpace;


public final class InlineLayout {
    private InlineLayout() {}

    public static String normalizeInlineTextFragment(String content, WhiteSpace whiteSpace) {
        if (content == null || content.isEmpty()) return "";
        switch (whiteSpace) {
            case PRE: case PRE_WRAP: case BREAK_SPACES: return content.replace("\r\n", "\n").replace('\r', '\n');
            case PRE_LINE: return collapseInlineSpacesPreserveNewlines(content);
            default: return collapseInlineSpaces(content);
        }
    }

    public static String collapseInlineSpaces(String content) {
        // 原实现 replace×2 + replaceAll 正则每次调用重新编译 Pattern
        // （int[] NFA 数组，JFR 归因约 58MB）。快路径：无需折叠时原样返回；
        // 否则单遍手工折叠，语义与 "\r\n/\r→\n→空格，[\t\x0B\f ]+→单空格" 完全一致。
        int len = content.length();
        boolean simple = true;
        for (int i = 0; i < len; i++) {
            char c = content.charAt(i);
            if (c == '\r' || c == '\n' || c == '\t' || c == '\u000B' || c == '\f') {
                simple = false;
                break;
            }
            if (c == ' ' && i + 1 < len) {
                char next = content.charAt(i + 1);
                if (next == ' ' || next == '\t' || next == '\u000B' || next == '\f'
                        || next == '\r' || next == '\n') {
                    simple = false;
                    break;
                }
            }
        }
        if (simple) return content;
        StringBuilder sb = new StringBuilder(len);
        boolean pendingSpace = false;
        for (int i = 0; i < len; i++) {
            char c = content.charAt(i);
            if (c == '\r') {
                if (i + 1 < len && content.charAt(i + 1) == '\n') i++;
                c = ' ';
            } else if (c == '\n') {
                c = ' ';
            }
            if (c == ' ' || c == '\t' || c == '\u000B' || c == '\f') {
                if (pendingSpace) continue;
                pendingSpace = true;
                sb.append(' ');
            } else {
                pendingSpace = false;
                sb.append(c);
            }
        }
        return sb.toString();
    }

    public static String collapseInlineSpacesPreserveNewlines(String content) {
        String normalized = content.replace("\r\n", "\n").replace('\r', '\n');
        String[] lines = normalized.split("\n", -1);
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < lines.length; i++) {
            if (i > 0) builder.append('\n');
            builder.append(lines[i].replaceAll("[\\t\\x0B\\f ]+", " "));
        }
        return builder.toString();
    }
}
