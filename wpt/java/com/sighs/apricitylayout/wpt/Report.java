package com.sighs.apricitylayout.wpt;

import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;

import static com.sighs.apricitylayout.wpt.Fixture.Status.*;

final class Report {
    private static final class Totals {
        int pages, replayed, assertions, assertionsRun, assertionsPassed, geometry, geometryRun, geometryPassed;
        int incrementalRun, incrementalFailed;
        int helperPages, extractedPages, capturedPages, conflicts, harnessFailures;
        Map<Fixture.Status, Integer> statuses = new EnumMap<>(Fixture.Status.class);

        Totals() {
            for (Fixture.Status s : Fixture.Status.values()) statuses.put(s, 0);
        }

        void add(Replay.Result r) {
            pages++;
            if ("check-layout-th".equals(r.type)) helperPages++;
            if (r.assertions > 0) extractedPages++;
            if (r.geometry > 0) capturedPages++;
            conflicts += r.oracleConflicts;
            harnessFailures += r.harnessFailures;
            statuses.merge(r.status, 1, Integer::sum);
            if (r.geometryRun > 0) replayed++;
            assertions += r.assertions;
            assertionsRun += r.assertionsRun;
            assertionsPassed += r.assertionsPassed;
            geometry += r.geometry;
            geometryRun += r.geometryRun;
            geometryPassed += r.geometryPassed;
            if (r.incrementalRun) incrementalRun++;
            if (r.differences.stream().anyMatch(d -> d.key.startsWith("incremental/"))) incrementalFailed++;
        }

        String row(String label) {
            StringBuilder line = new StringBuilder("| " + label + " | " + replayed + "/" + pages + " | ");
            for (int count : statuses.values()) line.append(count).append(" | ");
            return line + rate(assertionsPassed, assertions) + " | " + rate(geometryPassed, geometry)
                    + " | " + rate(incrementalRun - incrementalFailed, incrementalRun) + " |\n";
        }

        String collection(String label) {
            return "| " + label + " | " + extractedPages + "/" + helperPages + " | " + capturedPages
                    + " | " + rate(assertionsPassed, assertionsRun) + " | " + rate(geometryPassed, geometryRun)
                    + " | " + harnessFailures + " | " + conflicts + " |\n";
        }

        private static String rate(int passed, int total) {
            return total == 0 ? "—" : String.format(Locale.ROOT, "%d/%d (%.2f%%)", passed, total, 100.0 * passed / total);
        }
    }

    private static final class History {
        String revision;
        JsonObject manifest;
        double tolerance;
        Map<String, Record> cases = new TreeMap<>();
    }

    private static final class Record {
        Fixture.Status status;
        int assertions, geometry, capturedAssertions, capturedGeometry;
        boolean incremental;
        Map<String, Double> failures = new TreeMap<>();

        Record(Replay.Result r) {
            status = r.status;
            assertions = r.assertionsRun;
            geometry = r.geometryRun;
            capturedAssertions = r.assertions;
            capturedGeometry = r.geometry;
            incremental = r.incrementalRun;
            for (Replay.Diff d : r.differences) failures.put(d.key, d.error == null ? Double.MAX_VALUE : d.error);
        }
    }

    private static List<String> regressions(Record old, Record now) {
        List<String> found = new ArrayList<>();
        if (now.assertions < old.assertions || now.geometry < old.geometry || now.capturedAssertions < old.capturedAssertions
                || now.capturedGeometry < old.capturedGeometry || old.incremental && !now.incremental)
            found.add("lost coverage");
        if ((old.status == PASS && now.status != PASS) || (old.status == FAIL && now.status != FAIL && now.status != PASS))
            found.add("lost comparable result");
        if (now.status == CONVERSION_FAILED && old.status != CONVERSION_FAILED) found.add("new conversion failure");
        now.failures.forEach((key, error) -> {
            Double prior = old.failures.get(key);
            if (prior == null) found.add(key);
            else if (error > prior + 1e-7) found.add(key + " error " + prior + " → " + error);
        });
        return found;
    }

    static boolean regressed(Replay.Result before, Replay.Result after) {
        return !regressions(new Record(before), new Record(after)).isEmpty();
    }

