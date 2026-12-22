package org.example.bench.ui;

import org.example.bench.model.Json;
import org.example.bench.model.OptionId;
import org.example.bench.model.Plan;
import org.example.bench.model.PlanBuilder;
import org.example.bench.model.Progress;
import org.example.bench.model.RunConfig;
import org.example.bench.model.ScenarioConfig;
import org.example.bench.model.ServerConfig;
import org.example.bench.runner.BenchHome;
import org.example.bench.runner.Preflight;

import javax.swing.*;
import java.awt.*;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * "Perform tests": configure a run and start it. The run executes in a separate JVM so that this UI cannot disturb
 * the measurements; while it runs the bottom area is refreshed every 20 s from progress.json (static text and a table,
 * no animation).
 */
final class PerformPanel extends JPanel {

    private final BenchHome home;
    private final Runnable onFinished;

    private final JTextField name = new JTextField("run", 16);
    private final JSpinner repetitions = new JSpinner(new SpinnerNumberModel(3, 1, 100, 1));
    private final JSpinner warmup = new JSpinner(new SpinnerNumberModel(30, 0, 3600, 5));
    private final Map<OptionId, JCheckBox> options = new EnumMap<>(OptionId.class);
    private final JSpinner maxThreads = new JSpinner(new SpinnerNumberModel(200, 1, 100_000, 10));
    private final JSpinner clientConnections = new JSpinner(new SpinnerNumberModel(10_000, 1, 1_000_000, 500));
    private final JSpinner timeoutMs = new JSpinner(new SpinnerNumberModel(30_000, 100, 600_000, 1000));
    private final JSpinner connectTimeoutMs = new JSpinner(new SpinnerNumberModel(1_000, 1, 600_000, 500));
    private final JTextField heap = new JTextField("1g", 6);
    private final JTextField mockHeap = new JTextField("1g", 6);
    private final JTextField runnerHeap = new JTextField("2g", 6);
    private final ScenarioTableModel scenarios = new ScenarioTableModel();
    private final JTable scenarioTable = new JTable(scenarios);
    private final JTextField monitorPort = new JTextField("", 6);
    private final JButton run = new JButton("Run tests");
    private final JButton createPlan = new JButton("Create plan");
    private final JButton cancel = new JButton("Cancel run");
    private final JButton load = new JButton("Load config...");
    private final JButton save = new JButton("Save config...");
    private final JButton back = new JButton("< Back");
    private final JLabel status = new JLabel(" ");
    private final ProgressView progressView = new ProgressView();
    /** Refresh period of the progress panel; deliberately slow so the UI stays out of the way of the measurement. */
    private static final int REFRESH_MS = 20_000;
    private final Timer refreshTimer = new Timer(REFRESH_MS, e -> refreshProgress(false));
    private Path progressFile;
    private long progressSeenModified = -1;
    private final List<JComponent> formControls = new ArrayList<>();

    private RunConfig base = RunConfig.of("run", 3, 30);
    private volatile Process process;
    private volatile boolean cancelRequested;

