# Layout findings and coverage priorities

The [reviewed baseline](COMPATIBILITY.md) records 513 failing documents. The current replay has 777 passes, zero failures and six unresolved pages among 783 executed documents. All edit and restore comparisons match. Node numbers below are zero-based indices in the fixture, with `body` at node 0. All measurements are CSS px.

Reproduce a finding from the repository root by substituting any path in the tables. Inspect `wpt/output/single/report.md` and the corresponding module entry under `wpt/fixtures/`.

```powershell
.\gradlew.bat wptReport '-PwptCase=css/css-grid/grid-definition/flex-content-resolution-rows-002.html' --offline
```

## P0. Retained and fresh trees now agree

All 783 replayed pages now match on both edit and restore. The table records the original failures for comparison. The regression tests in [RetainedLayoutTest](../src/test/java/com/sighs/apricitylayout/RetainedLayoutTest.java) cover margin-adjusted widths, percentage sizing, Flex allocation, Grid track sizing, float exclusions and table spans. The verification task now rejects any incremental difference, including one recorded in the initial baseline.

With identical public API inputs, 166 of 783 pages diverged after an edit or restore. A discrepancy remained after restoration on 149 pages. The 166 include 87 test subjects and 79 references. Grid accounts for 63, Flex for 37 and writing modes for 28. This comparison is independent of Chromium's layout decisions.

| Upstream path | Reproduction and first value to isolate | Fresh | Retained |
| --- | --- | ---: | ---: |
| `css/css-grid/grid-definition/flex-content-resolution-rows-002.html` | Resize node 3 to 37 × 19, restore its original percentage sizes and read node 2 border height | 20 | 39 |
| `css/css-flexbox/flexbox-column-row-gap-004.html` | Resize node 2 and read node 4 border height during the edit | 224 | 259.4 |
| `css/css-flexbox/column-reverse-gap.html` | Resize node 3, restore its style and read Flex node 2 border width | 800 | 784 |

The Grid example combines `minmax(10px, max-content)` and `minmax(10px, 1fr)` rows with a percentage-sized Ahem child. The fix preserves measurements made during the current pass and keeps the grid area indefinite while sizing tracks. The Flex gap example exercises a separate change to sibling geometry during the edit.

In `column-reverse-gap.html` the Flex child now measures 784 in Chromium and both AL trees. All four original height and offset assertions and all 24 browser coordinates match.

## P1. Failures supported by original WPT assertions

All 130 replayable pages under `css/css-flexbox/abspos/` and `css/css-grid/abspos/` now pass. They cover 1,526 helper assertions and 5,684 Chromium coordinates, including linked references. [PositionedLayoutTest](../src/test/java/com/sighs/apricitylayout/PositionedLayoutTest.java) also exercises mixed auto and explicit insets, percentage tracks after flex shrink, and an edit to a sibling track behind a stationary wrapper.

In `position-absolute-015.html` the single-item Flex static position gives offset 150 and viewport x 163. In `grid-positioned-items-gaps-001.html` the auto lines reach both outer padding edges, giving a containing block of 830 by 230. Explicit lines use existing track edges and exclude adjacent gaps.

The initial baseline had 68 failing helper pages with missed assertions and 29 more with geometry differences. All 432 assertions in `align-content-horiz-001a.html` and all 90 in `position-absolute-fit-content-auto-margin.html` now pass. The [Flex distribution tests](../src/test/java/com/sighs/apricitylayout/FlexDistributionTest.java) cover line stretching, percentage gaps, automatic minima, intrinsic sizes, reversed axes and baseline alignment.

Both `floats-rule3-outside-left-002.xht` and `abs-pos-border-offset-001.html` now match every captured coordinate. Other reductions in the retained layout tests cover Grid image contributions, vertical line struts and trailing spaces between fragments.

## Remaining comparison differences

The replay matches 6,571 of 6,577 executed helper assertions and 61,129 of 61,140 Chromium coordinates. Two documents account for all observed differences. Each has upstream width expectations that conflict with Chromium.

| Upstream path | Helper assertions | Chromium coordinates |
| --- | ---: | ---: |
| `css/css-flexbox/intrinsic-size/row-005.html` | 3/9 | 212/212 |
| `css/css-flexbox/intrinsic-size/row-wrap-001.html` | 5/5 | 109/120 |

Two more documents have testharness or browser conflicts. All executed checks match on `shrinking-column-flexbox.html`. On `default-overflow-with-scroll.html` all 56 coordinates match and 12 scroll assertions lack a reliable projection. Two other replayed pages have unsupported assertions. Nine conversion failures occur before replay due to missing resources, unavailable intrinsic sizes, empty layout subjects or missing geometric checks.

## Coverage work

1. Preserve original checks while adding host representations for inline separators, mixed inline children and deterministic text metrics. The non-Ahem filter includes explanatory text, so review the visible text and its geometric influence before widening support.
2. Address intrinsic size keywords in ordinary size properties, `margin-trim` and vertical text runs. Box and Inline currently replay only linked references. Each extension needs a direct test subject and a check that its inputs retain unresolved sizing semantics.
3. Validate the 13 conversion failures independently. Inspect the four Chromium conflicts alongside the captured helper values, then the missing image resources, empty body projections and helper without assertions. Keep these statuses visible while the evidence is incomplete.

For each reduction, compare the original fixture, a minimal `LayoutTree` and a fresh rebuild. Run the single case, its module and the full `wptVerify` before reviewing a baseline change. The source pin, upstream expectations and tolerances belong to the test environment and stay independent of algorithm fixes.
