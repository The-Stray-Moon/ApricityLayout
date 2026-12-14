package com.sighs.apricitylayout.layout.inline;

import com.sighs.apricitylayout.api.content.InlineContent;
import com.sighs.apricitylayout.api.content.InlineContent.LineBreak;
import com.sighs.apricitylayout.api.content.InlineContent.OverflowWrap;
import com.sighs.apricitylayout.api.content.InlineContent.WhiteSpace;
import com.sighs.apricitylayout.api.content.InlineContent.WordBreak;
import com.sighs.apricitylayout.api.content.InlineContent.WrappedText;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static java.util.Arrays.asList;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;

class TextBreaksTest {
    @Test
    void emergencyBreaksOnlyChangeIntrinsicWidthForAnywhere() {
        Glyphs text = new Glyphs("abcdef");
        assertEquals(asList("abcdef"), text.wrap(2).lines());
        assertEquals(6, text.wrap(2).width());
        assertEquals(6, text.minWidth());
        text.overflowWrap = OverflowWrap.BREAK_WORD;
        assertEquals(asList("ab", "cd", "ef"), text.wrap(2).lines());
        assertEquals(6, text.minimum(text.content, 0));
        assertEquals(6, text.minWidth());
        text.overflowWrap = OverflowWrap.ANYWHERE;
        assertEquals(asList("ab", "cd", "ef"), text.wrap(2).lines());
        assertEquals(1, text.minimum(text.content, 0));
        assertEquals(1, text.minWidth());
        assertEquals(asList("abcdef"), text.wrap(0).lines());
    }

    @Test
    void preferSpacesUnlessBreakingAllCharacters() {
        Glyphs text = new Glyphs("a  bcdef");
        text.overflowWrap = OverflowWrap.ANYWHERE;
        assertEquals(asList("a", "bcd", "ef"), text.wrap(3).lines());
        assertArrayEquals(new int[]{0, 3, 6}, text.wrap(3).starts());
        text.wordBreak = WordBreak.BREAK_ALL;
        assertEquals(asList("a b", "cde", "f"), text.wrap(3).lines());
        assertArrayEquals(new int[]{0, 4, 7}, text.wrap(3).starts());
    }

    @Test
    void cjkAndLatinWordsShareBoundariesUnlessKeepingAll() {
        Glyphs text = new Glyphs("hi中文ab");
        assertEquals(asList("hi中", "文ab"), text.wrap(3).lines());
        assertEquals(asList("hi", "中", "文", "ab"), text.minContentWrap().lines());
        text.wordBreak = WordBreak.KEEP_ALL;
        assertEquals(asList("hi中文ab"), text.wrap(3).lines());
        assertEquals(6, text.minWidth());
        text.content = "中文 文";
        assertEquals(asList("中文", "文"), text.wrap(1).lines());
    }

    @Test
    void cjkPunctuationStaysAttachedEvenWithBreakAll() {
        Glyphs text = fixedWidth("你好，世界", 16);
        for (WordBreak mode : asList(WordBreak.NORMAL, WordBreak.BREAK_ALL)) {
            text.wordBreak = mode;
            text.content = "你好，世界";
            assertEquals(asList("你", "好，", "世界"), text.wrap(32).lines());
            assertArrayEquals(new int[]{0, 1, 3}, text.wrap(32).starts());
            assertEquals(32, text.minWidth());
            text.content = "你好（世界";
            assertEquals(asList("你好", "（世", "界"), text.wrap(32).lines());
            assertArrayEquals(new int[]{0, 2, 4}, text.wrap(32).starts());
            assertEquals(32, text.minWidth());
            assertEquals(asList("你好", "（世界"), text.wrap(48).lines());
        }
    }

    @Test
    void keepAllCanBreakAfterAFullWidthCommaBeforeUsingEmergencyBreaks() {
        Glyphs text = fixedWidth("你好，世界", 16);
        text.wordBreak = WordBreak.KEEP_ALL;
        assertEquals(asList("你好，", "世界"), text.wrap(32).lines());
        assertEquals(48, text.minWidth());
        text.overflowWrap = OverflowWrap.ANYWHERE;
        assertEquals(asList("你好", "，", "世界"), text.wrap(32).lines());
        assertEquals(16, text.minWidth());
    }

