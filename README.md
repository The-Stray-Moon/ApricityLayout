# ApricityLayout

ApricityLayout computes box geometry, text wrapping and scroll ranges for Java UI frameworks. It supports block and inline flow, baselines, Flex, Grid, tables, floats, clearing, and absolute, fixed and sticky positioning. The host supplies styles, font metrics, intrinsic sizes and scroll offsets, then uses the results for painting and hit testing.

The library targets **Java 8** and only uses the JDK at runtime. Its main entry point is `com.sighs.apricitylayout.api.LayoutTree`, with `NodeId` handles kept in the same package. It does not load a game, a mod loader, a DOM or a renderer.

## Gradle dependency

```groovy
repositories {
    maven { url = uri('https://maven.sighs.cc/repository/maven-releases/') }
}
dependencies {
    implementation 'com.sighs:apricitylayout:0.5.0'
}
```

## Package boundaries

Start with `LayoutTree` and `NodeId` from `com.sighs.apricitylayout.api`. Import styles, geometry, measurements, text and scrolling from the subpackages below. Options such as `FlexStyle.Wrap`, `GridTemplate.GridTrack` and `InlineContent.WhiteSpace` are defined with the types they configure. `Alignment` is shared by Flex and Grid.

| Package under `com.sighs.apricitylayout` | Responsibility |
| --- | --- |
| `api` | `LayoutTree` and `NodeId`, the two public entry points |
| `api.style` | Layout styles, display values and structured lengths |
| `api.geometry` | Resolved edges, box dimensions and positioned layout results |
| `api.measure` | Measurement callbacks and results |
| `api.content` | Inline content and line layout results |
| `api.host` | Root constraints, environment and retained layout source |
| `api.scroll` | Scrollbar styles, scroll ranges, offset providers and resumable layout passes |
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

## Scroll containers

A vertical scrollbar can make a previously fitting child too wide. In this example a 97 × 61 child exceeds the panel height by one unit. The vertical track takes eight units of width, which triggers a horizontal track five units high. A single `compute` call resolves both tracks.

```java
import com.sighs.apricitylayout.api.LayoutTree;
import com.sighs.apricitylayout.api.NodeId;
import com.sighs.apricitylayout.api.geometry.BoxMetrics;
import com.sighs.apricitylayout.api.host.LayoutConstraints;
import com.sighs.apricitylayout.api.host.LayoutEnvironment;
import com.sighs.apricitylayout.api.scroll.ScrollMetrics;
import com.sighs.apricitylayout.api.scroll.ScrollbarGutter;
import com.sighs.apricitylayout.api.scroll.ScrollbarStyle;
import com.sighs.apricitylayout.api.style.LayoutStyle;
import com.sighs.apricitylayout.api.style.Length;
import com.sighs.apricitylayout.api.style.Overflow;

public class ScrollExample {
    public static void main(String[] args) {
        LayoutTree<String> tree = new LayoutTree<>();
        NodeId panel = tree.createNode("panel");
        NodeId child = tree.createNode("child");
        tree.appendChild(panel, child);
        tree.setStyle(panel, LayoutStyle.builder()
                .overflowX(Overflow.AUTO).overflowY(Overflow.AUTO)
                .scrollbar(new ScrollbarStyle(ScrollbarGutter.AUTO, 5, 8)).build());
        tree.setStyle(child, LayoutStyle.builder()
                .width(Length.px(97)).height(Length.px(61)).build());

        LayoutConstraints size = LayoutConstraints.exact(100, 60);
        LayoutEnvironment<String> view = LayoutEnvironment.of(800, 600);
        tree.compute(panel, size, view);
        BoxMetrics box = tree.resolveBoxMetrics(panel);
        ScrollMetrics scroll = tree.getScrollMetrics(panel);
        System.out.println(box.innerSize().width());  // 92.0
        System.out.println(scroll.port().height());   // 55.0
        System.out.println(scroll.maxScrollLeft());   // 5.0
        System.out.println(scroll.maxScrollTop());    // 6.0

        tree.removeChild(panel, child);
        tree.compute(panel, size, view);
        System.out.println(tree.getScrollMetrics(panel).port().width()); // 100.0
    }
}
```