    final JsonObject source;
    final double tolerance;
    final Totals totals = new Totals();
    final Map<String, Totals> modules = new LinkedHashMap<>();
    final Map<String, Totals> types = new TreeMap<>();
    final Map<String, Totals> css2 = new TreeMap<>();
    final Map<String, Integer> reasons = new TreeMap<>();
    final List<String> changes = new ArrayList<>(), regressions = new ArrayList<>();
    final List<Replay.Result> cases = new ArrayList<>();
    private final transient Path output;
    private final transient History current = new History();
    private final transient History previous;
    private final transient String module, id;
    private final transient boolean smoke;

    Report(JsonObject manifest, double tolerance, boolean smoke, String module, String id) throws IOException {
        this.source = manifest.getAsJsonObject("source");
        current.manifest = manifest;
        this.tolerance = tolerance;
        this.smoke = smoke;
        this.module = module;
        this.id = id;
        current.revision = source.get("revision").getAsString();
        current.tolerance = tolerance;
        String scope = smoke ? "smoke-run" : !id.isEmpty() ? "single" : !module.isEmpty() ? module : "full";
        output = Paths.get("output", scope);
        Path baseline = Paths.get(System.getProperty("wptBaseline", "baseline.json"));
        if (System.getProperty("wptBaseline") != null && !Files.isRegularFile(baseline))
            throw new IOException("Missing requested baseline " + baseline);
        previous = Files.exists(baseline)
                ? Runner.JSON.fromJson(new String(Files.readAllBytes(baseline), java.nio.charset.StandardCharsets.UTF_8), History.class)
                : null;
    }

    void add(Replay.Result r) {
        cases.add(r);
        totals.add(r);
        String[] path = r.id.split("/");
        String area = path[1];
        modules.computeIfAbsent(area, k -> new Totals()).add(r);
        types.computeIfAbsent(r.type, k -> new Totals()).add(r);
        if (area.equals("CSS2")) css2.computeIfAbsent(path.length > 3 ? path[2] : "(root)", k -> new Totals()).add(r);
        if (r.reason != null) reasons.merge(r.reason, 1, Integer::sum);
        if (r.status == UNSUPPORTED && r.geometry == 0 && r.assertions == 0
                && (previous == null || !previous.cases.containsKey(r.id))) return;
        Record now = new Record(r);
        if (r.geometry > 0 || r.assertions > 0 || r.status != UNSUPPORTED) current.cases.put(r.id, now);
        if (previous == null) return;
        Record old = previous.cases.get(r.id);
        if (old == null) {
            if (current.cases.containsKey(r.id)) changes.add(r.id + " added " + r.status);
            if (r.status == FAIL || r.status == CONVERSION_FAILED) regressions.add(r.id + " new failing case");
            return;
        }
        if (old.status != now.status || !old.failures.equals(now.failures) || old.incremental != now.incremental
                || now.assertions != old.assertions || now.geometry != old.geometry) {
            changes.add(r.id + " " + old.status + " → " + now.status + ", differences " + old.failures.size()
                    + " → " + now.failures.size() + ", WPT executed " + old.assertions + " → " + now.assertions
                    + ", coordinates " + old.geometry + " → " + now.geometry);
        }
        r.regressions.addAll(regressions(old, now));
        for (String key : r.regressions) regressions.add(r.id + " " + key);
    }

    private static void appendTable(StringBuilder md, Map<String, Totals> groups) {
        md.append("| Scope | Coverage | PASS | FAIL | UNSUPPORTED | CONVERSION_FAILED | INFRA_ERROR | TIMEOUT | WPT | Chromium | Incremental |\n")
                .append("|---|---|---|---|---|---|---|---|---|---|---|\n");
        groups.forEach((name, counts) -> md.append(counts.row(name)));
    }