    @Test
    void latinWordsBreakOnTheOuterSideOfFullWidthPunctuation() {
        Glyphs text = fixedWidth("abc，def", 10);
        assertEquals(asList("abc，", "def"), text.wrap(40).lines());
        assertEquals(40, text.minWidth());
        text.content = "abc（def";
        assertEquals(asList("abc", "（def"), text.wrap(40).lines());
        assertEquals(40, text.minWidth());
        text.content = "abcd,efgh";
        text.wordBreak = WordBreak.BREAK_ALL;
        assertEquals(asList("abc", "d,ef", "gh"), text.wrap(40).lines());
        assertEquals(20, text.minWidth());
    }

    private static Glyphs fixedWidth(String content, int width) {
        return new Glyphs(content) {
            @Override public double width(String text) { return text.length() * width; }
        };
    }

    @ParameterizedTest
    @ValueSource(strings = {"。", "！", "？", "、", "；", "：", "）", "》", "】", "』", "」", "’", "”"})
    void commonClosingPunctuationNeverStartsALine(String punctuation) {
        Glyphs text = new Glyphs("甲乙" + punctuation + "丙丁");
        List<String> lines = text.wrap(2).lines();
        assertEquals(asList("甲", "乙" + punctuation, "丙丁"), lines);
    }

    @ParameterizedTest
    @ValueSource(strings = {"-", "\u2010"})
    void visibleHyphensStayOnThePrecedingLine(String hyphen) {
        Glyphs text = new Glyphs("xx 1" + hyphen + "2");
        text.wordBreak = WordBreak.KEEP_ALL;
        assertEquals(asList("xx 1" + hyphen, "2"), text.wrap(5).lines());
        assertEquals(2, text.minWidth());
        text.hyphenBreak = false;
        assertEquals(asList("xx", "1" + hyphen + "2"), text.wrap(5).lines());
        assertEquals(3, text.minWidth());
        assertEquals(3, new Glyphs("1\u20112").minWidth());
    }

    @ParameterizedTest
    @ValueSource(strings = {"e\u0301", "\u2764\uFE0F", "😀", "👩🏽‍💻", "👨‍👩‍👦", "🇨🇳", "1️⃣", "𠀀"})
    void splitOnlyBetweenWholeClustersAndKeepUtf16Offsets(String cluster) {
        Glyphs text = new Glyphs("a" + cluster + "b");
        text.wordBreak = WordBreak.BREAK_ALL;
        assertEquals(asList("a", cluster, "b"), text.wrap(1).lines());
        assertArrayEquals(new int[]{0, 1, 1 + cluster.length()}, text.wrap(1).starts());
        assertEquals(cluster.length(), text.minimum(text.content, 1));
        assertEquals(cluster.length(), text.minWidth());
        text.wordBreak = WordBreak.NORMAL;
        text.overflowWrap = OverflowWrap.BREAK_WORD;
        assertEquals(asList("a", cluster, "b"), text.wrap(1).lines());
        assertEquals(1 + cluster.length(), text.first(text.content, 1, 1).next());
    }

    @Test
    void originalIndexesSurviveWhitespaceCollapseAndTrailingBreaks() {
        Glyphs text = new Glyphs(" a\t   b \r\n\r\n", WhiteSpace.PRE_LINE);
        LineBreak first = text.first(text.content, 0, 1);
        assertEquals(2, first.end());
        assertEquals(6, first.next());
        assertEquals(asList("a", "b", ""), text.wrap(1).lines());
        text.preserveTrailingLine = true;
        assertEquals(asList("a", "b", "", ""), text.wrap(1).lines());
        assertArrayEquals(new int[]{1, 6, 10, 12}, text.wrap(1).starts());
        assertEquals(asList("a b", "", ""), text.wrap(0).lines());
    }

    @Test
    void preservedSpacesHangOnlyInPreWrap() {
        String raw = "a   b";
        Glyphs pre = new Glyphs(raw, WhiteSpace.PRE_WRAP);
        assertEquals(1, pre.minimum(raw, 0));
        assertEquals(1, new Glyphs("a   b   ", WhiteSpace.PRE_WRAP).minWidth());
        assertEquals(0, new Glyphs("   ", WhiteSpace.PRE_WRAP).minWidth());
        assertEquals(asList("a   ", "b"), pre.wrap(2).lines());
        assertEquals(4, pre.wrap(2).width());
        Glyphs spaces = new Glyphs(raw, WhiteSpace.BREAK_SPACES);
        assertEquals(asList("a ", "  ", "b"), spaces.wrap(2).lines());
        assertArrayEquals(new int[]{0, 2, 4}, spaces.wrap(2).starts());
        assertEquals(asList("a ", " ", " ", "b"), spaces.minContentWrap().lines());
    }

