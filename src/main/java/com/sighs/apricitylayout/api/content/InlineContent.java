package com.sighs.apricitylayout.api.content;

import com.sighs.apricitylayout.api.NodeId;

import com.sighs.apricitylayout.api.geometry.Size;


import com.sighs.apricitylayout.layout.inline.LineBoxLayout;

import java.util.List;
import java.util.Objects;

/**
 * Host-supplied glyph measurements. Positions and baseline alignment belong to the layout pass.
 */
public abstract class InlineContent {
    public static final InlineContent EMPTY = new InlineContent("", 0, WhiteSpace.NORMAL) {
        public double width(String value) {
            return 0;
        }

        public double baseline() {
            return 0;
        }

        public InlineContent run(String value) {
            return this;
        }
    };
    public final double lineHeight;
    public final WhiteSpace whiteSpace;
    public String content;
    public Size size;
    public WordBreak wordBreak = WordBreak.NORMAL;
    public OverflowWrap overflowWrap = OverflowWrap.NORMAL;
    public boolean hyphenBreak = true;
    /** Keep a final empty line for editable text with a preserved trailing newline. */
    public boolean preserveTrailingLine;
    public double textIndent;
    public int lineClamp;
    /** Increment when the host's glyph widths or line breaking callback change. */
    public long metricsVersion;

    private WrapMemo natural, constrained, minimum;

    protected InlineContent(String content, double lineHeight, WhiteSpace whiteSpace) {
        this.content = content;
        this.lineHeight = lineHeight;
        this.whiteSpace = Objects.requireNonNull(whiteSpace);
    }

    // Java 8 equivalent of String.isBlank(), including ideographic spaces.
    public static boolean blank(String value) {
        for (int i = 0; i < value.length(); i++) {
            if (!Character.isWhitespace(value.charAt(i))) return false;
        }
        return true;
    }

    public abstract double width(String text);

    public abstract double baseline();

    public abstract InlineContent run(String content);

    public InlineContent direct(String content) {
        return blank(content) ? null : run(content);
    }

    public double renderedBaseline() {
        return baseline();
    }

    public double alignedX(double space, double width) {
        return 0;
    }

    public double minWidth() {
        return minContentWrap().width();
    }

    /** Break at every opportunity that contributes to intrinsic minimum width. */
    public WrappedText minContentWrap() {
        if (minimum == null || !minimum.matches(this, 0)) {
            minimum = new WrapMemo(this, 0, LineBoxLayout.minContentWrap(this));
        }
        return minimum.result;
    }

    public double minimum(String text, int from) {
        return LineBoxLayout.minimum(this, text, from);
    }

    public LineBreak first(String text, int start, double available) {
        return LineBoxLayout.first(this, text, start, available);
    }

    /** A non-positive or infinite width requests the natural lines. Treat the cached result as read-only. */
    public WrappedText wrap(double available) {
        return cachedWrap(available > 0 ? available : Double.POSITIVE_INFINITY);
    }

    /** Wrap at the allocated content width, including a box with no space left. */
    public WrappedText wrapAtWidth(double available) {
        if (available <= 0 && whiteSpace.allowsSoftWrap()) return cachedWrap(0);
        return wrap(available);
    }

    private WrappedText cachedWrap(double width) {
        boolean bounded = Double.isFinite(width);
        WrapMemo memo = bounded ? constrained : natural;
        if (memo != null && memo.matches(this, width)) return memo.result;
        memo = new WrapMemo(this, width, LineBoxLayout.wrap(this, width));
        if (bounded) constrained = memo;
        else natural = memo;
        return memo.result;
    }

    public double measuredHeight(WrappedText wrapped) {
        int count = wrapped.lines().size();
        return Math.max(1, lineClamp > 0 ? Math.min(lineClamp, count) : count) * lineHeight;
    }

    public void invalidateMeasurements() {
        natural = constrained = minimum = null;
    }

    private static final class WrapMemo {
        final String content;
        final WordBreak wordBreak;
        final OverflowWrap overflowWrap;
        final boolean hyphenBreak, preserveTrailingLine;
        final double textIndent, width;
        final int lineClamp;
        final long metricsVersion;
        final WrappedText result;

        WrapMemo(InlineContent text, double width, WrappedText result) {
            this.content = text.content;
            this.wordBreak = text.wordBreak;
            this.overflowWrap = text.overflowWrap;
            this.hyphenBreak = text.hyphenBreak;
            this.preserveTrailingLine = text.preserveTrailingLine;
            this.textIndent = text.textIndent;
            this.lineClamp = text.lineClamp;
            this.metricsVersion = text.metricsVersion;
            this.width = width;
            this.result = result;
        }

        boolean matches(InlineContent text, double width) {
            return this.width == width && metricsVersion == text.metricsVersion
                    && wordBreak == text.wordBreak && overflowWrap == text.overflowWrap
                    && hyphenBreak == text.hyphenBreak && preserveTrailingLine == text.preserveTrailingLine
                    && textIndent == text.textIndent && lineClamp == text.lineClamp && Objects.equals(content, text.content);
        }
    }

    public enum WordBreak { NORMAL, BREAK_ALL, KEEP_ALL }

    /** BREAK_WORD and ANYWHERE permit emergency breaks. Only ANYWHERE reduces minimum width. */
    public enum OverflowWrap { NORMAL, BREAK_WORD, ANYWHERE }

    public static final class LineBreak {
        private final int end, next;

        public LineBreak(int end, int next) {
            this.end = end;
            this.next = next;
        }

        public int end() {
            return end;
        }

        public int next() {
            return next;
        }
    }

    public static final class WrappedText {
        private final List<String> lines;
        private final int[] starts;
        private final double width;

        public WrappedText(List<String> lines, int[] starts, double width) {
            this.lines = lines;
            this.starts = starts;
            this.width = width;
        }

        public List<String> lines() {
            return lines;
        }

        public int[] starts() {
            return starts;
        }

        public double width() {
            return width;
        }

        public double height(double lineHeight) {
            return lines.size() * lineHeight;
        }
    }

    public enum WhiteSpace {
        NORMAL, NOWRAP, PRE, PRE_WRAP, PRE_LINE, BREAK_SPACES;

        public boolean collapses() {
            return this != PRE && this != PRE_WRAP && this != BREAK_SPACES;
        }

        public boolean allowsSoftWrap() {
            return this != NOWRAP && this != PRE;
        }
    }

    /**
     * Host index and text for one run between child boxes.
     */
    public static final class InlineRun {
        private final NodeId owner;
        private final Object source;
        private final String content;

        public InlineRun(NodeId owner, Object source, String content) {
            this.owner = owner;
            this.source = source;
            this.content = content;
        }

        public NodeId owner() {
            return owner;
        }

        public Object source() {
            return source;
        }

        public String getTextContent() {
            return content;
        }
    }
}