    PerformPanel(BenchHome home, Runnable back, Runnable onFinished) {
        super(new BorderLayout(8, 8));
        this.home = home;
        this.onFinished = onFinished;
        setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
        this.back.addActionListener(e -> back.run());

        JPanel top = new JPanel(new FlowLayout(FlowLayout.LEFT));
        top.add(this.back);
        top.add(load);
        top.add(save);
        add(top, BorderLayout.NORTH);

        JPanel form = new JPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(3, 4, 3, 4);
        c.anchor = GridBagConstraints.WEST;
        int row = 0;
        row = addRow(form, c, row, "Name", name, "name");
        row = addRow(form, c, row, "Repetitions", repetitions, "repetitions");
        row = addRow(form, c, row, "Warm-up (s)", warmup, "warmup");
        JPanel opts = new JPanel(new GridLayout(0, 2));
        for (OptionId o : OptionId.values()) {
            JCheckBox box = new JCheckBox(o.label(), true);
            options.put(o, box);
            opts.add(box);
            formControls.add(box);
        }
        row = addRow(form, c, row, "Options", opts, "options");
        row = addRow(form, c, row, "Max threads (Tomcat / executor)", maxThreads, "maxThreads");
        row = addRow(form, c, row, "Reactor client max connections", clientConnections, "clientConnections");
        row = addRow(form, c, row, "Request timeout (ms)", timeoutMs, "timeout");
        row = addRow(form, c, row, "Connect timeout (ms)", connectTimeoutMs, "connectTimeout");
        row = addRow(form, c, row, "Server heap (e.g. 1g)", heap, "heap");
        row = addRow(form, c, row, "Mock heap (e.g. 1g)", mockHeap, "mockHeap");
        row = addRow(form, c, row, "Runner heap (load generator, e.g. 2g)", runnerHeap, "runnerHeap");
        row = addRow(form, c, row, "Monitor port (empty = off)", monitorPort, "monitor");
        monitorPort.setToolTipText("Port of a monitor server you started with ./run-monitor.sh; the generator then sends to it instead of the server. Makes this a verification run.");
        formControls.addAll(List.of(name, repetitions, warmup, maxThreads, clientConnections, timeoutMs, connectTimeoutMs, heap, mockHeap, runnerHeap, monitorPort));

        JButton addStatic = new JButton("Add static");
        addStatic.addActionListener(e -> scenarios.add(ScenarioConfig.staticLoad("static-" + (scenarios.getRowCount() + 1), 200, 60, 1000)));
        JButton addSweep = new JButton("Add sweep");
        addSweep.addActionListener(e -> scenarios.add(ScenarioConfig.sweep("sweep-" + (scenarios.getRowCount() + 1), 100, 500, 100, 30, 1000)));
        JButton remove = new JButton("Remove selected");
        remove.addActionListener(e -> {
            if (scenarioTable.isEditing()) scenarioTable.getCellEditor().stopCellEditing();
            scenarios.remove(scenarioTable.getSelectedRow());
        });
        scenarioTable.setRowHeight(22);
        scenarioTable.setTableHeader(new javax.swing.table.JTableHeader(scenarioTable.getColumnModel()) {
            @Override
            public String getToolTipText(java.awt.event.MouseEvent e) {
                int col = columnAtPoint(e.getPoint());
                return col >= 0 && col < Help.SCENARIO_COLUMN_TIPS.length ? Help.SCENARIO_COLUMN_TIPS[col] : null;
            }
        });
        scenarioTable.getColumnModel().getColumn(1).setCellEditor(
                new DefaultCellEditor(new JComboBox<>(new String[]{"STATIC", "SWEEP"})));
        scenarioTable.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);
        JPanel scen = new JPanel(new BorderLayout());
        scen.setBorder(BorderFactory.createTitledBorder("Scenarios (static: rate/duration; sweep: start/end/step/step duration)"));
        JScrollPane scenScroll = new JScrollPane(scenarioTable);
        scenScroll.setColumnHeaderView(scenarioTable.getTableHeader());
        scenScroll.setPreferredSize(new Dimension(700, 130));
        scen.add(scenScroll, BorderLayout.CENTER);
        JPanel scenButtons = new JPanel(new FlowLayout(FlowLayout.LEFT));
        scenButtons.add(addStatic);
        scenButtons.add(addSweep);
        scenButtons.add(remove);
        scenButtons.add(Help.button("scenarios"));
        scen.add(scenButtons, BorderLayout.SOUTH);
        formControls.addAll(List.of(addStatic, addSweep, remove, scenarioTable));

