package com.sighs.apricitylayout.layout.inline;


import com.sighs.apricitylayout.api.LayoutTree;
import com.sighs.apricitylayout.api.NodeId;
import com.sighs.apricitylayout.api.content.InlineContent;
import com.sighs.apricitylayout.api.content.InlineContent.WhiteSpace;
import com.sighs.apricitylayout.api.content.InlineContent.WrappedText;
import com.sighs.apricitylayout.api.content.InlineLayoutResult.TextRunLayout;
import com.sighs.apricitylayout.api.content.LineBox;
import com.sighs.apricitylayout.api.host.LayoutConstraints;
import com.sighs.apricitylayout.api.host.LayoutEnvironment;
import com.sighs.apricitylayout.api.style.Display;
import com.sighs.apricitylayout.api.style.FloatType;
import com.sighs.apricitylayout.api.style.LayoutStyle;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Arrays;
import java.util.List;

import static com.sighs.apricitylayout.api.style.Length.px;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

class InlineLayoutTest {
    @Test
    void preWrapKeepsSpacesAndNormalizesLineEndings() {
        assertEquals("a  b\nc", InlineLayout.normalizeInlineTextFragment("a  b\r\nc", WhiteSpace.PRE_WRAP));
    }

    @Test
    void textNodeRunsPreserveWhitespaceAroundInlineElements() {
        assertEquals("Hello ", InlineLayout.normalizeInlineTextFragment("Hello ", WhiteSpace.NORMAL));
        assertEquals(" !", InlineLayout.normalizeInlineTextFragment(" !", WhiteSpace.NORMAL));
        assertEquals("line \n next", InlineLayout.normalizeInlineTextFragment("line  \n  next", WhiteSpace.PRE_LINE));
    }

    @ParameterizedTest
    @EnumSource(WhiteSpace.class)
    void lineBoxesAndMeasuredHeightAgreeAcrossWhiteSpaceModes(WhiteSpace mode) {
        LayoutTree<String> tree = new LayoutTree<>();
        NodeId root = tree.createNode("root");
        NodeId text = tree.createNode("text");
        tree.appendChild(root, text);
        Monospace glyphs = new Monospace("a\nb", mode);
        tree.setInlineContentProvider(text, owner -> glyphs);
        tree.compute(root, LayoutConstraints.exact(100, 60), LayoutEnvironment.of(800, 600));

        boolean single = mode == WhiteSpace.NORMAL || mode == WhiteSpace.NOWRAP;
        int count = single ? 1 : 2;
        assertEquals(count * 10, tree.getLayout(text).contentBox().height());
        assertEquals(7, tree.getLayout(text).baseline());
        List<LineBox> lines = tree.getInlineLayout(text).lines();
        assertEquals(count, lines.size());
        for (int i = 0; i < count; i++) {
            assertEquals(single ? 15 : 5, lines.get(i).bounds().width());
            assertEquals(i * 10, lines.get(i).bounds().y());
            assertEquals(i * 10 + 7, lines.get(i).baseline());
        }
        assertEquals(single ? Arrays.asList("a b") : Arrays.asList("a", "b"), glyphs.wrap(0).lines());
    }

    @ParameterizedTest
    @ValueSource(strings = {"\n", "\r", "\r\n"})
    void hardBreaksKeepEmptyLinesAndOriginalOffsets(String newline) {
        String raw = newline + "a b" + newline + newline + "c" + newline;
        Monospace text = new Monospace(raw, WhiteSpace.PRE);
        int n = newline.length();
        for (int width : new int[]{0, 5}) {
            WrappedText wrapped = text.wrap(width);
            assertEquals(Arrays.asList("", "a b", "", "c"), wrapped.lines());
            assertArrayEquals(new int[]{0, n, 2 * n + 3, 3 * n + 3}, wrapped.starts());
            assertEquals(15, wrapped.width());
        }
        assertEquals(Arrays.asList("a", ""), new Monospace("a\n\n", WhiteSpace.PRE).wrap(0).lines());
    }

    @Test
    void softWrapsTrimCollapsibleSpacesAndKeepSourceIndexesAcrossHardBreaks() {
        Monospace text = new Monospace("abc   def \r\n  gh\t i", WhiteSpace.PRE_LINE);
        WrappedText wrapped = text.wrap(15);
        assertEquals(Arrays.asList("abc", "def", "gh", "i"), wrapped.lines());
        assertArrayEquals(new int[]{0, 6, 14, 18}, wrapped.starts());
        assertEquals(15, wrapped.width());
        assertEquals(3, text.first(text.content, 0, 15).end());
        assertEquals(6, text.first(text.content, 0, 15).next());
        assertEquals(15, new Monospace("abc def", WhiteSpace.NORMAL).wrap(15).width());
        assertEquals(Arrays.asList("a b"), new Monospace("a  \r\nb  ", WhiteSpace.NOWRAP).wrap(5).lines());
    }