The default `ScrollbarStyle.OVERLAY` reserves zero space and still computes the full scroll range. To reserve space, pass the gutter policy, horizontal track height and vertical track width in that order. Include any track insets in the thickness. Use `horizontal()` and `vertical()` to check which bars the layout requests. The host chooses how to draw them.

- `ScrollbarGutter.AUTO` reserves space as bars appear. `STABLE` keeps space on a scroll container's inline edge even when content fits. `STABLE_BOTH_EDGES` mirrors this space on the opposite edge. In horizontal writing, two eight-unit gutters leave 84 units of a 100-unit width and shift the content origin by eight.
- `Overflow.AUTO` requests bars on overflow. `SCROLL` always requests them. `HIDDEN` allows programmatic scrolling and stable gutters. `VISIBLE` and `CLIP` have zero scroll range. When paired with a scrollable axis, `VISIBLE` becomes `AUTO` and `CLIP` becomes `HIDDEN`.
- `ScrollMetrics.port()` is the visible client size. `content()` measures the layout extent, at least as large as the port. Both include padding. Use `maxScrollLeft()` and `maxScrollTop()` directly. Painting effects and scroll offsets leave these measurements unchanged.
- To scroll, register `setScrollProvider` and supply a `ScrollInfo` with the current offsets. Call `compute` again after an offset change. The tree reuses measurements and updates positions, including sticky descendants.

## Reading box geometry

`resolveBoxMetrics(node)` returns immutable dimensions without requesting the node's position. `resolveBoxSides(node)` resolves just the margin, padding, border and automatic margin flags. For positioned geometry, use `getLayout(node)` after `compute`. Its `boxMetrics()` exposes the same dimensions.

| Result | Meaning |
| --- | --- |
| `BoxMetrics.outerSize()` | Border size plus signed margins. Layout already accounts for automatic margin offsets. |
| `rawInnerSize()` and `innerSize()` | Content space before and after subtracting the four `gutter()` edges. Only the final size is clamped to zero. |
| `LayoutResult.renderOrigin()` | Drawing origin before applying the node's signed margins, after scrolling and before visual transforms. |
| `borderBox()` and `paddingBox()` | Rectangles outside and inside the border. Both include reserved scrollbar space. |
| `clientBox()` and `contentBox()` | Rectangles after removing gutters, with and without padding respectively. |

## Measuring and updating

- Use `LayoutConstraints.exact` for a fixed root box, `available` for an upper bound or `width` for a fixed width with unconstrained height. The viewport in `LayoutEnvironment` can be larger than that root box.
- Pass structured lengths such as `Length.percent(50)`, `Length.rem(2)` or `Length.calc(LengthExpression.percent(50).subtract(LengthExpression.px(4)))`. Parse CSS in the host.
- For an image, `tree.setMeasureCallback(image, (owner, input) -> MeasureResult.of(64, 32))` supplies a natural size. For baseline alignment, return `new MeasureResult(width, height, baseline)` with the baseline measured from the top of the content. The callback can inspect the available sizes and their `MeasureMode` values.
- Use `setInlineContentProvider` for text. Implement `InlineContent.width`, `baseline` and `run` using your font system. Give each run its resolved `WhiteSpace`, `WordBreak` and `OverflowWrap` settings. Both `BREAK_WORD` and `ANYWHERE` can split long words, but only `ANYWHERE` reduces their minimum width. For editors, `preserveTrailingLine` keeps the empty line after a final newline.
- After layout, `getWrappedText(node)` returns lines, UTF-16 start offsets and the widest line. Use `measureText(node)` for the height after line clamping. For mixed inline content, each result from `textRuns(node)` has its own `wrapped()` offsets relative to that run. Treat cached results as read-only. When measuring directly, `wrap(0)` requests natural width and `wrapAtWidth(0)` lays out a zero-width box.
- Style and tree changes invalidate layout automatically. When a callback would return different data, for example after an image loads, call `markDirty(node)` or `markSubtreeDirty(node)` and compute again. For a global font change, increment the last argument to `new LayoutEnvironment<>(viewportWidth, viewportHeight, rootFontSize, defaultFontSize, version)`.
- `getLayout` also reports the baseline, visibility and flow status. `getInlineLayout` and `getGridLayout` expose line boxes and track sizes. `LayoutReport.cacheHit()` tells you when a whole pass was reused.

