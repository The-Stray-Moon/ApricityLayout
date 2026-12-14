package com.sighs.apricitylayout.layout.inline;

import com.sighs.apricitylayout.api.content.InlineContent;
import com.sighs.apricitylayout.api.content.InlineContent.LineBreak;
import com.sighs.apricitylayout.api.content.InlineContent.OverflowWrap;
import com.sighs.apricitylayout.api.content.InlineContent.WhiteSpace;
import com.sighs.apricitylayout.api.content.InlineContent.WordBreak;

import static com.sighs.apricitylayout.layout.inline.LineBoxLayout.isSpace;
import static com.sighs.apricitylayout.layout.inline.LineBoxLayout.lineText;
import static com.sighs.apricitylayout.layout.inline.LineBoxLayout.skipSpaces;

/** All cursors refer to UTF-16 offsets in the host string, including collapsed separators. */
final class TextBreaks {
    private TextBreaks() {}

    static LineBreak line(InlineContent glyphs, String text, int start, double available, boolean minimum) {
        WhiteSpace mode = glyphs.whiteSpace;
        boolean constrained = available > 0 && Double.isFinite(available);
        if (!mode.allowsSoftWrap() || !minimum && !constrained) return hardLine(text, start, mode);
        int fit = minimum ? start : fittingEnd(glyphs, text, start, available);
        boolean emergency = glyphs.overflowWrap != OverflowWrap.NORMAL && !minimum;
        boolean every = glyphs.wordBreak == WordBreak.BREAK_ALL || minimum && glyphs.overflowWrap == OverflowWrap.ANYWHERE;
        int bestEnd = start, bestNext = start;
        int cursor = start;
        while (cursor < text.length()) {
            if (hardBreak(text, cursor, mode)) return new LineBreak(cursor, afterBreak(text, cursor));
            int word = cursor;
            if (!isSpace(text.charAt(cursor), mode)) {
                int cp = text.codePointAt(cursor);
                word = clusterEnd(text, cursor);
                if (word > fit && !minimum) {
                    if (bestNext > start) return new LineBreak(bestEnd, bestNext);
                    if (emergency && fit > start) return new LineBreak(fit, fit);
                }
                if (word < text.length() && !hardBreak(text, word, mode) && !isSpace(text.charAt(word), mode)
                        && !every && !opportunity(glyphs, cp, text.codePointAt(word))) {
                    if (word > fit && emergency) return new LineBreak(word, word);
                    cursor = word;
                    continue;
                }
            }
            // A preserved run of spaces hangs off a pre-wrap line. In break-spaces each
            // space occupies width and gives a separate opportunity after that space.
            int next = mode == WhiteSpace.BREAK_SPACES && word < text.length() && isSpace(text.charAt(word), mode)
                    ? word + 1 : skipSpaces(text, word, mode);
            int end = mode.collapses() ? word : next;
            int fitEnd = mode == WhiteSpace.BREAK_SPACES ? next : word;
            if (fitEnd > fit && bestNext > start) return new LineBreak(bestEnd, bestNext);
            if (hardBreak(text, next, mode)) return new LineBreak(end, afterBreak(text, next));
            if (minimum || fitEnd > fit || next == text.length()) return new LineBreak(end, next);
            bestEnd = end;
            bestNext = next;
            cursor = next;
        }
        return new LineBreak(cursor, cursor);
    }

    private static boolean opportunity(InlineContent text, int previous, int next) {
        if (text.hyphenBreak && (previous == '-' || previous == 0x2010)) return true;
        return text.wordBreak != WordBreak.KEEP_ALL && (cjk(previous) || cjk(next));
    }

    private static boolean cjk(int cp) {
        if (cp < 0x1100) return false;
        switch (Character.UnicodeScript.of(cp)) {
            case HAN: case HANGUL: case HIRAGANA: case KATAKANA: case BOPOMOFO: return true;
            default: return false;
        }
    }

    private static boolean hardBreak(String text, int index, WhiteSpace mode) {
        if (mode == WhiteSpace.NORMAL || mode == WhiteSpace.NOWRAP || index >= text.length()) return false;
        char c = text.charAt(index);
        return c == '\r' || c == '\n';
    }

    private static int afterBreak(String text, int index) {
        return index + (text.startsWith("\r\n", index) ? 2 : 1);
    }

    private static LineBreak hardLine(String text, int start, WhiteSpace mode) {
        int end = start;
        while (end < text.length() && !hardBreak(text, end, mode)) end++;
        int next = end == text.length() ? end : afterBreak(text, end);
        if (mode.collapses()) while (end > start && isSpace(text.charAt(end - 1), mode)) end--;
        return new LineBreak(end, next);
    }

    // Measure whole prefixes so shaping and letter spacing agree with the painted line.
    // Grow the probe exponentially, then narrow the last interval at cluster boundaries.
    private static int fittingEnd(InlineContent glyphs, String text, int start, double width) {
        int low = start, high = -1, step = 8;
        WhiteSpace mode = glyphs.whiteSpace;
        while (low < text.length() && !hardBreak(text, low, mode)) {
            int target = high < 0 ? low + Math.min(step, text.length() - low) : low + (high - low) / 2;
            int probe = low;
            while (probe < target && !hardBreak(text, probe, mode)) {
                int next = clusterEnd(text, probe);
                if (next == high) break;
                probe = next;
            }
            if (probe == low) break;
            if (glyphs.width(lineText(text, start, probe, mode)) > width) {
                high = probe;
            } else {
                low = probe;
                if (step <= Integer.MAX_VALUE / 2) step *= 2;
            }
        }
        return low;
    }

    // Keep combining marks, variation selectors, emoji modifiers, flag pairs and
    // joined emoji together. Java 8's character BreakIterator splits these sequences.
    private static int clusterEnd(String text, int start) {
        int cp = text.codePointAt(start);
        int end = start + Character.charCount(cp);
        if (regional(cp) && end < text.length() && regional(text.codePointAt(end))) end += 2;
        while (end < text.length()) {
            int next = text.codePointAt(end);
            if (next < 0x300) break;
            if (next == 0x200D) {
                end++;
                if (end == text.length() || text.charAt(end) == '\r' || text.charAt(end) == '\n') break;
                end += Character.charCount(text.codePointAt(end));
                continue;
            }
            int type = Character.getType(next);
            if (type != Character.NON_SPACING_MARK && type != Character.COMBINING_SPACING_MARK
                    && type != Character.ENCLOSING_MARK && !(next >= 0x1F3FB && next <= 0x1F3FF)
                    && !(next >= 0xE0020 && next <= 0xE007F)) break;
            end += Character.charCount(next);
        }
        return end;
    }

    private static boolean regional(int cp) {
        return cp >= 0x1F1E6 && cp <= 0x1F1FF;
    }
}
