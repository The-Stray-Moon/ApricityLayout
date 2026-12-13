# Reviewed WPT compatibility baseline

This snapshot records the first full baseline for WPT `a6f29b0bedaf3f1edba7b6739127fe8e713bfcb3` with Chromium 141.0.7390.37, 800 × 600 CSS px, DPR 1 and a 0.25 px snapshot tolerance. Run `.\gradlew.bat wptReport --offline` for current results. The [runner guide](README.md) describes comparison rules and [the findings](DEFECTS.md) identify cases for reduction.

## Collection and replay

The inventory covers **23,997 documents**. The browser opened 5,437 candidates. The probe collected 972 geometric snapshots. The Java host replayed **783 pages** (3.26% of the inventory). The inventory includes support and reference documents, manual tests and cases that require a browser feature outside the adapter.

| Document group | Inventoried | Replayed | PASS | FAIL | Replayed with unresolved status |
| --- | ---: | ---: | ---: | ---: | ---: |
| `check-layout-th` | 999 | 115 | 9 | 100 | 6 |
| Reftest subjects | 12,754 | 250 | 42 | 208 | 0 |
| Linked references | 5,529 | 418 | 213 | 205 | 0 |
| Other testharness pages | 1,322 | 0 | 0 | 0 | 0 |
| Other documents | 3,393 | 0 | 0 | 0 | 0 |
| Total | 23,997 | 783 | 264 | 513 | 6 |

The 365 test pages produced 51 passes and 308 failures. Four replayed pages had Chromium or testharness conflicts and two needed unobservable margin assertions. The 418 linked references measure each reference document's geometry independently. A passing reference gives its referring test zero additional credit. Reftest rows describe geometry only.

## Comparison rates

| Observation | Matched / executed | Matched / collected |
| --- | ---: | ---: |
| Original WPT assertions | 4,686 / 6,532 (71.74%) | 4,686 / 74,945 (6.25%) |
| Chromium border-box coordinates | 50,604 / 61,140 (82.77%) | 50,604 / 74,688 (67.75%) |
| Incremental pages matching fresh trees | 617 / 783 (78.80%) | 617 / 783 (78.80%) |

The collected denominator includes every extracted assertion or captured coordinate even when Java cannot execute it. Both rates count actual comparisons on pages that later receive an unresolved status. Only 109 pages executed an original helper assertion. Restricting the geometry comparison to test pages yields 28,313 matches over 37,716 executed coordinates. Incremental comparison found a difference on 87 test pages and 79 references.

The probe extracted checks from 998 of 999 helper pages. It recorded multiple calls on 99 pages. The remaining table page invoked the helper without geometric checks. Across the entire collection, 1,084 extracted values conflicted with Chromium and the browser reported 560 failing subtests. One subtest can contain many checks. Both counts include unsupported documents.

## Module coverage

Tests and refs count replayed pages. Captured counts documents with rectangles. Status columns cover the whole inventory. WPT and Chromium show matches over **executed** observations. Incremental shows fully matching pages over completed comparisons. A dash means zero executions. Each module had zero infrastructure errors and zero timeouts.

| Module | Documents | Captured | Tests | Refs | PASS | FAIL | Unsupported | Conversion failed | WPT | Chromium | Incremental |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| css-flexbox | 1966 | 303 | 169 | 114 | 67 | 213 | 1683 | 3 | 2712/3801 | 28634/33896 | 246/283 |
| css-grid | 3262 | 327 | 111 | 120 | 78 | 153 | 3026 | 5 | 1942/2630 | 10772/14816 | 168/231 |
| css-position | 485 | 18 | 3 | 15 | 10 | 8 | 466 | 1 | 23/90 | 583/780 | 14/18 |
| css-sizing | 881 | 115 | 10 | 54 | 24 | 40 | 816 | 1 | 2/2 | 1307/1540 | 55/64 |
| css-box | 176 | 17 | 0 | 3 | 2 | 1 | 173 | 0 | — | 67/68 | 3/3 |
| css-align | 342 | 5 | 2 | 3 | 2 | 2 | 337 | 1 | — | 118/144 | 4/5 |
| CSS2 | 11318 | 105 | 42 | 63 | 67 | 36 | 11214 | 1 | 7/9 | 6918/7096 | 91/105 |
| css-tables | 418 | 16 | 7 | 8 | 9 | 6 | 402 | 1 | — | 519/592 | 14/15 |
| css-inline | 373 | 7 | 0 | 7 | 0 | 7 | 366 | 0 | — | 117/136 | 5/7 |
| css-text | 2916 | 9 | 3 | 6 | 0 | 9 | 2907 | 0 | — | 254/300 | 2/9 |
| css-writing-modes | 1860 | 50 | 18 | 25 | 5 | 38 | 1817 | 0 | — | 1315/1772 | 15/43 |
| Total | 23997 | 972 | 365 | 418 | 264 | 513 | 23207 | 13 | 4686/6532 | 50604/61140 | 617/783 |

CSS2 includes 17 normal-flow, 48 float and 4 absolute positioning replays, counting linked references. Across the suite, 75 replayed documents use Ahem measurements and 78 use intrinsic image dimensions.

`css-box` and `css-inline` currently replay only linked references. All 42 Box helper pages depend on `margin-trim`. Their 305 checks remain in the collected denominator. The 14 Inline helper pages contribute 216 collected checks. Ordinary box behavior also has direct coverage in `css/CSS2/margin-padding-clear/margin-auto-on-block-box.html` and `css/css-sizing/thin-element-render.html`.

## Coverage limits

The report assigns one primary reason per unresolved page. Static filters can reject pages containing author instructions or explanatory text. These counts describe conversion coverage and include browser facilities outside the scope of a layout library.

| Frequent primary reason | Documents |
| --- | ---: |
| Non-Ahem text metrics, including conservative text prefilter | 12,400 |
| No declarative geometry oracle | 4,715 |
| Mixed inline content | 1,196 |
| Grid lanes or masonry | 1,020 |
| Scripted reftest | 834 |
| Text between inline siblings | 692 |
| Native controls or embedded content | 690 |
| Vertical text metrics | 259 |
| `margin-trim` | 117 |

The 13 conversion failures comprise four browser or harness conflicts during replay, four unresolved relative `pink-image.png` requests, two missing intrinsic image sizes, two documents without a layout subject below the body and one helper call without geometric assertions. The per-page paths and reasons appear in `wpt/output/full/results.json`.

The [reviewed baseline](baseline.json) records 1,820 cases explicitly. The pinned module digests and document counts also cover unsupported pages without extracted observations. A clean verification means zero new regressions relative to these observations. The 513 failing pages remain visible in every full report.
