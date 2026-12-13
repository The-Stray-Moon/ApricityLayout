# ApricityLayout WPT

Run the regression check from the repository root with `.\gradlew.bat wptVerify --offline`. It compares the current library with a reviewed baseline, including individual failures on pages that already fail. See the [compatibility snapshot](COMPATIBILITY.md) for coverage and the [findings](DEFECTS.md) for reproducible examples.

## Daily Java replay

Use the project's JDK 17 toolchain. On a fresh machine, run `.\gradlew.bat wptTest` once with network access to populate the Gradle wrapper and dependency caches. The separate `wpt` source set compiles with `--release 8` and uses Gson 2.10.1 for test data. The library's runtime classpath stays empty. A checkout with the Gradle cache and versioned fixtures is sufficient for offline replay.

```powershell
.\gradlew.bat wptVerify --offline
.\gradlew.bat wptTest -PwptModule=css-grid --offline
.\gradlew.bat wptReport '-PwptCase=css/css-flexbox/column-reverse-gap.html' --offline
.\gradlew.bat wptVerify wptSelfTest -PwptSmoke=true --offline
```

Use `./gradlew` on Unix. `wptTest` and `wptReport` each replay the selection and write fresh results. `wptVerify` also enforces the regression policy. `wptSelfTest` searches the selection for a passing positive control with WPT assertions. Use the full or smoke selection for this task.

| Gradle property | Default | Meaning |
| --- | --- | --- |
| `wptModule` | All modules | Exact directory name from [source.json](source.json), including uppercase `CSS2` |
| `wptCase` | All paths | Exact upstream path starting with `css/`, with forward slashes |
| `wptSmoke` | `false` | Select the paths in [smoke.json](smoke.json) from the versioned modules |
| `wptTolerance` | `0.25` | Absolute error in CSS px allowed for Chromium coordinates |
| `wptTimeoutMs` | `5000` | Java replay time limit per page |
| `wptBaseline` | `baseline.json` | Comparison file relative to `wpt/` or an absolute path |

Quote arguments containing periods in PowerShell, e.g. `'-PwptTolerance=0.25'`. Selection filters intersect. An empty selection fails the command.

Reports go to `wpt/output/full/`, `wpt/output/<module>/`, `wpt/output/single/` or `wpt/output/smoke-run/`. Each run replaces the files for its scope. `report.md` shows coverage, history, reasons and differences. `results.json` contains every selected document and the expected, actual, absolute error and tolerance for each difference. `baseline.json` in the output directory is a candidate for review.

## Architecture and rollout

ApricityUI's `wpt/tools/run.mjs` inventories a pinned local corpus, compares results from `browser-adapter.mjs` and `aui-adapter.mjs`, and reports progress. AL shares the upstream revision, corpus isolation, browser probe and comparison approach. Its capture tools live here so the suite can run in an independent checkout. The Java adapter supplies the same public host inputs as an application using AL. Minecraft, ApricityUI, a DOM and a renderer are outside the replay process.

### Phase 1. Exercise the complete path

The 17 smoke paths cover Flex, Grid, sizing, positioned layout, box geometry, writing modes and explicit conversion limits. CSS2 auto margins and CSS sizing exercise ordinary boxes. A `css-box` margin-trim test records the missing capability, alongside a linked reference document. The smoke run exercises both accepted and rejected conversions.