    @Test
    void nowrapAndPreDisableSoftBreaksEvenWhenBreakingAll() {
        for (WhiteSpace mode : asList(WhiteSpace.NOWRAP, WhiteSpace.PRE)) {
            Glyphs text = new Glyphs("ab  cd", mode);
            text.wordBreak = WordBreak.BREAK_ALL;
            text.overflowWrap = OverflowWrap.ANYWHERE;
            String expected = mode == WhiteSpace.NOWRAP ? "ab cd" : "ab  cd";
            assertEquals(asList(expected), text.wrap(1).lines());
            assertEquals(expected.length(), text.minWidth());
        }
    }

    @Test
    void firstLineIndentAndLineClampDoNotDiscardText() {
        Glyphs text = new Glyphs("abcdefg");
        text.wordBreak = WordBreak.BREAK_ALL;
        text.textIndent = 2;
        text.lineClamp = 2;
        WrappedText wrapped = text.wrap(3);
        assertEquals(asList("a", "bcd", "efg"), wrapped.lines());
        assertEquals(20, text.measuredHeight(wrapped));
        text.textIndent = 4;
        assertEquals(asList("a", "bcd", "efg"), text.wrap(3).lines());
    }

    @Test
    void widthIsMeasuredAsAShapedString() {
        Glyphs text = new Glyphs("fix") {
            @Override public double width(String text) { return text.replace("fi", "ﬁ").length(); }
        };
        text.wordBreak = WordBreak.BREAK_ALL;
        assertEquals(asList("fi", "x"), text.wrap(1).lines());
    }

    @Test
    void zeroWidthAndNaturalAndMinimumMeasurementsRemainIndependent() {
        Glyphs text = new Glyphs("abcde");
        text.overflowWrap = OverflowWrap.ANYWHERE;
        WrappedText natural = text.wrap(0), constrained = text.wrapAtWidth(0), minimum = text.minContentWrap();
        assertEquals(asList("abcde"), natural.lines());
        assertEquals(asList("a", "b", "c", "d", "e"), constrained.lines());
        assertNotSame(minimum, constrained);
        assertNotSame(natural, constrained);
        assertSame(natural, text.wrap(0));
        assertSame(constrained, text.wrapAtWidth(0));
        assertSame(minimum, text.minContentWrap());
        assertEquals(asList("ab", "cd", "e"), text.wrapAtWidth(2).lines());
        assertEquals(constrained.lines(), text.wrapAtWidth(0).lines());
        text.invalidateMeasurements();
        assertNotSame(constrained, text.wrapAtWidth(0));
    }

    @Test
    void alternatingMeasurementsRetainSeparateResultsUntilInputsChange() {
        Glyphs text = new Glyphs("ab c");
        WrappedText natural = text.wrap(0), constrained = text.wrap(3), minimum = text.minContentWrap();
        assertSame(natural, text.wrap(Double.POSITIVE_INFINITY));
        assertSame(constrained, text.wrap(3));
        assertSame(minimum, text.minContentWrap());
        assertNotSame(constrained, text.wrap(4));
        text.metricsVersion++;
        assertNotSame(natural, text.wrap(0));
        assertNotSame(minimum, text.minContentWrap());
        minimum = text.minContentWrap();
        text.invalidateMeasurements();
        assertNotSame(minimum, text.minContentWrap());
        text.content = "new";
        assertEquals(asList("new"), text.wrap(0).lines());
    }

    private static class Glyphs extends InlineContent {
        Glyphs(String content) { this(content, WhiteSpace.NORMAL); }
        Glyphs(String content, WhiteSpace mode) { super(content, 10, mode); }
        @Override public double width(String text) { return text.length(); }
        @Override public double baseline() { return 7; }
        @Override public InlineContent run(String text) { return new Glyphs(text, whiteSpace); }
    }
}