    void finish(boolean verify) throws IOException {
        if (previous != null) {
            if (!current.manifest.equals(previous.manifest)) regressions.add("Fixture manifest or environment changed");
            if (previous.tolerance != tolerance) regressions.add("Snapshot tolerance changed");
        }
        if (previous != null && !smoke) {
            Set<String> present = new HashSet<>();
            for (Replay.Result r : cases) present.add(r.id);
            for (String old : previous.cases.keySet()) {
                if (!module.isEmpty() && !old.startsWith("css/" + module + "/")) continue;
                if (!id.isEmpty() && !old.equals(id)) continue;
                if (!present.contains(old)) regressions.add("missing " + old);
            }
        }
        StringBuilder md = new StringBuilder("# ApricityLayout WPT\n\n");
        md.append("WPT `").append(current.revision).append("`, Chromium ")
                .append(source.getAsJsonObject("environment").get("chromium").getAsString())
                .append(", tolerance ").append(tolerance).append(" CSS px.\n\n")
                .append("Coverage counts replayed pages over inventoried documents. Rates include every extracted assertion ")
                .append("and every captured border-box coordinate, including unexecuted checks. ")
                .append("WPT executed ").append(totals.assertionsRun).append(", Chromium executed ").append(totals.geometryRun)
                .append(". Incremental counts matching pages over completed warm/cold comparisons. WPT numeric error must be below 1 px, padding is exact, incremental tolerance is 1e-7.\n\n");
        appendTable(md, modules);
        md.append(totals.row("Total"));
        md.append("\n## Collection and execution\n\n")
                .append("Helper coverage counts pages with extracted assertions over helper documents. ")
                .append("Execution counts include passing and failing comparisons. ")
                .append("Harness failures count Chromium subtests. Conflicts count extracted values that disagree with Chromium, including unsupported pages.\n\n")
                .append("| Module | Helpers | Snapshots | WPT executed | Chromium executed | Harness failures | Oracle conflicts |\n")
                .append("|---|---|---|---|---|---|---|\n");
        modules.forEach((name, counts) -> md.append(counts.collection(name)));
        md.append(totals.collection("Total"));
        md.append("\n## Document types\n\n")
                .append("Reference pages measure the linked document's geometry independently. ")
                .append("Reftest results cover layout geometry only.\n\n");
        appendTable(md, types);
        if (!css2.isEmpty()) {
            md.append("\n## CSS2 directories\n\n");
            appendTable(md, css2);
        }
        md.append("\n## History\n\n").append(previous == null ? "Initial run" : changes.size() + " changes")
                .append(", ").append(regressions.size()).append(" new regressions.\n\n");
        for (String change : changes) md.append("- ").append(change).append("\n");
        for (String regression : regressions) md.append("- **Regression** ").append(regression).append("\n");
        md.append("\n## Coverage gaps\n\n");
        reasons.forEach((name, count) -> md.append("- ").append(count).append(" × ").append(name).append("\n"));
        md.append("\n## Differences\n\n");
        for (Replay.Result r : cases) {
            if (cases.size() > 1 && r.differences.isEmpty() && r.status != INFRA_ERROR && r.status != TIMEOUT && r.status != CONVERSION_FAILED) continue;
            md.append("### ").append(r.id).append(" · ").append(r.status).append(" · ").append(r.type).append("\n\n");
            if (r.incrementalRun) md.append("Edited node ").append(r.editedNode).append(".\n\n");
            if (r.harnessFailures > 0 || r.oracleConflicts > 0)
                md.append("Harness failures ").append(r.harnessFailures).append(", oracle conflicts ")
                        .append(r.oracleConflicts).append(".\n\n");
            if (r.reason != null) md.append(r.reason).append("\n\n");
            if (!r.differences.isEmpty()) md.append("| Check | Expected | Actual | Absolute error |\n|---|---|---|---|\n");
            for (Replay.Diff d : r.differences)
                md.append("| ").append(d.key).append(" | ").append(d.expected).append(" | ").append(d.actual)
                        .append(" | ").append(d.error).append(" |\n");
            md.append("\n");
        }
        Runner.save(output.resolve("results.json"), Runner.JSON.toJson(this));
        Runner.save(output.resolve("report.md"), md.toString());
        Runner.save(output.resolve("baseline.json"), new com.google.gson.GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create().toJson(current));
        System.out.print(totals.row("Total"));
        System.out.println(totals.statuses + ", " + regressions.size() + " regressions, wpt/" + output);
        if (verify && totals.incrementalFailed > 0)
            throw new AssertionError(totals.incrementalFailed + " retained trees differ from fresh layouts in " + output);
        if (verify && (previous == null || !current.revision.equals(previous.revision) || tolerance != previous.tolerance
                || !regressions.isEmpty() || totals.statuses.get(TIMEOUT) > 0 || totals.statuses.get(INFRA_ERROR) > 0))
            throw new AssertionError("Check the baseline, environment and regressions in " + output);
    }
}