1. `tools/fetch.mjs` verifies the pinned WPT archive and extracts the selected CSS directories with their shared resources. `tools/corpus.mjs` hashes sorted relative paths and file contents. The raw files, download cache, Node dependencies and output directories are local to this checkout.
2. `tools/capture.mjs` inventories each HTML/XHTML document, resolves local reference links and classifies the page. Playwright opens each candidate in an isolated Chromium context. Requests resolve against the local corpus. External resources and missing files produce explicit errors.
3. `tools/probe.js` snapshots the body subtree at each `checkLayout` call, before the original helper executes. It records selectors, the parent and descendant assertions, raw expectations, browser readings and testharness completion. Repeated calls retain their checks. Distinct layout states require a multi-state adapter and receive `UNSUPPORTED`. Static reftests and linked references use a snapshot after fonts and two animation frames.
4. Each entry in `fixtures/<module>.json` has a path, source SHA-256 and type. Representable pages carry `nodes` and `rectangles` in the same order. Helper pages retain available `checks` even when style conversion fails. The schema, upstream revision, environment, module counts and file digests live in [the manifest](fixtures/manifest.json). The Java runner checks this metadata before replay.
5. `Styles.java` maps the fixture to public style builders. `Replay.java` creates a viewport and body subtree using `LayoutTree`, registers host measurements and calls `compute` with exact viewport constraints. Only after layout does the comparator read the expected rectangles and assertion values.
6. `wptSelfTest` injects an assertion error, a positional error and combined size and position errors into the observed results. It checks the independent comparisons, strict helper tolerance, incomplete fixture rejection, coverage loss and a new difference on an already failing page. The fixtures and AL implementation stay independent of these controls.

### Phase 2. Measure all selected modules

The full inventory includes every matching document under the 11 directories in `source.json`. A static prefilter accounts for documents requiring scripts, input, unsupported fonts or other browser features. Helper pages have priority for assertion extraction. The [compatibility snapshot](COMPATIBILITY.md) separates actual tests, linked references and unexecuted assertions.

#### Host inputs and expected values

- The original file and its digest identify specified CSS declarations. Chromium handles the cascade and inheritance. The probe serializes selected **computed** properties through Typed OM and omits known defaults. The preflight checks preservation of `auto`, percentages, mixed `calc()`, intrinsic keywords and `fr`. Final border-box coordinates and browser values for WPT attributes live exclusively in the comparison data.
- The adapter handles px, percentages, auto, simple two-term addition or subtraction, Flex content basis, numeric Grid lines and spans, explicit and implicit tracks, fixed repetition, `minmax()`, intrinsic track breadths and fractions. It rejects unmapped values such as intrinsic keywords in a size field that only accepts `Length`, named Grid lines and subgrid. The original computed token survives in the fixture when the Java adapter rejects it.
- Host measurements include intrinsic image sizes, verified Ahem metrics for horizontal text leaves and horizontal or vertical line struts for inline boxes. AL lays out the boxes and breaks the lines. The adapter also represents empty editing hosts, middle-aligned table cells and an empty static block generated by the root element's `::before` pseudo-element. Mixed inline content, vertical text runs, active scrolling, other generated content and complex table borders still need coverage.
- A reftest measures the geometry of its own document. A `reference` measures a linked document separately and retains `referencedBy`. A reference pass credits only that document. Pixel equality, painting and the upstream match or mismatch verdict are outside this metric.

#### Three comparisons

| Comparison | Unit and tolerance | Denominator |
| --- | --- | --- |
| WPT helper | Each original numeric check requires absolute error below 1 CSS px. Padding requires exact equality. DOM integer metrics are projected from AL boxes, including offsets relative to the appropriate padding edge. | All extracted checks, plus a second rate over executed checks |
| Chromium | Each viewport-relative border-box x, y, width and height must be within `wptTolerance`. | All captured coordinates, plus a second rate over executed coordinates |
| Incremental | A page passes when every inspected value agrees within `1e-7` on edit and restore. | All pages completing both comparisons |

For an absolute child of a positioned non-grid parent, replay can recover an auto margin from the parent's padding edge, the child's border edge and the authored pixel inset when both opposing insets are specified. Scroll extents use the padding box and direct leaf border boxes from AL, accounting for reversed Flex axes and end padding. Nested scrolling content, non-default writing directions and explicit self-alignment between opposite insets require additional scroll-origin information. Unsupported metrics remain in the extracted counts with a reason. Display checks compare the exact keyword from AL's used display after blockification. The adapter supplies the inline default for image items in flex and grid containers. Counts include repeated assertions. Missing denominators appear as a dash. Page coverage uses all inventoried documents.

