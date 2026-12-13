package com.sighs.apricitylayout.api.content;

import com.sighs.apricitylayout.api.NodeId;

import com.sighs.apricitylayout.api.geometry.Position;


import com.sighs.apricitylayout.api.content.InlineContent.InlineRun;
import java.util.Collections;
import java.util.List;

/**
 * Optional detailed inline output. The base engine may leave this empty until a host supplies inline runs.
 */
public final class InlineLayoutResult {
    private final List<LineBox> lines;

    public InlineLayoutResult(List<LineBox> lines) {
        this.lines = Collections.unmodifiableList(new java.util.ArrayList<>(lines));
    }

    public List<LineBox> lines() {
        return lines;
    }

    public static final class TextRunLayout {
        private final InlineRun node;
        private final NodeId owner;
        private final InlineContent text;
        private final double x;
        private final double y;
        private final List<String> lines;
        private final double maxWidth;
        private final double lastLineWidth;
        private final boolean startedOnNewLine;
        private final int sourceStart;

        public TextRunLayout(InlineRun node, NodeId owner, InlineContent text, double x, double y, List<String> lines,
                             double maxWidth, double lastLineWidth, boolean startedOnNewLine, int sourceStart) {
            this.node = node;
            this.owner = owner;
            this.text = text;
            this.x = x;
            this.y = y;
            this.lines = lines;
            this.maxWidth = maxWidth;
            this.lastLineWidth = lastLineWidth;
            this.startedOnNewLine = startedOnNewLine;
            this.sourceStart = sourceStart;
        }

        public TextRunLayout(InlineRun node, NodeId owner, InlineContent text, double x, double y, List<String> lines,
                             double maxWidth, double lastLineWidth, boolean startedOnNewLine) {
            this(node, owner, text, x, y, lines, maxWidth, lastLineWidth, startedOnNewLine, 0);
        }

        public InlineRun node() {
            return node;
        }

        public NodeId owner() {
            return owner;
        }

        public InlineContent text() {
            return text;
        }

        public double x() {
            return x;
        }

        public double y() {
            return y;
        }

        public List<String> lines() {
            return lines;
        }

        public double maxWidth() {
            return maxWidth;
        }

        public double lastLineWidth() {
            return lastLineWidth;
        }

        public boolean startedOnNewLine() {
            return startedOnNewLine;
        }

        public int sourceStart() {
            return sourceStart;
        }

        public TextRunLayout withX(double newX) {
            return new TextRunLayout(node, owner, text, newX, y, lines, maxWidth, lastLineWidth, startedOnNewLine, sourceStart);
        }

        public int lineCount() {
            return lines == null ? 0 : lines.size();
        }

        public TextRunLayout withY(double newY) {
            return new TextRunLayout(node, owner, text, x, newY, lines, maxWidth, lastLineWidth, startedOnNewLine, sourceStart);
        }
    }

    public static final class DirectTextLayout {
        private final InlineContent text;
        private final Position position;
        private final InlineContent.WrappedText wrapped;

        public DirectTextLayout(InlineContent text, Position position, InlineContent.WrappedText wrapped) {
            this.text = text;
            this.position = position;
            this.wrapped = wrapped;
        }

        public InlineContent text() {
            return text;
        }

        public Position position() {
            return position;
        }

        public InlineContent.WrappedText wrapped() {
            return wrapped;
        }

        public List<String> lines() {
            return wrapped == null ? java.util.Arrays.asList(text.content) : wrapped.lines();
        }

        public int[] lineStarts() {
            return wrapped == null ? new int[]{0} : wrapped.starts();
        }
    }
}
