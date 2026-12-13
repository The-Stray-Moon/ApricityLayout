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
        double result = 0;
        for (String word : content.split("\\s+")) result = Math.max(result, width(word));
        return result;
    }

    public double minimum(String text, int from) {
        return LineBoxLayout.minimum(this, text, from);
    }

    public LineBreak first(String text, int start, double available) {
        return LineBoxLayout.first(this, text, start, available);
    }

    public WrappedText wrap(double available) {
        return LineBoxLayout.wrap(this, available);
    }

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