Run `node wpt/tools/capture.mjs --inline-metrics --verify` to verify `inline-metrics.json`. Omit `--verify` to regenerate it. The probe measures a separate shadow tree with the owner's font, line height and writing mode. It records the line extent and baseline from the logical block-start edge, text alignment, caret presence, table-cell alignment and root pseudo-element dimensions. A source digest and node index identify each input. Capture checks the input tree against the versioned fixture before writing the file.

The incremental pass selects a visible candidate, preferring a child with siblings. It sets width and height to 37 and 19 px, substituting 53 or 31 for an already equal value, then restores the original style. At each step the retained tree and a newly built tree receive identical inputs. The comparison covers every node's border, padding and content boxes, content size, baseline, visibility and out-of-flow state. The report uses the fresh result as expected and the retained result as actual.

### Phase 3. Review differences and protect the baseline

| Status | Interpretation |
| --- | --- |
| `PASS` | All applicable comparisons completed and matched. |
| `FAIL` | An executed WPT, Chromium or incremental comparison found a difference. |
| `UNSUPPORTED` | A feature, browser dependency, input representation or assertion lacks reliable coverage. |
| `CONVERSION_FAILED` | The capture is incomplete, a required resource is missing, or Chromium and the upstream helper disagree on a replayed case. |
| `INFRA_ERROR` | The capture or Java runner encountered an unexpected error. |
| `TIMEOUT` | Capture or replay exceeded its time budget. |

Capture limitations retain their status and reason. On a replayed page, a browser or testharness conflict takes priority over geometry differences. An independent mismatch takes priority over an unobservable assertion. Results retain the individual differences and unmatched assertion types for investigation. Validate the host mapping and reduce a reported discrepancy to a focused public API case before changing an algorithm. See [prioritized findings](DEFECTS.md).

`wptVerify` requires a baseline and compares individual check keys and error magnitudes. It rejects new failures, larger errors, lost comparable results or coverage, missing cases in scope, new conversion failures, infrastructure errors and timeouts. A changed fixture manifest, environment or snapshot tolerance also trips verification. The baseline includes per-case records for pages with observations or actionable statuses. The manifest covers the remaining unsupported inventory.

Every completed incremental comparison must also match the freshly constructed tree. Any mismatch on edit or restore fails `wptVerify` even if the same difference appears in a historical baseline.

After reviewing the full report, update [baseline.json](baseline.json) from `wpt/output/full/baseline.json` only for an intentional baseline revision. Review the manifest, module counts, status transitions, assertion coverage and changed errors together. Rerun `wptVerify` against the reviewed file. Keep algorithm changes and corpus updates in separate reviews so a change in evidence is visible.

## Browser capture and reproducibility

The optional capture path uses Node.js 18.17+ (tested with 24.19.0), npm, curl and tar. The lockfile pins Playwright 1.56.1. The source pin specifies Chromium 141.0.7390.37, 800 × 600 CSS px, DPR 1, a 16 px default font, the Ahem digest, en-US, UTC, light screen media, reduced motion and a 10 s capture budget per page.

```powershell
Push-Location wpt
npm ci
npx playwright install chromium --only-shell
Pop-Location
node wpt/tools/fetch.mjs
node wpt/tools/capture.mjs --smoke --verify
node wpt/tools/capture.mjs --verify
```

`fetch.mjs` verifies an existing corpus or extracts it from the pinned archive. `--smoke --verify` compares fresh smoke entries with the versioned modules. `--verify` checks the complete regeneration byte for byte. Both use the versioned inputs read-only. `--smoke` by itself writes an independent capture under `wpt/output/smoke/`. To regenerate the versioned modules and manifest deliberately, run `node wpt/tools/capture.mjs`. A capture timeout or infrastructure error stops generation before fixture writes.

Derived fixtures use the WPT revision recorded in [source.json](source.json). Resolve the original document by appending the entry's `id` to `corpus/` after fetching it. The upstream notice and redistribution terms accompany the data in [WPT-LICENSE.md](WPT-LICENSE.md).