        JPanel center = new JPanel(new BorderLayout());
        center.add(form, BorderLayout.NORTH);
        center.add(scen, BorderLayout.CENTER);
        add(new JScrollPane(center), BorderLayout.CENTER);

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT));
        buttons.add(run);
        buttons.add(cancel);
        buttons.add(createPlan);
        buttons.add(status);
        JPanel bottom = new JPanel(new BorderLayout());
        bottom.add(buttons, BorderLayout.NORTH);
        bottom.add(progressView, BorderLayout.CENTER);
        add(bottom, BorderLayout.SOUTH);
        refreshTimer.setInitialDelay(5_000);

        cancel.setEnabled(false);
        run.setToolTipText("Runs the plan: calibration, then every row x repetition x option in a fresh JVM.");
        createPlan.setToolTipText("Shows the phases and the total time and checks the setup. Starts nothing.");
        run.addActionListener(e -> start());
        createPlan.addActionListener(e -> createPlan());
        cancel.addActionListener(e -> cancelRun());
        load.addActionListener(e -> loadPreset());
        save.addActionListener(e -> savePreset());
        formControls.addAll(List.of(load));

        setConfig(RunConfig.of("run", 3, 30,
                ScenarioConfig.staticLoad("static-200rps-1s", 200, 90, 1000)));
    }

    private static int addRow(JPanel form, GridBagConstraints c, int row, String label, JComponent field, String helpKey) {
        c.gridy = row;
        c.gridx = 0;
        form.add(new JLabel(label), c);
        c.gridx = 1;
        form.add(field, c);
        c.gridx = 2;
        form.add(Help.button(helpKey), c);
        return row + 1;
    }

    // ------------------------------------------------------------ config <-> form

    void setConfig(RunConfig cfg) {
        base = cfg;
        name.setText(cfg.name());
        repetitions.setValue(cfg.repetitions());
        warmup.setValue(cfg.warmupSeconds());
        for (var e : options.entrySet()) e.getValue().setSelected(cfg.options().contains(e.getKey()));
        ServerConfig s = cfg.server();
        maxThreads.setValue(s.maxThreads());
        clientConnections.setValue(s.clientMaxConnections());
        timeoutMs.setValue(s.requestTimeoutMs());
        connectTimeoutMs.setValue(s.connectTimeoutMs());
        heap.setText(s.heap());
        monitorPort.setText(cfg.monitorEnabled() ? String.valueOf(cfg.monitorPort()) : "");
        mockHeap.setText(s.mockHeap());
        runnerHeap.setText(s.runnerHeap());
        scenarios.setScenarios(cfg.scenarios());
    }

    /** Builds the configuration from the form; fields not shown in the form keep the loaded values. */
    RunConfig buildConfig() {
        if (scenarioTable.isEditing()) scenarioTable.getCellEditor().stopCellEditing();
        List<OptionId> selected = new ArrayList<>();
        for (var e : options.entrySet()) if (e.getValue().isSelected()) selected.add(e.getKey());
        ServerConfig old = base.server();
        ServerConfig server = new ServerConfig((Integer) maxThreads.getValue(), (Integer) clientConnections.getValue(),
                (Integer) timeoutMs.getValue(), old.tomcatMaxConnections(), old.tomcatAcceptCount(), heap.getText().trim(), mockHeap.getText().trim(), runnerHeap.getText().trim(), (Integer) connectTimeoutMs.getValue(), old.jvmArgs());
        return new RunConfig(name.getText().trim(), selected, (Integer) repetitions.getValue(), (Integer) warmup.getValue(),
                base.seed(), base.generatorThreads(), base.calibrationSeconds(), base.maxScheduleLagMs(), base.basePort(), monitorPortValue(),
                server, base.sustainable(), scenarios.scenarios(), base.calibrationWarmupSeconds(),
                base.settleMaxSeconds());
    }

    /** 0 when the field is empty (monitor off); throws IllegalArgumentException for text that is not a port. */
    private int monitorPortValue() {
        String t = monitorPort.getText().trim();
        if (t.isEmpty()) return 0;
        try {
            int p = Integer.parseInt(t);
            if (p < 1 || p > 65535) throw new NumberFormatException();
            return p;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Monitor port must be empty or a number between 1 and 65535: " + t);
        }
    }

    private void loadPreset() {
        JFileChooser chooser = new JFileChooser(presetDir().toFile());
        if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            try {
                setConfig(Json.readConfig(chooser.getSelectedFile().toPath()));
                status.setText("Loaded " + chooser.getSelectedFile().getName());
            } catch (RuntimeException e) {
                JOptionPane.showMessageDialog(this, e.getMessage(), "Cannot load configuration", JOptionPane.ERROR_MESSAGE);
            }
        }
    }

    private void savePreset() {
        RunConfig cfg = buildConfig();
        JFileChooser chooser = new JFileChooser(presetDir().toFile());
        chooser.setSelectedFile(new java.io.File(presetDir().toFile(), cfg.name() + ".json"));
        if (chooser.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) {
            Json.write(chooser.getSelectedFile().toPath(), cfg);
            status.setText("Saved " + chooser.getSelectedFile().getName());
        }
    }

    private Path presetDir() {
        try {
            Files.createDirectories(home.configs());
        } catch (IOException ignored) {
            // the chooser falls back to the current directory
        }
        return home.configs();
    }

    // ------------------------------------------------------------ running

    boolean isRunning() {
        Process p = process;
        return p != null && p.isAlive();
    }

    String statusText() { return status.getText(); }

    void start() {
        RunConfig cfg;
        try {
            cfg = buildConfig();
        } catch (RuntimeException e) {
            JOptionPane.showMessageDialog(this, e.getMessage(), "Invalid configuration", JOptionPane.ERROR_MESSAGE);
            return;
        }
        List<String> errors = new ArrayList<>(cfg.validate());
        if (selectedCount() == 0) { // RunConfig would silently fall back to all options
            errors.add("select at least one option");
        }
        if (!errors.isEmpty()) {
            JOptionPane.showMessageDialog(this, String.join("\n", errors), "Invalid configuration", JOptionPane.ERROR_MESSAGE);
            return;
        }
        try {
            Path uiDir = home.out().resolve(".ui");
            Files.createDirectories(uiDir);
            Path cfgFile = uiDir.resolve("last-config.json");
            Path log = uiDir.resolve("runner.log");
            progressFile = uiDir.resolve("progress.json");
            Files.deleteIfExists(progressFile);
            progressSeenModified = -1;
            Json.write(cfgFile, cfg);
            List<String> cmd = List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                    "-Xmx" + cfg.server().runnerHeap(), "--enable-native-access=ALL-UNNAMED", "-cp", System.getProperty("java.class.path"),
                    "org.example.bench.runner.RunnerMain", cfgFile.toString(),
                    "--home", home.root().toString(), "--out", home.out().toString(), "--progress", progressFile.toString());
            cancelRequested = false;
            Process p = new ProcessBuilder(cmd).redirectErrorStream(true).redirectOutput(log.toFile()).start();
            process = p;
            setRunning(true);
            progressView.showPlan(PlanBuilder.build(cfg));
            refreshTimer.restart();
            status.setText("Running... please do not use this computer until it finishes (log: " + log + ")");
            p.onExit().thenAccept(done -> SwingUtilities.invokeLater(() -> finished(done, log)));
        } catch (IOException | RuntimeException e) {
            JOptionPane.showMessageDialog(this, e.toString(), "Cannot start the run", JOptionPane.ERROR_MESSAGE);
        }
    }

    /** Reads progress.json when it changed. Skipped while the window is minimized unless {@code force}. */
    private void refreshProgress(boolean force) {
        Window w = SwingUtilities.getWindowAncestor(this);
        if (!force && w instanceof Frame f && (f.getExtendedState() & Frame.ICONIFIED) != 0) return;
        Path file = progressFile;
        if (file == null) return;
        try {
            if (!Files.exists(file)) return;
            long modified = Files.getLastModifiedTime(file).toMillis();
            if (!force && modified == progressSeenModified) {
                progressView.update(Json.read(file, Progress.class), System.currentTimeMillis());
                return;
            }
            progressSeenModified = modified;
            progressView.update(Json.read(file, Progress.class), System.currentTimeMillis());
        } catch (IOException | RuntimeException ignored) {
            // the file may be replaced while we read it; the next refresh picks it up
        }
    }

    /** Builds the plan for the current form values and shows it. Starts nothing and writes nothing under out/. */
    private void createPlan() {
        RunConfig cfg;
        try {
            cfg = buildConfig();
        } catch (RuntimeException e) {
            JOptionPane.showMessageDialog(this, e.getMessage(), "Invalid configuration", JOptionPane.ERROR_MESSAGE);
            return;
        }
        createPlan.setEnabled(false);
        status.setText("Creating plan...");
        final int selected = selectedCount();
        new SwingWorker<Plan, Void>() {
            @Override
            protected Plan doInBackground() {
                Plan plan = PlanBuilder.build(cfg);
                Preflight.Result pre = Preflight.check(cfg);
                List<String> errors = new ArrayList<>(pre.errors());
                if (selected == 0) errors.add("select at least one option");
                return plan.withChecks(errors, pre.warnings());
            }

            @Override
            protected void done() {
                try {
                    Plan plan = get();
                    progressView.showPlan(plan);
                    status.setText(plan.wouldStart() ? "Plan created (nothing was started)." : "Plan created: the run would not start, see the notes below.");
                } catch (Exception e) {
                    status.setText("Cannot create the plan: " + e);
                } finally {
                    createPlan.setEnabled(!isRunning());
                }
            }
        }.execute();
    }

    private int selectedCount() {
        return (int) options.values().stream().filter(AbstractButton::isSelected).count();
    }

    private void cancelRun() {
        Process p = process;
        if (p == null || !p.isAlive()) return;
        cancelRequested = true;
        status.setText("Cancelling...");
        cancel.setEnabled(false);
        stopProcess(p);
    }

    /** Asks the runner to stop (it kills its servers on SIGTERM) and force-kills it if it does not. */
    void stopProcess(Process p) {
        Thread t = new Thread(() -> {
            p.destroy();
            try {
                if (!p.waitFor(30, java.util.concurrent.TimeUnit.SECONDS)) {
                    p.descendants().forEach(ProcessHandle::destroyForcibly);
                    p.destroyForcibly();
                }
            } catch (InterruptedException e) {
                p.destroyForcibly();
            }
        }, "cancel-run");
        t.setDaemon(false);
        t.start();
    }

    Process currentProcess() { return process; }

    private void finished(Process done, Path log) {
        String runId = null;
        String result = null;
        try {
            for (String line : Files.readAllLines(log)) {
                if (line.startsWith("RUN_ID=")) runId = line.substring(7);
                if (line.startsWith("STATUS=")) result = line.substring(7);
            }
        } catch (IOException ignored) {
            // no log: report the exit code only
        }
        if (cancelRequested) {
            status.setText("Run cancelled" + (runId != null ? " (" + runId + ")" : "") + ". Partial output may be in out/.");
        } else if (result != null) {
            status.setText("Run " + runId + " finished: " + result + ". Open 'See results' to view it.");
        } else {
            String why = org.example.bench.runner.RunRecovery.recordCrash(new org.example.bench.model.OutStore(home.out()), log,
                    progressFile, done.exitValue());
            status.setText("<html>Run crashed (exit code " + done.exitValue() + "). It is marked CRASHED in 'See results' with the cause"
                    + " and how to fix it. Cause: " + escape(why.length() > 400 ? why.substring(0, 400) + "..." : why) + "</html>");
        }
        refreshTimer.stop();
        refreshProgress(true);
        setRunning(false);
        onFinished.run();
    }

    private static String escape(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private void setRunning(boolean running) {
        run.setEnabled(!running);
        createPlan.setEnabled(!running);
        cancel.setEnabled(running);
        back.setEnabled(true);
        for (JComponent c : formControls) c.setEnabled(!running);
    }
}
