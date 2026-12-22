package org.example.bench.ui;

import org.example.bench.model.*;
import org.example.bench.runner.BenchHome;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.swing.*;
import java.awt.*;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** Headless checks of the plan preview and the progress view; nothing is started. */
class ProgressPanelTest {

    @BeforeAll
    static void headless() {
        System.setProperty("java.awt.headless", "true");
    }

    @Test
    void createPlanShowsThePlanWithoutCreatingARun(@TempDir Path dir) throws Exception {
        BenchHome home = new BenchHome(dir);
        PerformPanel[] panel = new PerformPanel[1];
        SwingUtilities.invokeAndWait(() -> {
            panel[0] = new PerformPanel(home, () -> { }, () -> { });
            panel[0].setConfig(new RunConfig("p", List.of(OptionId.IMPERATIVE_VIRTUAL), 2, 5, 42, 0, 0, 0, 40_000, 0, null, null,
                    List.of(ScenarioConfig.staticLoad("s", 50, 10, 200))));
            findButton(panel[0], "Create plan").doClick();
        });
        for (int i = 0; i < 100 && !panel[0].statusText().startsWith("Plan created"); i++) TimeUnit.MILLISECONDS.sleep(100);
        assertTrue(panel[0].statusText().startsWith("Plan created"), panel[0].statusText());
        assertFalse(java.nio.file.Files.exists(dir.resolve("out")), "creating a plan must not create out/");
        assertFalse(panel[0].isRunning());
    }

    @Test
    void progressViewRendersPhaseStatesAndEstimates() throws Exception {
        RunConfig cfg = RunConfig.of("p", 1, 5, ScenarioConfig.staticLoad("s", 50, 10, 200));
        Plan plan = PlanBuilder.build(cfg);
        SwingUtilities.invokeAndWait(() -> {
            ProgressView view = new ProgressView();
            view.showPlan(plan);
            long now = System.currentTimeMillis();
            List<Progress.PhaseState> states = new java.util.ArrayList<>();
            int i = 0;
            for (PlanPhase p : plan.phases()) {
                Progress.State st = i == 0 ? Progress.State.FINISHED : i == 1 ? Progress.State.IN_PROGRESS : Progress.State.NOT_STARTED;
                states.add(new Progress.PhaseState(p.id(), p.label(), st, p.plannedSeconds(), i == 1 ? "calibrating" : null, 10,
                        now - 4000, now - 4000, i == 0 ? 2 : 0, null));
                i++;
            }
            view.update(new Progress("r", "now", now - 6000, false, false, states), now);
            view.setSize(800, 300);
            view.doLayout();
            assertNotNull(view.getComponentCount());
        });
        assertEquals("1:05", ProgressView.clock(65));
        assertEquals("1:01:01", ProgressView.clock(3661));
    }

    @Test
    void resultsScreenShowsMonitorRowsOnlyForMonitorRuns(@TempDir Path dir) throws Exception {
        OutStore store = new OutStore(dir.resolve("out"));
        for (boolean withMonitor : new boolean[]{true, false}) {
            RunConfig cfg = new RunConfig(withMonitor ? "mon" : "plain", List.of(OptionId.IMPERATIVE_VIRTUAL), 1, 1, 42, 0, 2, 0, 0,
                    withMonitor ? 19100 : 0, null, null, List.of(ScenarioConfig.staticLoad("s", 20, 4, 100)));
            String id = store.createRun();
            store.writeRun(new RunInfo(id, RunInfo.Status.COMPLETE, "2026-12-01T20:00:00Z", "2026-12-01T20:30:00Z", cfg,
                    Environment.detect(1000), List.of(), List.of()));
            StepMetrics m = new StepMetrics(20, 20, 20, 20, 80, 80, 0, 0, 0, 0, 100, 110, 120, 130, 105, 3, 0.5, 80, 120, 40, 60, 3, 25);
            store.writeSummary(id, new OptionSummary(OptionId.IMPERATIVE_VIRTUAL, "s", 1, 1, 20,
                    List.of(new StepSummary(20, 4, true, m, List.of(m))), List.of()));
            Json.write(store.repetitionFile(id, "s", OptionId.IMPERATIVE_VIRTUAL, 1),
                    new RepetitionResult(1, true, List.of(), 100, 100, 100, 30, List.of(), 1024, 100, 20.0, 21));
        }
        ResultsPanel[] panel = new ResultsPanel[1];
        SwingUtilities.invokeAndWait(() -> panel[0] = new ResultsPanel(store, () -> { }));
        for (int row = 0; row < panel[0].runCount(); row++) {
            int r = row;
            boolean[] hasMonitor = new boolean[1];
            String[] label = new String[1];
            SwingUtilities.invokeAndWait(() -> {
                panel[0].selectRun(r);
                MetricsTableModel mm = panel[0].metrics();
                for (int i = 0; i < mm.getRowCount(); i++) {
                    String text = String.valueOf(mm.getValueAt(i, 0));
                    if (text.startsWith("Monitor: requests counted")) {
                        hasMonitor[0] = true;
                        assertEquals("100", mm.getValueAt(i, 1));
                    }
                    if (text.startsWith("Monitor: throughput average")) assertEquals("20.0", mm.getValueAt(i, 1));
                }
                label[0] = panel[0].configText();
            });
            assertEquals(label[0].contains("VERIFICATION RUN"), hasMonitor[0], "rows and the verification note must go together");
        }
    }

    @Test
    void everyInputAndTheScenarioTableHaveAHelpButton(@TempDir Path dir) throws Exception {
        PerformPanel[] panel = new PerformPanel[1];
        SwingUtilities.invokeAndWait(() -> panel[0] = new PerformPanel(new BenchHome(dir), () -> { }, () -> { }));
        java.util.List<String> tips = new java.util.ArrayList<>();
        collectHelp(panel[0], tips);
        for (String key : Help.TOPICS.keySet()) {
            String title = Help.TOPICS.get(key).title();
            assertTrue(tips.contains("Help: " + title), "missing help button for " + key + " in " + tips);
        }
        assertEquals(Help.TOPICS.size(), tips.size());
        assertTrue(Help.TOPICS.get("scenarios").text().contains("SEVERAL ROWS WITH DIFFERENT OPTIONS"));
        assertEquals(9, Help.SCENARIO_COLUMN_TIPS.length);
    }

    private static void collectHelp(Container c, java.util.List<String> out) {
        for (Component comp : c.getComponents()) {
            if (comp instanceof JButton b && "?".equals(b.getText())) out.add(b.getToolTipText());
            if (comp instanceof Container inner) collectHelp(inner, out);
        }
    }

    private static JButton findButton(Container c, String text) {
        for (Component comp : c.getComponents()) {
            if (comp instanceof JButton b && text.equals(b.getText())) return b;
            if (comp instanceof Container inner) {
                JButton found = findButton(inner, text);
                if (found != null) return found;
            }
        }
        return null;
    }
}
