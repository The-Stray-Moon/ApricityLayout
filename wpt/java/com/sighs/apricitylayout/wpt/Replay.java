package com.sighs.apricitylayout.wpt;

import com.sighs.apricitylayout.api.LayoutTree;
import com.sighs.apricitylayout.api.NodeId;
import com.sighs.apricitylayout.api.content.InlineContent;
import com.sighs.apricitylayout.api.geometry.*;
import com.sighs.apricitylayout.api.host.LayoutConstraints;
import com.sighs.apricitylayout.api.host.LayoutEnvironment;
import com.sighs.apricitylayout.api.measure.MeasureResult;
import com.sighs.apricitylayout.api.style.LayoutStyle;
import com.sighs.apricitylayout.api.style.Display;

import java.util.*;

import static com.sighs.apricitylayout.wpt.Fixture.Status.*;

final class Replay {
    static final class Result {
        String id, type, reason;
        Set<String> unsupportedAssertions;
        Fixture.Status status;
        int assertions, assertionsRun, assertionsPassed, geometry, geometryRun, geometryPassed;
        boolean incrementalRun;
        int editedNode = -1;
        int harnessFailures;
        int oracleConflicts;
        List<Diff> differences = new ArrayList<>();
        List<String> regressions = new ArrayList<>();

        Result(Fixture f) {
            id = f.id;
            type = f.type;
            assertions = f.checks.size();
            geometry = f.rectangles.size() * 4;
            status = f.status;
            reason = f.reason;
            if (f.harness != null) harnessFailures = f.harness.failed;
            for (Fixture.Check check : f.checks) {
                if (!agrees(check)) oracleConflicts++;
            }
        }

        Result error(Fixture.Status value, String message) {
            status = value;
            reason = message;
            return this;
        }
    }

    static final class Diff {
        String key;
        double tolerance;
        Double expected, actual, error;

        Diff(String key, double expected, double actual, double tolerance) {
            this.key = key;
            if (Double.isFinite(expected)) this.expected = expected;
            this.tolerance = tolerance;
            if (Double.isFinite(actual)) {
                this.actual = actual;
                if (Double.isFinite(expected - actual)) error = Math.abs(expected - actual);
            }
        }
    }

    private static final class Ahem extends InlineContent {
        private final Fixture.Text metrics;

        Ahem(Fixture.Text text, String content) {
            super(content, text.lineHeight, Styles.keyword(WhiteSpace.class, text.mode));
            metrics = text;
        }

        public double width(String s) { return s.length() * metrics.advance; }
        public double baseline() { return metrics.baseline; }
        public double alignedX(double space, double width) { return metrics.alignment * (space - width); }
        public InlineContent run(String s) { return new Ahem(metrics, s); }
    }

    // Only the host inputs cross this boundary. The oracle is read by compare(), after compute.
    static final class Tree {
        final LayoutTree<String> tree = new LayoutTree<>();
        final NodeId root = tree.createNode("viewport");
        final NodeId[] ids;

        Tree(List<Fixture.Node> nodes) {
            ids = new NodeId[nodes.size()];
            Fixture.Node body = nodes.get(0);
            if (body.style.containsKey("writing-mode")) {
                tree.setStyle(root, LayoutStyle.builder().writingMode(new Styles(body).build(body).writingMode()).build());
            }
            if (body.rootBefore != null) {
                Fixture.Node before = new Fixture.Node();
                before.style = body.rootBefore;
                NodeId generated = tree.createNode("::before");
                tree.setStyle(generated, new Styles(before).build(before));
                tree.appendChild(root, generated);
            }
            for (int i = 0; i < ids.length; i++) {
                Fixture.Node node = nodes.get(i);
                NodeId id = ids[i] = tree.createNode(node.tag);
                tree.appendChild(i == 0 ? root : ids[node.parent], id);
                tree.setStyle(id, new Styles(node, nodes).build(node));
                if (node.text != null) {
                    Ahem text = new Ahem(node.text, node.text.value);
                    tree.setInlineContentProvider(id, owner -> text);
                }
                if (node.intrinsic != null)
                    tree.setMeasureCallback(id, (owner, input) -> MeasureResult.of(node.intrinsic[0], node.intrinsic[1]));
            }
        }

