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
        boolean constrained = available >= 0 && Double.isFinite(available);
        if (!mode.allowsSoftWrap() || !minimum && !constrained) return hardLine(text, start, mode);
        int fit = minimum ? start : fittingEnd(glyphs, text, start, available);
        boolean emergency = glyphs.overflowWrap != OverflowWrap.NORMAL && !minimum;
        boolean anywhereMinimum = minimum && glyphs.overflowWrap == OverflowWrap.ANYWHERE;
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
                        && !anywhereMinimum && !opportunity(glyphs, cp, text.codePointAt(word))) {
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
        // Unicode line breaking forbids a closing mark at the start of a line and
        // an opening mark at the end of a line.  CJK text commonly has no spaces,
        // so these checks must run before the script-based break opportunity.
        if (closingPunctuation(next) || openingPunctuation(previous)) return false;
        if (text.hyphenBreak && (previous == '-' || previous == 0x2010)) return true;
        if (text.wordBreak == WordBreak.BREAK_ALL) return true;
        // Full-width marks permit a break on their outer side, even under keep-all.
        if (fullWidthMark(next) && openingPunctuation(next)
                || fullWidthMark(previous) && closingPunctuation(previous)) return true;
        return text.wordBreak != WordBreak.KEEP_ALL && (cjk(previous) || cjk(next));
    }

    private static boolean fullWidthMark(int cp) {
        return cp >= 0x3000 && cp <= 0x303F || cp >= 0xFE10 && cp <= 0xFE1F
                || cp >= 0xFF00 && cp <= 0xFFEF;
    }

    private static boolean closingPunctuation(int cp) {
        int type = Character.getType(cp);
        if (type == Character.END_PUNCTUATION || type == Character.FINAL_QUOTE_PUNCTUATION)
            return true;
        // ASCII punctuation that must not become the first character of a line.
        if (",.!?;:%'\"".indexOf(cp) >= 0) return true;
        // CJK punctuation and full-width closing marks.
        return cp == 0x00BB || cp == 0x2019 || cp == 0x201D || cp == 0x203A
                || cp == 0x3001 || cp == 0x3002 || cp == 0xFF0C || cp == 0xFF0E
                || cp == 0xFF01 || cp == 0xFF1F || cp == 0xFF1A || cp == 0xFF1B
                || cp == 0x3009 || cp == 0x300B || cp == 0x300D || cp == 0x300F
                || cp == 0x3011 || cp == 0x3015 || cp == 0x3017 || cp == 0x3019
                || cp == 0x301B || cp == 0x301E || cp == 0x301F || cp == 0x3005;
    }

    private static boolean openingPunctuation(int cp) {
        int type = Character.getType(cp);
        if (type == Character.START_PUNCTUATION || type == Character.INITIAL_QUOTE_PUNCTUATION)
            return true;
        // ASCII quotes are ambiguous. Treating both sides as non-breaking
        // keeps a quote pair together in mixed CJK and Latin text.
        if ("([{<'\"".indexOf(cp) >= 0) return true;
        return cp == 0x00AB || cp == 0x2018 || cp == 0x201C || cp == 0x2039
                || cp == 0x3008 || cp == 0x300A || cp == 0x300C || cp == 0x300E
                || cp == 0x3010 || cp == 0x3014 || cp == 0x3016 || cp == 0x3018
                || cp == 0x301A || cp == 0xFF08 || cp == 0xFF3B || cp == 0xFF5B;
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
