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

    static boolean isSpace(char c, WhiteSpace mode) {
        if (c == ' ' || c == '\t') return true;
        if (!mode.collapses()) return false;
        if (c == '\f' || c == '\u000B') return true;
        return mode != WhiteSpace.PRE_LINE && (c == '\r' || c == '\n');
    }

    static int skipSpaces(String text, int start, WhiteSpace mode) {
        while (start < text.length() && isSpace(text.charAt(start), mode)) start++;
        return start;
    }

    static String lineText(String text, int start, int end, WhiteSpace mode) {
        String line = text.substring(start, end);
        return mode.collapses() ? InlineLayout.collapseInlineSpaces(line) : line;
    }

    public static double minimum(InlineContent glyphs, String text, int start) {
        WhiteSpace mode = glyphs.whiteSpace;
        if (mode.collapses()) start = skipSpaces(text, start, mode);
        LineBreak line = TextBreaks.line(glyphs, text, start, 0, true);
        return minimumWidth(glyphs, lineText(text, start, line.end(), mode));
    }

    // Hanging spaces are still painted and addressable, but do not enlarge min-content.
    private static double minimumWidth(InlineContent glyphs, String line) {
        int end = line.length();
        if (glyphs.whiteSpace == WhiteSpace.PRE_WRAP) {
            while (end > 0 && isSpace(line.charAt(end - 1), glyphs.whiteSpace)) end--;
        }
        return end == 0 ? 0 : glyphs.width(line.substring(0, end));
    }

    public static LineBreak first(InlineContent glyphs, String text, int start, double available) {
        if (glyphs.whiteSpace.collapses()) start = skipSpaces(text, start, glyphs.whiteSpace);
        return TextBreaks.line(glyphs, text, start, available, false);
    }

    public static WrappedText wrap(InlineContent glyphs, double available) {
        return wrap(glyphs, available, false);
    }

    public static WrappedText minContentWrap(InlineContent glyphs) {
        return wrap(glyphs, 0, true);
    }

    private static WrappedText wrap(InlineContent glyphs, double available, boolean minimum) {
        List<String> lines = new ArrayList<>();
        List<Integer> starts = new ArrayList<>();
        String content = glyphs.content == null ? "" : glyphs.content;
        WhiteSpace mode = glyphs.whiteSpace;
        int start = 0;
        double maximum = 0;
        do {
            if (mode.collapses()) start = skipSpaces(content, start, mode);
            if (start == content.length() && !lines.isEmpty()) break;
            LineBreak line;
            if (!minimum && Double.isFinite(available) && mode.allowsSoftWrap()) {
                double limit = lines.isEmpty() ? Math.max(0, available - glyphs.textIndent) : available;
                line = glyphs.first(content, start, limit);
            } else {
                line = TextBreaks.line(glyphs, content, start, available, minimum);
            }
            String value = lineText(content, start, line.end(), mode);
            lines.add(value);
            starts.add(start);
            maximum = Math.max(maximum, minimum ? minimumWidth(glyphs, value) : glyphs.width(value));
            if (line.next() <= start) break;
            start = line.next();
        } while (start < content.length());
        if (glyphs.preserveTrailingLine && mode != WhiteSpace.NORMAL && mode != WhiteSpace.NOWRAP
                && (content.endsWith("\n") || content.endsWith("\r"))) {
            lines.add("");
            starts.add(content.length());
        }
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
        WrappedText wrapped = text.wrapAtWidth(lineLimit);
        List<String> lines = wrapped.lines();
        int[] starts = wrapped.starts();
        if (lines.isEmpty()) return null;
        // The first line of a fragment may continue a line already in progress.
        double maximum = wrapped.width();
        if (cursorX > 0 && text.whiteSpace.collapses() && text.content.startsWith(" ")
                && !lines.get(0).startsWith(" ") && !text.content.startsWith(" \n")) {
            lines = new ArrayList<>(lines);
            starts = starts.clone();
            starts[0] = 0;
            lines.set(0, " " + lines.get(0));
            maximum = Math.max(maximum, text.width(lines.get(0)));
        }
        boolean startOnNewLine = text.whiteSpace.allowsSoftWrap() && cursorX > 0
                && text.width(lines.get(0)) > Math.max(0, lineLimit - cursorX);
        if (startOnNewLine) cursorX = 0;
        // Some hosts include an empty line after a final break. NormalFlow advances
        // the cursor for that break so that the next inline can occupy the line.
        int last = lines.size() - 1;
        if (last > 0 && text.content.endsWith("\n") && lines.get(last).isEmpty()
                && starts != null && starts.length > last && starts[last] == text.content.length()) {
            lines = lines.subList(0, last);
            starts = java.util.Arrays.copyOf(starts, last);
        }
        if (lines != wrapped.lines()) wrapped = new WrappedText(lines, starts, maximum);
        double lastLineWidth = text.width(lines.get(lines.size() - 1));
        return new TextRunLayout(node, textOwner, text, cursorX, cursorY, wrapped, lastLineWidth, startOnNewLine);
    }

    public static InlineLayoutResult details(LayoutNode node) {
        List<LineBox> lines = new ArrayList<>();
        if (node.hasInlineContent() && node.result().isVisible()) {
            InlineContent content = node.inlineContent();
            Rect box = node.result().contentBox();
            double y = box.y();
            for (String line : content.wrapAtWidth(box.width()).lines()) {
                if (content.lineClamp > 0 && lines.size() == content.lineClamp) break;
                double width = content.width(line);
                double x = box.x() + content.alignedX(box.width(), width);
                lines.add(new LineBox(new Rect(x, y, width, content.lineHeight), y + content.baseline()));
                y += content.lineHeight;
            }
        }
        return new InlineLayoutResult(lines);
    }
}
