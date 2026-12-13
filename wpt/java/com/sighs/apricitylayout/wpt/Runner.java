package com.sighs.apricitylayout.wpt;

import com.google.gson.*;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.*;

import static com.sighs.apricitylayout.wpt.Fixture.Status.*;

public final class Runner {
    static final Gson JSON = new GsonBuilder().disableHtmlEscaping().create();
    private final String module = System.getProperty("wptModule", "");
    private final String id = System.getProperty("wptCase", "");
    private final boolean smoke = Boolean.getBoolean("wptSmoke");
    private final Path dir = Paths.get("fixtures");
    private final double tolerance = Double.parseDouble(System.getProperty("wptTolerance", "0.25"));
    private final long timeout = Long.parseLong(System.getProperty("wptTimeoutMs", "5000"));
    private final JsonObject source = read(Paths.get("source.json"));
    private final JsonObject manifest = read(dir.resolve("manifest.json"));
    private final List<Fixture> cases = new ArrayList<>();

    private static JsonObject read(Path path) {
        try {
            return JsonParser.parseString(new String(Files.readAllBytes(path), StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (IOException e) {
            throw new IllegalStateException("Cannot read " + path, e);
        }
    }

    static void save(Path path, String content) throws IOException {
        Files.createDirectories(path.getParent());
        Path tmp = Files.createTempFile(path.getParent(), "wpt-", ".tmp");
        Files.write(tmp, (content + "\n").getBytes(StandardCharsets.UTF_8));
        Files.move(tmp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    }

    private void load() throws Exception {
        if (!Double.isFinite(tolerance) || tolerance < 0 || timeout <= 0) throw new IllegalArgumentException("Invalid tolerance or timeout");
        if (!source.equals(manifest.get("source")) || manifest.get("schema").getAsInt() != 2)
            throw new IllegalStateException("Unexpected manifest or source pin");
        Set<String> selected = new HashSet<>();
        if (smoke) {
            byte[] seed = Files.readAllBytes(Paths.get("smoke.json"));
            Collections.addAll(selected, JSON.fromJson(new String(seed, StandardCharsets.UTF_8), String[].class));
        }
        Set<String> seen = new HashSet<>();
        JsonObject inline = read(Paths.get("inline-metrics.json"));
        if (!source.get("revision").equals(inline.get("revision"))) throw new IllegalStateException("Inline metrics revision mismatch");
        JsonObject metrics = inline.getAsJsonObject("metrics");
        for (JsonElement name : source.getAsJsonArray("modules")) {
            String key = name.getAsString();
            if (!module.isEmpty() && !module.equals(key)) continue;
            if (!id.isEmpty() && !id.startsWith("css/" + key + "/")) continue;
            JsonObject meta = manifest.getAsJsonObject("files").getAsJsonObject(key);
            byte[] bytes = Files.readAllBytes(dir.resolve(key + ".json"));
            StringBuilder hash = new StringBuilder();
            for (byte b : MessageDigest.getInstance("SHA-256").digest(bytes)) hash.append(String.format("%02x", b));
            if (!meta.get("sha256").getAsString().equals(hash.toString()))
                throw new IllegalStateException("Fixture digest mismatch in " + key);
            Fixture[] entries = JSON.fromJson(new String(bytes, StandardCharsets.UTF_8), Fixture[].class);
            if (entries.length != meta.get("count").getAsInt()) throw new IllegalStateException("Missing cases in " + key);
            for (Fixture f : entries) {
                if (f.hash == null || !f.hash.matches("[a-f0-9]{64}") || f.type == null || !seen.add(f.id)
                        || !f.id.startsWith("css/" + key + "/") || f.status == PASS || f.status == FAIL)
                    throw new IllegalStateException("Invalid fixture " + f.id);
                if ((!smoke || selected.contains(f.id)) && (id.isEmpty() || id.equals(f.id))) {
                    if (metrics.has(f.hash)) attachMetrics(f, metrics.getAsJsonObject(f.hash));
                    cases.add(f);
                }
            }
        }
        if (smoke && module.isEmpty() && id.isEmpty() && cases.size() != selected.size())
            throw new IllegalStateException("Missing smoke fixtures");
        if (cases.isEmpty()) throw new IllegalArgumentException("No WPT cases selected for " + module + " " + id);
    }

    private static void attachMetrics(Fixture fixture, JsonObject metrics) {
        for (Map.Entry<String, JsonElement> entry : metrics.entrySet()) {
            if ("middle".equals(entry.getKey())) {
                for (JsonElement index : entry.getValue().getAsJsonArray()) fixture.nodes.get(index.getAsInt()).middle = true;
                continue;
            }
            if ("before".equals(entry.getKey())) {
                Map<String, String> style = new LinkedHashMap<>();
                for (Map.Entry<String, JsonElement> property : entry.getValue().getAsJsonObject().entrySet())
                    style.put(property.getKey(), property.getValue().getAsString());
                fixture.nodes.get(0).rootBefore = style;
                continue;
            }
            Fixture.Node node = fixture.nodes.get(Integer.parseInt(entry.getKey()));
            JsonArray values = entry.getValue().getAsJsonArray();
            if (node.text != null || values.size() < 2 || values.size() > 4) throw new IllegalStateException("Invalid line metrics in " + fixture.id);
            Fixture.Text strut = new Fixture.Text();
            // Empty editing hosts have one caret line even when they contain no glyphs.
            boolean caret = values.size() == 4 && values.get(3).getAsBoolean();
            strut.value = caret ? "\n" : "";
            strut.mode = caret ? "pre" : "normal";
            strut.alignment = values.size() >= 3 ? values.get(2).getAsDouble() : 0;
            strut.lineHeight = values.get(0).getAsDouble();
            strut.baseline = values.get(1).getAsDouble();
            node.text = strut;
        }
    }

    private static ExecutorService executor() {
        return Executors.newSingleThreadExecutor(task -> {
            Thread worker = new Thread(task, "wpt-replay");
            worker.setDaemon(true);
            return worker;
        });
    }

    private void run(String task) throws Exception {
        load();
        JsonObject viewport = source.getAsJsonObject("environment").getAsJsonObject("viewport");
        Replay replay = new Replay(viewport.get("width").getAsInt(), viewport.get("height").getAsInt(), tolerance);
        Report report = new Report(manifest, tolerance, smoke, module, id);
        ExecutorService worker = executor();
        boolean selfTest = task.equals("wptSelfTest");
        try {
            for (Fixture fixture : cases) {
                if (fixture.status != null) {
                    report.add(new Replay.Result(fixture));
                    continue;
                }
                Future<Replay.Result> future = worker.submit(() -> replay.run(fixture, Replay.Fault.NONE));
                Replay.Result result;
                try {
                    result = future.get(timeout, TimeUnit.MILLISECONDS);
                } catch (TimeoutException e) {
                    future.cancel(true);
                    worker.shutdownNow();
                    worker = executor();
                    result = new Replay.Result(fixture).error(TIMEOUT, "replay exceeded " + timeout + " ms");
                } catch (ExecutionException e) {
                    result = new Replay.Result(fixture).error(INFRA_ERROR, e.getCause().toString());
                }
                report.add(result);
                if (selfTest && result.status == PASS && result.assertions > 0) {
                    if (selfTest(replay, fixture, result)) return;
                }
            }
        } finally {
            worker.shutdownNow();
        }
        if (selfTest) throw new AssertionError("No positive control detected both faults");
        report.finish(task.equals("wptVerify"));
    }

    private static boolean selfTest(Replay replay, Fixture fixture, Replay.Result good) {
        Replay.Result fault = replay.run(fixture, Replay.Fault.SIZE_AND_OFFSET);
        Replay.Result offset = replay.run(fixture, Replay.Fault.OFFSET);
        if (fault.status != FAIL || fault.geometryPassed >= good.geometryPassed
                || fault.assertionsPassed >= good.assertionsPassed || offset.status != FAIL
                || offset.assertionsPassed != good.assertionsPassed) return false;

        Replay.Result assertionsOnly = replay.run(fixture, Replay.Fault.ASSERTION);
        if (assertionsOnly.status != FAIL || assertionsOnly.geometryPassed != good.geometryPassed
                || assertionsOnly.assertionsPassed >= good.assertionsPassed || !Report.regressed(good, assertionsOnly)
                || !Report.regressed(offset, fault) || Report.regressed(fault, good))
            throw new AssertionError("Regression gate failed");
        Replay.Result lost = new Replay.Result(fixture).error(TIMEOUT, "controlled timeout");
        if (!Report.regressed(fault, lost)) throw new AssertionError("Lost coverage accepted");
        Fixture incomplete = new Fixture();
        if (replay.run(incomplete, Replay.Fault.NONE).status != CONVERSION_FAILED)
            throw new AssertionError("Invalid fixture accepted");
        if (Replay.matches("data-offset-x", 0, 1) || !Replay.matches("data-offset-y", 0, 0.99)
                || Replay.matches("data-expected-padding-left", 0, 0.01))
            throw new AssertionError("Mismatch with upstream tolerance");
        System.out.println("Controlled errors detected in " + fixture.id
                + " via both oracles, each independently and together. Regression gate and invalid fixture checked.");
        return true;
    }

    public static void main(String[] args) throws Exception {
        try {
            new Runner().run(args[0]);
        } catch (Exception e) {
            System.err.println("INFRA_ERROR " + e);
            throw e;
        }
    }
}
