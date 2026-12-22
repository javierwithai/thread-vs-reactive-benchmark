package org.example.bench.ui;

import org.example.bench.model.*;
import org.example.bench.runner.BenchHome;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Headless tests: panels are built, filled with sample results and painted to PNG files under target/. */
class UiTest {

    @BeforeAll
    static void headless() {
        System.setProperty("java.awt.headless", "true");
    }

    private static StepMetrics metrics(double rate, double achieved, double p50, double p99) {
        return new StepMetrics(rate, achieved, achieved, achieved, 1000, 1000, 0, 0, 0, 0, p50, p50 * 1.1, p99, p99 * 1.5,
                p50, 3, 0.5, 80, 120, 40, 60, 3, 25);
    }

    private static OptionSummary summary(OptionId o, String scenario, double p50) {
        List<StepSummary> steps = new ArrayList<>();
        for (int rate : new int[]{100, 200}) {
            StepMetrics m = metrics(rate, rate, p50, p50 + 10);
            steps.add(new StepSummary(rate, 30, true, m, List.of(m, m)));
        }
        return new OptionSummary(o, scenario, 2, 2, 200, steps, o == OptionId.REACTOR_VIRTUAL ? List.of("repetition 2: example problem") : List.of());
    }

    private OutStore sample(Path dir) {
        OutStore store = new OutStore(dir.resolve("out"));
        RunConfig cfg = RunConfig.of("demo", 2, 10, ScenarioConfig.sweep("sweep-1s", 100, 200, 100, 30, 1000));
        String id = store.createRun();
        store.writeRun(new RunInfo(id, RunInfo.Status.COMPLETE, "2026-12-01T20:00:00Z", "2026-12-01T20:30:00Z", cfg,
                Environment.detect(1000), List.of(new CalibrationResult(200, 1000, 200, 1010, 3, 0, true, "mock and generator sustain 200 req/s")), List.of()));
        double p50 = 1005;
        for (OptionId o : OptionId.values()) store.writeSummary(id, summary(o, "sweep-1s", p50++));
        return store;
    }

    private static void paint(java.awt.Component c, int w, int h, File file) throws Exception {
        c.setSize(w, h);
        c.doLayout();
        layoutAll(c);
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        java.awt.Graphics2D g = img.createGraphics();
        c.printAll(g);
        g.dispose();
        file.getParentFile().mkdirs();
        ImageIO.write(img, "png", file);
    }

    private static void layoutAll(java.awt.Component c) {
        if (c instanceof java.awt.Container k) {
            k.doLayout();
            for (java.awt.Component child : k.getComponents()) layoutAll(child);
        }
    }

    @Test
    void resultsPanelShowsRunConfigurationAndMetrics(@TempDir Path dir) throws Exception {
        ResultsPanel panel = new ResultsPanel(sample(dir), () -> { });
        assertEquals(1, panel.runCount());
        panel.selectRun(0);
        assertTrue(panel.configText().contains("sweep-1s"));
        assertTrue(panel.configText().contains("Environment"));
        MetricsTableModel m = panel.metrics();
        assertEquals(OptionId.values().length + 1, m.getColumnCount());
        assertEquals("Metric", m.getColumnName(0));
        assertEquals("Throughput", m.getValueAt(0, 0));
        assertTrue(m.isGroup(0));
        assertEquals("", m.getValueAt(0, 1));
        int p50 = 0;
        while (!"Latency p50 (ms)".equals(m.getValueAt(p50, 0))) p50++;
        assertEquals(1, m.level(p50));
        assertEquals("1005.0", m.getValueAt(p50, 1));
        assertTrue(m.isBest(p50, 1), "lowest p50 is best");
        assertFalse(m.isBest(p50, 2));
        assertTrue(panel.problemsText().contains("example problem"));
        paint(panel, 1200, 800, new File("target/ui-results.png"));
    }

    @Test
    void performPanelRoundTripsTheConfiguration(@TempDir Path dir) throws Exception {
        PerformPanel panel = new PerformPanel(new BenchHome(dir), () -> { }, () -> { });
        RunConfig cfg = RunConfig.of("x", 5, 7, ScenarioConfig.staticLoad("a", 10, 5, 100), ScenarioConfig.sweep("b", 10, 30, 10, 5, 100));
        panel.setConfig(cfg);
        RunConfig built = panel.buildConfig();
        assertEquals(5, built.repetitions());
        assertEquals(7, built.warmupSeconds());
        assertEquals(cfg.scenarios(), built.scenarios());
        assertEquals(List.of(), built.validate());
        paint(panel, 1000, 700, new File("target/ui-perform.png"));
    }

    @Test
    void scenarioTableEditsReplaceValues() {
        ScenarioTableModel m = new ScenarioTableModel();
        m.add(ScenarioConfig.staticLoad("a", 10, 5, 100));
        m.setValueAt("250", 0, 2);
        m.setValueAt("SWEEP", 0, 1);
        m.setValueAt("oops", 0, 3); // ignored
        assertEquals(250, m.scenarios().get(0).rate());
        assertEquals(ScenarioConfig.Type.SWEEP, m.scenarios().get(0).type());
        assertEquals(5, m.scenarios().get(0).durationSeconds());
    }

    @Test
    void startPanelBuilds() throws Exception {
        paint(new StartPanel(() -> { }, () -> { }), 600, 400, new File("target/ui-start.png"));
    }
}
