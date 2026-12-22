package org.example.bench.ui;

import org.example.bench.model.OptionId;
import org.example.bench.model.OutStore;
import org.example.bench.model.RunConfig;
import org.example.bench.model.RunInfo;
import org.example.bench.model.ScenarioConfig;
import org.example.bench.runner.BenchHome;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import javax.swing.SwingUtilities;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Starts a real (tiny) run from the "Perform tests" panel in a child process. Opt-in: -Dbench.e2e=true. */
@EnabledIfSystemProperty(named = "bench.e2e", matches = "true")
class RunFromUiTest {

    @Test
    void performPanelStartsARunInAChildProcess() throws Exception {
        System.setProperty("java.awt.headless", "true");
        BenchHome home = BenchHome.locate();
        OutStore store = new OutStore(home.out());
        int before = store.listRunIds().size();
        PerformPanel[] panel = new PerformPanel[1];
        SwingUtilities.invokeAndWait(() -> {
            panel[0] = new PerformPanel(home, () -> { }, () -> { });
            RunConfig cfg = new RunConfig("ui-e2e", List.of(OptionId.IMPERATIVE_VIRTUAL), 1, 1, 42, 0, 2, 0, 0, 0, null, null,
                    List.of(ScenarioConfig.staticLoad("tiny", 20, 3, 100)));
            panel[0].setConfig(cfg);
            panel[0].start();
        });
        assertTrue(panel[0].isRunning(), panel[0].statusText());
        panel[0].currentProcess().waitFor(180, java.util.concurrent.TimeUnit.SECONDS);
        SwingUtilities.invokeAndWait(() -> { });
        Thread.sleep(500);
        List<String> ids = store.listRunIds();
        assertEquals(before + 1, ids.size(), panel[0].statusText());
        RunInfo info = store.readRun(ids.get(0));
        assertEquals(RunInfo.Status.COMPLETE, info.status(), info.problems().toString());
        assertNotNull(store.readSummary(info.id(), "tiny", OptionId.IMPERATIVE_VIRTUAL));
        assertTrue(panel[0].statusText().contains("finished"), panel[0].statusText());
        store.deleteRun(info.id());
    }
}
