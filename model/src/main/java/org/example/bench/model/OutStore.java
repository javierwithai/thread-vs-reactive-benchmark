package org.example.bench.model;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/** Layout of the out directory: out/&lt;runId&gt;/run.json and out/&lt;runId&gt;/&lt;scenario&gt;/&lt;option&gt;/{rep-N,summary}.json. */
public final class OutStore {

    private static final DateTimeFormatter ID_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss");

    private final Path outDir;

    public OutStore(Path outDir) {
        this.outDir = outDir;
    }

    public Path outDir() { return outDir; }

    public Path runDir(String runId) { return outDir.resolve(runId); }

    public Path runFile(String runId) { return runDir(runId).resolve("run.json"); }

    public Path optionDir(String runId, String scenario, OptionId option) {
        return runDir(runId).resolve(scenario).resolve(option.propertyValue());
    }

    public Path repetitionFile(String runId, String scenario, OptionId option, int repetition) {
        return optionDir(runId, scenario, option).resolve("rep-" + repetition + ".json");
    }

    public Path summaryFile(String runId, String scenario, OptionId option) {
        return optionDir(runId, scenario, option).resolve("summary.json");
    }

    /** Creates a fresh run directory and returns its id (timestamp based, unique). */
    public synchronized String createRun() {
        LocalDateTime now = LocalDateTime.now();
        String id = ID_FORMAT.format(now);
        int n = 1;
        while (Files.exists(runDir(id))) {
            id = ID_FORMAT.format(now) + "-" + (++n);
        }
        try {
            Files.createDirectories(runDir(id));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return id;
    }

    public void writeRun(RunInfo info) {
        Json.write(runFile(info.id()), info);
    }

    public RunInfo readRun(String runId) {
        return Json.read(runFile(runId), RunInfo.class);
    }

    public void writeSummary(String runId, OptionSummary summary) {
        Json.write(summaryFile(runId, summary.scenario(), summary.option()), summary);
    }

    /** Null if that option has no summary (not run, or failed). */
    public OptionSummary readSummary(String runId, String scenario, OptionId option) {
        Path f = summaryFile(runId, scenario, option);
        return Files.exists(f) ? Json.read(f, OptionSummary.class) : null;
    }

    /** Run ids, newest first; directories without a readable run.json are skipped. */
    public List<String> listRunIds() {
        if (!Files.isDirectory(outDir)) return List.of();
        try (Stream<Path> s = Files.list(outDir)) {
            List<String> ids = new ArrayList<>();
            s.filter(Files::isDirectory)
                    .filter(d -> Files.exists(d.resolve("run.json")))
                    .map(d -> d.getFileName().toString())
                    .forEach(ids::add);
            ids.sort(Comparator.reverseOrder());
            return ids;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public void deleteRun(String runId) {
        Path dir = runDir(runId);
        if (!Files.exists(dir.resolve("run.json"))) {
            throw new IllegalArgumentException("Not a run directory: " + dir);
        }
        try (Stream<Path> s = Files.walk(dir)) {
            s.sorted(Comparator.reverseOrder()).forEach(p -> {
                try {
                    Files.delete(p);
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            });
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
