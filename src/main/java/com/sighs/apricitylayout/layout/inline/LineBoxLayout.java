package com.sighs.apricitylayout.layout.inline;


import com.sighs.apricitylayout.api.content.InlineContent.InlineRun;
import com.sighs.apricitylayout.api.content.InlineContent;
import com.sighs.apricitylayout.api.content.InlineContent.LineBreak;
import com.sighs.apricitylayout.api.content.InlineContent.WhiteSpace;
import com.sighs.apricitylayout.api.content.InlineContent.WrappedText;
import com.sighs.apricitylayout.api.content.InlineLayoutResult;
import com.sighs.apricitylayout.api.content.InlineLayoutResult.TextRunLayout;
import com.sighs.apricitylayout.api.content.LineBox;
import com.sighs.apricitylayout.api.geometry.Rect;
import com.sighs.apricitylayout.tree.LayoutNode;

import java.util.ArrayList;
import java.util.List;

public final class LineBoxLayout {
    private LineBoxLayout() {}

    private static boolean isSpace(char c, WhiteSpace mode) {
        if (c == ' ' || c == '\t') return true;
        if (!mode.collapses()) return false;
        if (c == '\f' || c == '\u000B') return true;
        return mode != WhiteSpace.PRE_LINE && (c == '\r' || c == '\n');
    }

    private static int skipSpaces(String text, int start, WhiteSpace mode) {
        while (start < text.length() && isSpace(text.charAt(start), mode)) start++;
        return start;
    }

    private static int wordEnd(String text, int start, WhiteSpace mode) {
        int end = start;
        while (end < text.length()) {
            char c = text.charAt(end);
            if (c == '\r' || c == '\n' || isSpace(c, mode)) break;
            end++;
        }
        return end;
    }

    private static String lineText(String text, int start, int end, WhiteSpace mode) {
        String line = text.substring(start, end);
        return mode.collapses() ? InlineLayout.collapseInlineSpaces(line) : line;
    }

    public static double minimum(InlineContent glyphs, String text, int start) {
        WhiteSpace mode = glyphs.whiteSpace;
        int end = mode.allowsSoftWrap() ? wordEnd(text, start, mode) : first(glyphs, text, start, 0).end();
        return glyphs.width(lineText(text, start, end, mode));
    }

    public static LineBreak first(InlineContent glyphs, String text, int start, double available) {
        WhiteSpace mode = glyphs.whiteSpace;
        boolean softWrap = mode.allowsSoftWrap() && available > 0 && Double.isFinite(available);
        if (mode.collapses()) start = skipSpaces(text, start, mode);
        // Keep both cursors in the source string. A skipped separator can span multiple
        // characters even when it paints as a single space or a single line break.
        int end = start;
        int next = start;
        while (next < text.length()) {
            int word = wordEnd(text, next, mode);
            int after = mode == WhiteSpace.BREAK_SPACES && word < text.length() && isSpace(text.charAt(word), mode)
                    ? word + 1 : skipSpaces(text, word, mode);
            int fitEnd = mode == WhiteSpace.BREAK_SPACES ? after : word;
            if (softWrap && next > start && glyphs.width(lineText(text, start, fitEnd, mode)) > available) {
                return new LineBreak(end, next);
            }
            end = mode.collapses() ? word : after;
            next = after;
            if (next == text.length()) break;
            char c = text.charAt(next);
            if (c == '\r' || c == '\n') {
                next++;
                if (c == '\r' && next < text.length() && text.charAt(next) == '\n') next++;
                break;
            }
        }
        return new LineBreak(end, next);
    }

