# ApricityLayout

ApricityLayout computes box geometry for Java UI frameworks. It supports block and inline flow, baselines, Flex, Grid, tables, floats, clearing, and absolute, fixed and sticky positioning. The host supplies styles, text metrics, intrinsic sizes and scroll offsets, then uses the results for painting and hit testing.

The library targets **Java 8** and only uses the JDK at runtime. Its main entry point is `com.sighs.apricitylayout.api.LayoutTree`, with `NodeId` handles kept in the same package. It does not load a game, a mod loader, a DOM or a renderer.

## Package boundaries

Hosts use `com.sighs.apricitylayout.api` and its small responsibility-based subpackages. Start with `LayoutTree` and `NodeId`; import styles from `api.style`, geometry from `api.geometry`, callbacks from `api.measure` and content from `api.content`. For example, `FlexStyle.Wrap`, `GridStyle.TrackSize` and `InlineContent.WhiteSpace` are defined with the types they configure. `Alignment` is shared by Flex and Grid.

| Package under `com.sighs.apricitylayout` | Responsibility |
| --- | --- |
| `api` | `LayoutTree` and `NodeId`, the two public entry points |
| `api.style` | Layout styles, display values and structured lengths |
| `api.geometry` | Box geometry and layout results |
| `api.measure` | Measurement callbacks and results |
| `api.content` | Inline content and line layout results |
| `api.host` | Root constraints, environment and retained layout source |
| `api.scroll` | Scroll information and providers |
| `tree` | Node ownership, relationships, cached geometry, invalidation and traversal |
| `value` | Length evaluation and resolution of per-node style values |
| `measure` | Intrinsic measurement and versioned measurement caches |
| `layout` | Box sizing and dispatch to `block`, `inline`, `flex`, `grid`, `table` and `positioned` |

Java 8 allows cross-package calls through public classes. Only `api` and its subpackages are supported for consumers. The published Javadoc covers `api` and its subpackages, and the tests verify that its public signatures stay independent of implementation packages.

## Minimal example

```java
import com.sighs.apricitylayout.api.LayoutTree;
import com.sighs.apricitylayout.api.NodeId;
import com.sighs.apricitylayout.api.geometry.Rect;
import com.sighs.apricitylayout.api.host.LayoutConstraints;
import com.sighs.apricitylayout.api.host.LayoutEnvironment;
import com.sighs.apricitylayout.api.style.LayoutStyle;
import com.sighs.apricitylayout.api.style.Length;

public class Example {
    public static void main(String[] args) {
        LayoutTree<String> tree = new LayoutTree<>();
        NodeId root = tree.createNode("panel");
        NodeId child = tree.createNode("label");
        tree.appendChild(root, child);
        tree.setStyle(child, LayoutStyle.builder()
                .width(Length.percent(50)).height(Length.px(20)).build());

        LayoutConstraints panel = LayoutConstraints.exact(240, 80);
        LayoutEnvironment<String> viewport = LayoutEnvironment.of(800, 600);
        tree.compute(root, panel, viewport);
        Rect box = tree.getLayout(child).borderBox();
        System.out.println(box.width()); // 120.0
    }
}
```

`LayoutTree<C>` keeps the owner you supply for each node. Use one thread per tree. A `NodeId` belongs to its creating tree. Moving a child with `appendChild` or `insertChild` preserves its handle. `removeChild` detaches it for reuse. `removeNode` releases the node and its descendants and invalidates their handles.

## Measuring and updating

- Use `LayoutConstraints.exact` for a fixed root box, `available` for an upper bound or `width` for a fixed width with unconstrained height. The viewport in `LayoutEnvironment` can be larger than that root box.
- Pass structured lengths such as `Length.percent(50)`, `Length.rem(2)` or `Length.calc(LengthExpression.percent(50).subtract(LengthExpression.px(4)))`. Parse CSS in the host.
- For an image, `tree.setMeasureCallback(image, (owner, input) -> MeasureResult.of(64, 32))` supplies a natural size. For baseline alignment, return `new MeasureResult(width, height, baseline)` with the baseline measured from the top of the content. The callback can inspect the available sizes and their `MeasureMode` values.
- Use `setInlineContentProvider` for text. Implement `InlineContent.width`, `baseline` and `run` using your font system. Give each run its resolved `WhiteSpace`, `WordBreak` and `OverflowWrap` settings. Both `BREAK_WORD` and `ANYWHERE` can split long words, but only `ANYWHERE` reduces their minimum width. For editors, `preserveTrailingLine` keeps the empty line after a final newline.
- After layout, `getWrappedText(node)` returns lines, UTF-16 start offsets and the widest line. Use `measureText(node)` for the height after line clamping. For mixed inline content, each result from `textRuns(node)` has its own `wrapped()` offsets relative to that run. Treat cached results as read-only. When measuring directly, `wrap(0)` requests natural width and `wrapAtWidth(0)` lays out a zero-width box.
- Use `setScrollProvider` on scroll containers to supply `ScrollInfo`. A compute pass checks the current scroll values, including changes that affect sticky descendants.
- Style and tree changes invalidate layout automatically. When a callback would return different data, for example after an image loads, call `markDirty(node)` or `markSubtreeDirty(node)` and compute again. For a global font change, increment the last argument to `new LayoutEnvironment<>(viewportWidth, viewportHeight, rootFontSize, defaultFontSize, version)`.
- Read `getLayout` after computing. It exposes border, padding and content boxes, content size, baseline, visibility and flow status. `getInlineLayout` and `getGridLayout` expose line boxes and track sizes. `LayoutReport.cacheHit()` tells you when a whole pass was reused.

See [RetainedLayoutTest](src/test/java/com/sighs/apricitylayout/RetainedLayoutTest.java) for runnable examples. Hosts that already schedule partial layout, including ApricityUI, can bind a `LayoutSource` and use `resolve(node)` to request geometry on demand. In this mode the host supplies the tree relationships and invalidation versions.

## WPT compatibility suite

Run `.\gradlew.bat wptVerify --offline` to compare AL against the reviewed baseline. Use `wptTest` to inspect the full report and `wptSelfTest` to check the comparator with controlled errors. Java replay uses the public API and versioned JSON fixtures. See the [setup and commands](wpt/README.md), [compatibility snapshot](wpt/COMPATIBILITY.md) and [prioritized findings](wpt/DEFECTS.md).

## License

[GNU Lesser General Public License 2.1](LICENSE). The layout algorithms originate in ApricityUI.