        LayoutResult[] compute(int width, int height) {
            tree.compute(root, LayoutConstraints.exact(width, height), LayoutEnvironment.of(width, height));
            LayoutResult[] results = new LayoutResult[ids.length];
            for (int i = 0; i < ids.length; i++) results[i] = tree.getLayout(ids[i]);
            return results;
        }
    }

    private final int width, height;
    private final double tolerance;
    private static final String[] FIELDS = {"x", "y", "width", "height"};

    Replay(int width, int height, double tolerance) {
        this.width = width;
        this.height = height;
        this.tolerance = tolerance;
    }

    static boolean matches(String attribute, double expected, double value) {
        if (!Double.isFinite(value)) return false;
        return attribute.startsWith("data-expected-padding-") ? value == expected : Math.abs(expected - value) < 1;
    }

    // With both insets specified, the distance between the inset edge and
    // the used border box exposes the auto margin, including negative values.
    private static double autoMargin(Fixture fixture, Fixture.Check check, LayoutResult[] boxes) {
        Fixture.Node node = fixture.nodes.get(check.node);
        String side = check.attribute.substring("data-expected-margin-".length());
        String inset = node.style.get(side);
        String opposite;
        switch (side) {
            case "top": opposite = "bottom"; break;
            case "bottom": opposite = "top"; break;
            case "left": opposite = "right"; break;
            case "right": opposite = "left"; break;
            default: throw new Fixture.Unsupported(check.attribute);
        }
        if (node.parent < 0 || !"absolute".equals(node.style.get("position"))
                || !"auto".equals(node.style.get("margin-" + side))
                || inset == null || !inset.endsWith("px") || !node.style.containsKey(opposite))
            throw new Fixture.Unsupported(check.attribute);
        Fixture.Node parent = fixture.nodes.get(node.parent);
        if ("static".equals(parent.style.getOrDefault("position", "static"))
                || parent.style.getOrDefault("display", "block").endsWith("grid"))
            throw new Fixture.Unsupported(check.attribute);
        Rect cb = boxes[node.parent].paddingBox(), item = boxes[check.node].borderBox();
        double offset = Double.parseDouble(inset.substring(0, inset.length() - 2));
        switch (side) {
            case "left": return item.x() - cb.x() - offset;
            case "right": return cb.right() - item.right() - offset;
            case "top": return item.y() - cb.y() - offset;
            default: return cb.bottom() - item.bottom() - offset;
        }
    }

    // For leaf boxes the scrollable extent follows directly from AL's padding
    // and border rectangles. A reversed flex axis scrolls toward the start edge.
    private static long scrollExtent(Fixture fixture, int index, LayoutResult[] boxes, boolean horizontal) {
        Fixture.Node container = fixture.nodes.get(index);
        Map<String, String> style = container.style;
        if (style.containsKey("writing-mode") || style.containsKey("direction"))
            throw new Fixture.Unsupported("non-horizontal scroll origin");
        Rect padding = boxes[index].paddingBox(), content = boxes[index].contentBox();
        boolean flex = style.getOrDefault("display", "block").endsWith("flex");
        String direction = style.getOrDefault("flex-direction", "row");
        boolean main = horizontal == direction.startsWith("row");
        boolean reverse = flex && (main ? direction.endsWith("reverse") : "wrap-reverse".equals(style.get("flex-wrap")));
        double start = horizontal ? padding.x() : padding.y();
        double end = horizontal ? padding.right() : padding.bottom();
        double before = (horizontal ? content.x() : content.y()) - start;
        double after = end - (horizontal ? content.right() : content.bottom());
        double extent = end - start;
        for (int i = index + 1; i < boxes.length; i++) {
            Fixture.Node child = fixture.nodes.get(i);
            if (child.parent < index) break;
            if (child.parent != index || child.text != null) throw new Fixture.Unsupported("nested scroll overflow");
            if (!boxes[i].isVisible() || "fixed".equals(child.style.get("position"))) continue;
            // Explicit self-alignment between two insets can shift the scroll origin.
            // A clamped border rectangle alone cannot recover the pre-alignment extent.
            if (child.style.containsKey(horizontal ? "justify-self" : "align-self")
                    && child.style.containsKey(horizontal ? "left" : "top")
                    && child.style.containsKey(horizontal ? "right" : "bottom"))
                throw new Fixture.Unsupported("aligned scroll origin");
            Rect rect = boxes[i].borderBox();
            double distance = reverse ? end - (horizontal ? rect.x() : rect.y())
                    : (horizontal ? rect.right() : rect.bottom()) - start;
            if (flex && !boxes[i].isOutOfFlow()) distance += reverse ? before : after;
            extent = Math.max(extent, distance);
        }
        return Math.round(extent);
    }