See [RetainedLayoutTest](src/test/java/com/sighs/apricitylayout/RetainedLayoutTest.java) and [ScrollLayoutTest](src/test/java/com/sighs/apricitylayout/ScrollLayoutTest.java) for runnable examples.

## Grid template migration in 0.5.0

Hosts parse and validate their own style syntax, then pass the resulting track sizes, line names, repeats and placements to `GridTemplate.builder()`. This replaces subclassing `GridTemplate` and defining tracks on `GridStyle`. ApricityLayout expands repeats against the available size during each layout pass, so the same immutable template can be reused when a container changes size.

```java
import com.sighs.apricitylayout.api.style.Display;
import com.sighs.apricitylayout.api.style.GridStyle;
import com.sighs.apricitylayout.api.style.GridTemplate;
import com.sighs.apricitylayout.api.style.LayoutStyle;
import com.sighs.apricitylayout.api.style.Length;
import java.util.Collections;

GridTemplate.AxisTemplate pattern = GridTemplate.AxisTemplate.builder()
        .lineNames(Collections.singletonList("cell"))
        .track(GridTemplate.GridTrack.fixed(Length.px(40)))
        .build();
GridTemplate.AxisTemplate columns = GridTemplate.AxisTemplate.builder()
        .autoRepeat(false, pattern)
        .build();
GridTemplate template = GridTemplate.builder().columns(columns).build();
LayoutStyle style = LayoutStyle.builder().display(Display.GRID).template(template)
        .grid(GridStyle.builder().columnGap(Length.px(10)).build()).build();
```

For a 40-pixel repeated column with a 10-pixel gap, a 100-pixel container expands to two columns. A 200-pixel container expands to four. `autoRepeat(true, pattern)` marks those tracks for `auto-fit` collapsing after item placement. Fixed `repeat(count, pattern)` and subgrid line groups use the same structured builders.

## Host integration in 0.5.0

Hosts that schedule partial layout can bind a `LayoutSource` and call `resolve(node)` on demand. Supply tree relationships, invalidation versions and the track thicknesses in `LayoutStyle.Builder.scrollbar`. This replaces the old `LayoutSource.gutter` callback. Use `scrollViewport()` for the viewport and `controlContent()` for editable content measured without padding. Hosts constructing results directly can use `LayoutResult.of(origin, metrics, localBaseline, outOfFlow)` with a baseline relative to the content top.

For work split across frames, call `beginScrollPass(roots)` once. Inside a try-with-resources scope from `pass.enter()`, call `advance()` until it returns true or the frame budget expires. Close the scope between frames to hide provisional gutters. Once the pass converges, prepare geometry inside the scope and call `publish()` once to deliver the final results through `LayoutSource.publishScrollMetrics`. Call `cancel()` if the host abandons a pass. Standalone `compute` handles this process automatically.

## WPT compatibility suite

Run `.\gradlew.bat wptVerify --offline` to compare AL against the reviewed baseline. Use `wptTest` to inspect the full report and `wptSelfTest` to check the comparator with controlled errors. Java replay uses the public API and versioned JSON fixtures. See the [setup and commands](wpt/README.md), [compatibility snapshot](wpt/COMPATIBILITY.md) and [prioritized findings](wpt/DEFECTS.md).

## License

[GNU Lesser General Public License 2.1](LICENSE). The layout algorithms originate in ApricityUI.