    public static WrappedText wrap(InlineContent glyphs, double available) {
        List<String> lines = new ArrayList<>();
        List<Integer> starts = new ArrayList<>();
        String content = glyphs.content;
        WhiteSpace mode = glyphs.whiteSpace;
        int start = 0;
        double maximum = 0;
        do {
            if (mode.collapses()) start = skipSpaces(content, start, mode);
            if (start == content.length() && !lines.isEmpty()) break;
            LineBreak line = available > 0 && mode.allowsSoftWrap() ? glyphs.first(content, start, available)
                    : first(glyphs, content, start, 0);
            String value = lineText(content, start, line.end(), mode);
            lines.add(value);
            starts.add(start);
            maximum = Math.max(maximum, glyphs.width(value));
            if (line.next() <= start) break;
            start = line.next();
        } while (start < content.length());
        return new WrappedText(lines, starts.stream().mapToInt(Integer::intValue).toArray(), maximum);
    }

    public static InlineContent prepareText(InlineContent base, String content, boolean lineStart) {
        String normalized = InlineLayout.normalizeInlineTextFragment(content, base.whiteSpace);
        if (lineStart && base.whiteSpace.collapses() && normalized.startsWith(" ")) {
            normalized = normalized.substring(1);
        }
        if (base.whiteSpace == WhiteSpace.PRE_LINE && normalized.endsWith("\n ")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        if (normalized.isEmpty()) return null;
        InlineContent text = base.run(normalized);
        return text.content == null || text.content.isEmpty() ? null : text;
    }

    public static TextRunLayout layoutTextRun(LayoutNode owner, InlineRun node, String content,
                                              double lineLimit, double cursorX, double cursorY) {
        return layoutTextRun(owner, node, content, lineLimit, cursorX, cursorY, 0);
    }

    public static TextRunLayout layoutTextRun(LayoutNode owner, InlineRun node, String content,
                                              double lineLimit, double cursorX, double cursorY, double pendingSpace) {
        if (owner == null) return null;
        LayoutNode textOwner = node == null ? owner : LayoutNode.from(node.owner());
        InlineContent text = prepareText(textOwner.inlineContent(), content, cursorX <= 0 || pendingSpace > 0);
        if (text == null) return null;
        if (!text.content.startsWith("\n")) cursorX += pendingSpace;
        WrappedText wrapped = text.wrap(lineLimit > 0 ? lineLimit : 0);
        List<String> lines = new ArrayList<>(wrapped.lines());
        if (lines.isEmpty()) return null;
        // The first line of a fragment may continue a line already in progress.
        double maximum = wrapped.width();
        if (cursorX > 0 && text.whiteSpace.collapses() && text.content.startsWith(" ")
                && !lines.get(0).startsWith(" ") && !text.content.startsWith(" \n")) {
            lines.set(0, " " + lines.get(0));
            maximum = Math.max(maximum, text.width(lines.get(0)));
        }
        boolean startOnNewLine = text.whiteSpace.allowsSoftWrap() && lineLimit > 0 && cursorX > 0
                && text.width(lines.get(0)) > Math.max(0, lineLimit - cursorX);
        if (startOnNewLine) cursorX = 0;
        // Some hosts include an empty line after a final break. NormalFlow advances
        // the cursor for that break so that the next inline can occupy the line.
        int last = lines.size() - 1;
        int[] starts = wrapped.starts();
        if (last > 0 && text.content.endsWith("\n") && lines.get(last).isEmpty()
                && starts != null && starts.length > last && starts[last] == text.content.length()) {
            lines.remove(last);
        }
        double lastLineWidth = text.width(lines.get(lines.size() - 1));
        return new TextRunLayout(node, textOwner, text, cursorX, cursorY, lines, maximum, lastLineWidth, startOnNewLine);
    }

    public static InlineLayoutResult details(LayoutNode node) {
        List<LineBox> lines = new ArrayList<>();
        if (node.hasInlineContent() && node.result().isVisible()) {
            InlineContent content = node.inlineContent();
            Rect box = node.result().contentBox();
            double y = box.y();
            for (String line : content.wrap(box.width()).lines()) {
                double width = content.width(line);
                double x = box.x() + content.alignedX(box.width(), width);
                lines.add(new LineBox(new Rect(x, y, width, content.lineHeight), y + content.baseline()));
                y += content.lineHeight;
            }
        }
        return new InlineLayoutResult(lines);
    }
}