    private static double actual(Fixture fixture, Fixture.Check check, LayoutResult[] boxes) {
        if (check.attribute.startsWith("data-expected-margin-")) return autoMargin(fixture, check, boxes);
        LayoutResult box = boxes[check.node];
        Rect outer = box.borderBox(), padding = box.paddingBox(), content = box.contentBox();
        Rect parent = check.relativeTo < 0 ? null : boxes[check.relativeTo].paddingBox();
        long x = Math.round(outer.x() - (parent == null ? 0 : parent.x()));
        long y = Math.round(outer.y() - (parent == null ? 0 : parent.y()));
        switch (check.attribute) {
            case "data-offset-x": return x;
            case "data-offset-y": return y;
            case "data-total-x": return x + Math.round(padding.x() - outer.x());
            case "data-total-y": return y + Math.round(padding.y() - outer.y());
            case "data-expected-width": return Math.round(outer.width());
            case "data-expected-height": return Math.round(outer.height());
            case "data-expected-client-width": return Math.round(padding.width());
            case "data-expected-client-height": return Math.round(padding.height());
            case "data-expected-scroll-width": return scrollExtent(fixture, check.node, boxes, true);
            case "data-expected-scroll-height": return scrollExtent(fixture, check.node, boxes, false);
            case "data-expected-bounding-client-rect-width": return outer.width();
            case "data-expected-bounding-client-rect-height": return outer.height();
            case "data-expected-padding-left": return content.x() - padding.x();
            case "data-expected-padding-top": return content.y() - padding.y();
            case "data-expected-padding-right": return padding.right() - content.right();
            case "data-expected-padding-bottom": return padding.bottom() - content.bottom();
            default: throw new Fixture.Unsupported("unobservable assertion " + check.attribute);
        }
    }

    private static double[] rect(Rect r) {
        return new double[]{r.x(), r.y(), r.width(), r.height()};
    }