    @Test
    void preWrapKeepsSpacesWhenCombiningSoftAndHardBreaks() {
        WrappedText wrapped = new Monospace("a b\r\nc  ", WhiteSpace.PRE_WRAP).wrap(10);
        assertEquals(Arrays.asList("a ", "b", "c  "), wrapped.lines());
        assertArrayEquals(new int[]{0, 2, 5}, wrapped.starts());
        assertEquals(15, wrapped.width());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void hardBreakAtEndOfRunStartsTheFollowingInlineOnANewLine(boolean withFloat) {
        LayoutTree<String> tree = new LayoutTree<>();
        NodeId root = inlineRow(tree, withFloat, 100, WhiteSpace.PRE_WRAP, "a\r\n\nb\n", "c");
        List<TextRunLayout> runs = tree.textRuns(root);
        TextRunLayout last = runs.get(runs.size() - 1);
        assertEquals(30, last.y());
        assertEquals(withFloat ? 20 : 0, last.x());
        assertEquals(40, tree.contentSize(root).height());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void spacesBetweenRunsSurviveLineEdgeTrimming(boolean withFloat) {
        LayoutTree<String> tree = new LayoutTree<>();
        NodeId root = inlineRow(tree, withFloat, 100, WhiteSpace.NORMAL, " Hello  ", "world", " !  ");
        List<TextRunLayout> runs = tree.textRuns(root);
        double left = withFloat ? 20 : 0;
        assertEquals(left + 30, runs.get(1).x());
        TextRunLayout last = runs.get(2);
        assertEquals(left + 65, last.x() + last.lastLineWidth());
    }

    @Test
    void inlineFragmentsKeepLineStartsAcrossWhitespaceAndEmptyLines() {
        LayoutTree<String> tree = new LayoutTree<>();
        NodeId root = inlineRow(tree, false, 10, WhiteSpace.PRE_LINE, "aa aa\n\naa");
        TextRunLayout run = tree.textRuns(root).get(0);
        assertEquals(Arrays.asList("aa", "aa", "", "aa"), run.lines());
        assertArrayEquals(new int[]{0, 3, 6, 7}, run.wrapped().starts());
        assertArrayEquals(run.wrapped().starts(), run.withX(3).withY(5).wrapped().starts());
    }

    @Test
    void onlyTheFirstHardLineMustFitAfterAPreviousInline() {
        LayoutTree<String> tree = new LayoutTree<>();
        NodeId root = inlineRow(tree, false, 30, WhiteSpace.PRE_LINE, "a", "b\ncccc\n  ", "d");
        List<TextRunLayout> runs = tree.textRuns(root);
        assertEquals(5, runs.get(1).x());
        assertEquals(0, runs.get(1).y());
        assertEquals(20, runs.get(2).y());
        assertEquals(0, runs.get(2).x());
    }

    private NodeId inlineRow(LayoutTree<String> tree, boolean withFloat, int width, WhiteSpace mode, String... values) {
        NodeId root = tree.createNode("root");
        if (withFloat) {
            NodeId left = tree.createNode("float");
            tree.setStyle(left, LayoutStyle.builder().floatType(FloatType.LEFT).width(px(20)).height(px(40)).build());
            tree.appendChild(root, left);
        }
        for (String value : values) {
            NodeId text = tree.createNode(value);
            tree.setStyle(text, LayoutStyle.builder().display(Display.INLINE).build());
            tree.setInlineContentProvider(text, owner -> new Monospace(owner, mode));
            tree.appendChild(root, text);
        }
        tree.compute(root, LayoutConstraints.exact(width, 60), LayoutEnvironment.of(800, 600));
        return root;
    }

    @Test
    void hostWrappingStillControlsTheMeasuredHeightAndLineBoxes() {
        LayoutTree<String> tree = new LayoutTree<>();
        NodeId root = tree.createNode("root");
        tree.setInlineContentProvider(root, owner -> new Monospace("abc", WhiteSpace.PRE) {
            @Override public WrappedText wrap(double width) {
                return new WrappedText(Arrays.asList("a", "bc"), new int[]{0, 1}, 10);
            }
        });
        tree.compute(root, LayoutConstraints.width(100), LayoutEnvironment.of(800, 600));
        assertEquals(20, tree.getLayout(root).contentBox().height());
        assertEquals(2, tree.getInlineLayout(root).lines().size());
        assertEquals(10, tree.getInlineLayout(root).lines().get(1).bounds().width());
    }

    @Test
    void defaultWrapUsesTheHostLineBreaker() {
        Monospace text = new Monospace("abcd", WhiteSpace.NORMAL) {
            @Override public LineBreak first(String value, int start, double available) {
                int end = Math.min(value.length(), start + 2);
                return new LineBreak(end, end);
            }
        };
        assertEquals(Arrays.asList("ab", "cd"), text.wrap(100).lines());
    }

    private static class Monospace extends InlineContent {
        Monospace(String content, WhiteSpace mode) { super(content, 10, mode); }
        @Override public double width(String text) { return text.length() * 5; }
        @Override public double baseline() { return 7; }
        @Override public InlineContent run(String text) { return new Monospace(text, whiteSpace); }
    }
}