    private static boolean agrees(Fixture.Check check) {
        if (check == null || check.attribute == null || check.browser == null || check.expected == null) return false;
        if (check.attribute.equals("data-expected-display") || check.attribute.startsWith("data-expected-padding-")
                || check.attribute.startsWith("data-expected-margin-")) return check.expected.equals(check.browser);
        try {
            return matches(check.attribute, Double.parseDouble(check.expected), Double.parseDouble(check.browser));
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private void compare(Result result, Fixture fixture, Tree tree, LayoutResult[] boxes, Fault fault) {
        for (int i = 0; i < fixture.checks.size(); i++) {
            Fixture.Check check = fixture.checks.get(i);
            if ("data-expected-display".equals(check.attribute)) {
                Display actual = tree.tree.getUsedDisplay(tree.ids[check.node]);
                String value = actual.name().toLowerCase(Locale.ROOT).replace('_', '-');
                result.assertionsRun++;
                if (fault != Fault.ASSERTION && value.equals(check.expected)) result.assertionsPassed++;
                else result.differences.add(new Diff("wpt/" + i + "/" + check.node + "/" + check.attribute
                        + " expected " + check.expected + " got " + value, 1, 0, 0));
                continue;
            }
            double value;
            try {
                value = actual(fixture, check, boxes);
                if (fault == Fault.ASSERTION) value += 7;
            } catch (Fixture.Unsupported e) {
                if (result.unsupportedAssertions == null) result.unsupportedAssertions = new TreeSet<>();
                result.unsupportedAssertions.add(check.attribute);
                result.error(UNSUPPORTED, "Unsupported assertions " + result.unsupportedAssertions);
                continue;
            }
            double expected = Double.parseDouble(check.expected);
            result.assertionsRun++;
            if (matches(check.attribute, expected, value)) result.assertionsPassed++;
            else result.differences.add(new Diff("wpt/" + i + "/" + check.node + "/" + check.attribute,
                    expected, value, check.attribute.startsWith("data-expected-padding-") ? 0 : 1));
        }
        for (int i = 0; i < boxes.length; i++) {
            double[] expected = fixture.rectangles.get(i);
            double[] actual = rect(boxes[i].borderBox());
            for (int k = 0; k < 4; k++) {
                result.geometryRun++;
                if (Math.abs(expected[k] - actual[k]) <= tolerance) result.geometryPassed++;
                else result.differences.add(new Diff("chromium/" + i + "/" + FIELDS[k], expected[k], actual[k], tolerance));
            }
        }
    }

    private void incremental(Result result, Fixture fixture, Tree warm) {
        // Prefer a child in a multi-item container to exercise cached layout downstream.
        int[] count = new int[warm.ids.length];
        for (Fixture.Node node : fixture.nodes) if (node.parent >= 0) count[node.parent]++;
        int target = 1;
        boolean selected = false;
        for (int i = 1; i < warm.ids.length; i++) {
            Fixture.Node node = fixture.nodes.get(i);
            if ("none".equals(node.style.get("display"))) continue;
            if (node.style.isEmpty() && node.text == null && node.intrinsic == null && count[i] == 0) continue;
            if (!selected) {
                target = i;
                selected = true;
            }
            if (count[node.parent] > 1 && node.parent > 0) {
                target = i;
                break;
            }
        }
        result.editedNode = target;
        NodeId subject = warm.ids[target];
        LayoutStyle original = warm.tree.getStyle(subject);
        Fixture.Node node = fixture.nodes.get(target);
        LayoutStyle changed = new Styles(node, fixture.nodes).resized(node);
        for (String phase : Arrays.asList("edit", "restore")) {
            Tree fresh = new Tree(fixture.nodes);
            boolean edit = "edit".equals(phase);
            warm.tree.setStyle(subject, edit ? changed : original);
            if (edit) fresh.tree.setStyle(fresh.ids[target], new Styles(node, fixture.nodes).resized(node));
            LayoutResult[] a = warm.compute(width, height);
            LayoutResult[] b = fresh.compute(width, height);
            for (int i = 0; i < a.length; i++) {
                String key = "incremental/" + phase + "/" + i + "/";
                compareBox(result, key + "border/", b[i].borderBox(), a[i].borderBox());
                compareBox(result, key + "padding/", b[i].paddingBox(), a[i].paddingBox());
                compareBox(result, key + "content/", b[i].contentBox(), a[i].contentBox());
                compareValue(result, key + "baseline", b[i].baseline(), a[i].baseline());
                compareValue(result, key + "contentWidth", b[i].contentSize().width(), a[i].contentSize().width());
                compareValue(result, key + "contentHeight", b[i].contentSize().height(), a[i].contentSize().height());
                compareValue(result, key + "visible", b[i].isVisible() ? 1 : 0, a[i].isVisible() ? 1 : 0);
                compareValue(result, key + "outOfFlow", b[i].isOutOfFlow() ? 1 : 0, a[i].isOutOfFlow() ? 1 : 0);
            }
        }
        result.incrementalRun = true;
    }

    private static void compareBox(Result result, String key, Rect fresh, Rect warm) {
        double[] a = rect(fresh), b = rect(warm);
        for (int k = 0; k < 4; k++) compareValue(result, key + FIELDS[k], a[k], b[k]);
    }

    private static void compareValue(Result result, String key, double fresh, double warm) {
        if (!(Math.abs(fresh - warm) <= 1e-7))
            result.differences.add(new Diff(key, fresh, warm, 1e-7));
    }

    enum Fault { NONE, SIZE_AND_OFFSET, OFFSET, ASSERTION }

    Result run(Fixture fixture, Fault inject) {
        Result result = new Result(fixture);
        if (fixture.status != null) return result;
        if (fixture.nodes.size() < 2 || fixture.nodes.size() != fixture.rectangles.size()
                || ("check-layout-th".equals(fixture.type) && (fixture.checks.isEmpty()
                || fixture.harness == null || fixture.harness.status != 0 || fixture.harness.tests == 0)))
            return result.error(CONVERSION_FAILED, "incomplete fixture");
        for (int i = 0; i < fixture.nodes.size(); i++) {
            Fixture.Node node = fixture.nodes.get(i);
            double[] rect = fixture.rectangles.get(i);
            if (node == null || node.style == null || node.tag == null || node.parent >= i
                    || (node.intrinsic != null && (node.intrinsic.length != 2 || node.intrinsic[0] <= 0 || node.intrinsic[1] <= 0))
                    || (i == 0 ? node.parent != -1 : node.parent < 0)
                    || rect == null || rect.length != 4 || !Arrays.stream(rect).allMatch(Double::isFinite))
                return result.error(CONVERSION_FAILED, "Invalid tree or rectangle at node " + i);
        }
        for (Fixture.Check check : fixture.checks) {
            if (check == null) return result.error(CONVERSION_FAILED, "Missing assertion");
            if (check.node < 0 || check.node >= fixture.nodes.size() || check.relativeTo < -1
                    || check.relativeTo >= fixture.nodes.size() || check.attribute == null
                    || check.expected == null || check.browser == null)
                return result.error(CONVERSION_FAILED, "Invalid assertion at node " + check.node);
        }
        try {
            Tree tree = new Tree(fixture.nodes);
            LayoutResult[] boxes = tree.compute(width, height);
            if (inject == Fault.SIZE_AND_OFFSET || inject == Fault.OFFSET) {
                for (int i = 0; i < boxes.length; i++) {
                    Rect r = boxes[i].borderBox();
                    LayoutResult moved = boxes[i].withPosition(r.x() + 11 * (i + 1), r.y() + 11 * (i + 1));
                    if (inject == Fault.OFFSET) {
                        boxes[i] = moved;
                        continue;
                    }
                    BoxMetrics metrics = moved.boxMetrics();
                    BoxMetrics wrong = new BoxMetrics(new Size(r.width() + 7, r.height() + 7),
                            metrics.sides(), metrics.gutter());
                    boxes[i] = LayoutResult.of(moved.renderOrigin(), wrong,
                            moved.baseline() - moved.contentBox().y(), moved.isOutOfFlow());
                }
            }
            compare(result, fixture, tree, boxes, inject);
            incremental(result, fixture, tree);
            if (result.oracleConflicts > 0 || result.harnessFailures > 0)
                return result.error(CONVERSION_FAILED, "Chromium or testharness disagrees with upstream");
            if (!result.differences.isEmpty()) result.status = FAIL;
            else if (result.status == null) result.status = PASS;
            return result;
        } catch (Fixture.Unsupported e) {
            return result.error(UNSUPPORTED, e.getMessage());
        } catch (NumberFormatException e) {
            return result.error(CONVERSION_FAILED, e.getMessage());
        } catch (StackOverflowError | RuntimeException e) {
            return result.error(INFRA_ERROR, e.toString() + " at " + e.getStackTrace()[0]);
        }
    }
}
