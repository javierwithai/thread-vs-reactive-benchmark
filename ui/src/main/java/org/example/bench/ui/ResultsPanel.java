package org.example.bench.ui;

import org.example.bench.model.MetricRows;
import org.example.bench.model.OptionId;
import org.example.bench.model.OptionSummary;
import org.example.bench.model.RepetitionResult;
import org.example.bench.model.OutStore;
import org.example.bench.model.RunInfo;
import org.example.bench.model.ScenarioConfig;

import javax.swing.*;
import javax.swing.table.DefaultTableCellRenderer;
import java.awt.*;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/** "See results": list of runs on the left, the selected run's configuration and metrics on the right. */
final class ResultsPanel extends JPanel {

    private final OutStore store;
    private final DefaultListModelTable runs = new DefaultListModelTable();
    private final JTable runTable = new JTable(runs);
    private final JTextArea config = new JTextArea();
    private final JComboBox<String> scenarioBox = new JComboBox<>();
    private final JComboBox<String> stepBox = new JComboBox<>();
    private final JComboBox<String> viewBox = new JComboBox<>();
    private final MetricsTableModel metricsModel = new MetricsTableModel();
    private final JTable metricsTable = new JTable(metricsModel);
    private final JTextArea problems = new JTextArea();

    private RunInfo current;
    private Map<OptionId, OptionSummary> summaries = new EnumMap<>(OptionId.class);
    private Map<OptionId, List<RepetitionResult>> repetitionResults = new EnumMap<>(OptionId.class);
    private boolean updating;

    ResultsPanel(OutStore store, Runnable back) {
        super(new BorderLayout(8, 8));
        this.store = store;
        setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));

        JButton backButton = new JButton("< Back");
        backButton.addActionListener(e -> back.run());
        JButton refresh = new JButton("Refresh");
        refresh.addActionListener(e -> reload());
        JButton delete = new JButton("Delete run");
        delete.addActionListener(e -> deleteSelected());
        JPanel top = new JPanel(new FlowLayout(FlowLayout.LEFT));
        top.add(backButton);
        top.add(refresh);
        top.add(delete);
        add(top, BorderLayout.NORTH);

        runTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        runTable.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) showSelectedRun();
        });
        JScrollPane left = new JScrollPane(runTable);
        left.setColumnHeaderView(runTable.getTableHeader());
        left.setPreferredSize(new Dimension(280, 400));

        config.setEditable(false);
        config.setLineWrap(true);
        config.setWrapStyleWord(true);
        config.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        problems.setEditable(false);
        problems.setLineWrap(true);
        problems.setWrapStyleWord(true);
        problems.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        metricsTable.setDefaultRenderer(Object.class, new BestRenderer());
        metricsTable.setRowHeight(22);
        metricsTable.getTableHeader().setPreferredSize(new Dimension(100, 42));

        scenarioBox.addActionListener(e -> { if (!updating) loadScenario(); });
        stepBox.addActionListener(e -> { if (!updating) refreshTable(); });
        viewBox.addActionListener(e -> { if (!updating) refreshTable(); });
        JPanel selectors = new JPanel(new FlowLayout(FlowLayout.LEFT));
        selectors.add(new JLabel("Scenario:"));
        selectors.add(scenarioBox);
        selectors.add(new JLabel("Step:"));
        selectors.add(stepBox);
        selectors.add(new JLabel("Values:"));
        selectors.add(viewBox);

        JPanel metrics = new JPanel(new BorderLayout());
        metrics.add(selectors, BorderLayout.NORTH);
        JScrollPane metricsScroll = new JScrollPane(metricsTable);
        metricsScroll.setColumnHeaderView(metricsTable.getTableHeader());
        metrics.add(metricsScroll, BorderLayout.CENTER);

        JSplitPane lower = new JSplitPane(JSplitPane.VERTICAL_SPLIT, metrics, titled(new JScrollPane(problems), "Problems"));
        lower.setResizeWeight(0.8);
        JSplitPane right = new JSplitPane(JSplitPane.VERTICAL_SPLIT, titled(new JScrollPane(config), "Configuration"), lower);
        right.setResizeWeight(0.3);
        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, titled(left, "Test instances"), right);
        split.setResizeWeight(0.0);
        split.setDividerLocation(300);
        right.setDividerLocation(170);
        lower.setDividerLocation(420);
        add(split, BorderLayout.CENTER);
        reload();
    }

    private static JComponent titled(JComponent c, String title) {
        c.setBorder(BorderFactory.createTitledBorder(title));
        return c;
    }

    /** Reloads the list of runs from disk, keeping the selection when possible. */
    void reload() {
        String selected = current == null ? null : current.id();
        try {
            // a run that still says RUNNING although no runner exists was killed by a crash (e.g. out of memory)
            org.example.bench.runner.RunRecovery.repairStale(store, store.outDir().resolve(".ui").resolve("runner.log"),
                    store.outDir().resolve(".ui").resolve("progress.json"));
        } catch (RuntimeException ignored) {
            // recovery is best effort
        }
        List<RunInfo> loaded = new ArrayList<>();
        for (String id : store.listRunIds()) {
            try {
                loaded.add(store.readRun(id));
            } catch (RuntimeException ignored) {
                // unreadable run.json (e.g. being written): skip it
            }
        }
        runs.set(loaded);
        int idx = -1;
        for (int i = 0; i < loaded.size(); i++) if (loaded.get(i).id().equals(selected)) idx = i;
        if (idx >= 0) {
            runTable.setRowSelectionInterval(idx, idx);
        } else {
            runTable.clearSelection();
            showSelectedRun();
        }
    }

    int runCount() { return runs.getRowCount(); }

    void selectRun(int row) { runTable.setRowSelectionInterval(row, row); }

    MetricsTableModel metrics() { return metricsModel; }

    String configText() { return config.getText(); }

    String problemsText() { return problems.getText(); }

    private void deleteSelected() {
        int row = runTable.getSelectedRow();
        if (row < 0) return;
        RunInfo run = runs.get(row);
        if (JOptionPane.showConfirmDialog(this, "Delete run " + run.id() + " and all its files?", "Delete run",
                JOptionPane.OK_CANCEL_OPTION) == JOptionPane.OK_OPTION) {
            store.deleteRun(run.id());
            current = null;
            reload();
        }
    }

    private void showSelectedRun() {
        int row = runTable.getSelectedRow();
        current = row < 0 ? null : runs.get(row);
        updating = true;
        scenarioBox.removeAllItems();
        if (current == null) {
            config.setText("Select a test instance on the left.");
            problems.setText("");
            metricsModel.set(List.of(), List.of());
            updating = false;
            return;
        }
        config.setText(RunDescription.details(current));
        config.setCaretPosition(0);
        for (ScenarioConfig s : current.config().scenarios()) scenarioBox.addItem(s.name());
        updating = false;
        loadScenario();
    }

    private void loadScenario() {
        summaries = new EnumMap<>(OptionId.class);
        repetitionResults = new EnumMap<>(OptionId.class);
        String scenario = (String) scenarioBox.getSelectedItem();
        if (current == null || scenario == null) {
            metricsModel.set(List.of(), List.of());
            return;
        }
        int maxRepetitions = 0;
        int steps = 0;
        for (OptionId o : current.config().options()) {
            try {
                OptionSummary s = store.readSummary(current.id(), scenario, o);
                if (s != null) {
                    summaries.put(o, s);
                    maxRepetitions = Math.max(maxRepetitions, s.repetitions());
                    steps = Math.max(steps, s.steps().size());
                }
                repetitionResults.put(o, loadRepetitions(scenario, o));
            } catch (RuntimeException ignored) {
                // unreadable summary: shown as missing
            }
        }
        updating = true;
        stepBox.removeAllItems();
        OptionSummary any = summaries.values().stream().findFirst().orElse(null);
        for (int i = 0; i < steps; i++) {
            String label = (i + 1) + ": " + (any != null && i < any.steps().size() ? any.steps().get(i).rate() + " req/s" : "?");
            stepBox.addItem(label);
        }
        viewBox.removeAllItems();
        viewBox.addItem("Merged repetitions");
        for (int r = 1; r <= maxRepetitions; r++) viewBox.addItem("Repetition " + r);
        updating = false;
        refreshTable();
    }

    /** The repetition files of one option (monitor figures are stored per repetition, not in the summary). */
    private List<RepetitionResult> loadRepetitions(String scenario, OptionId option) {
        List<RepetitionResult> list = new ArrayList<>();
        for (int rep = 1; rep <= current.config().repetitions(); rep++) {
            java.nio.file.Path file = store.repetitionFile(current.id(), scenario, option, rep);
            if (!java.nio.file.Files.exists(file)) continue;
            try {
                list.add(org.example.bench.model.Json.read(file, RepetitionResult.class));
            } catch (RuntimeException ignored) {
                // unreadable repetition file: shown as missing
            }
        }
        return list;
    }

    private void refreshTable() {
        if (current == null) return;
        int step = Math.max(0, stepBox.getSelectedIndex());
        int view = viewBox.getSelectedIndex();
        List<MetricRows.Row> rows = MetricRows.build(current.config().options(), summaries, repetitionResults, step,
                view <= 0 ? -1 : view - 1, current.config().monitorEnabled());
        metricsModel.set(current.config().options(), rows);
        metricsTable.getColumnModel().getColumn(0).setPreferredWidth(380);
        StringBuilder p = new StringBuilder();
        for (String s : current.problems()) p.append("[run] ").append(s).append('\n');
        for (OptionId o : current.config().options()) {
            OptionSummary s = summaries.get(o);
            if (s == null) {
                p.append('[').append(o.label()).append("] no results\n");
            } else {
                for (String s2 : s.problems()) p.append('[').append(o.label()).append("] ").append(s2).append('\n');
            }
        }
        problems.setText(p.length() == 0 ? "No problems." : p.toString());
        problems.setCaretPosition(0);
    }

    /** Table model of the runs list: a single column. */
    private static final class DefaultListModelTable extends javax.swing.table.AbstractTableModel {
        private List<RunInfo> items = List.of();

        void set(List<RunInfo> items) {
            this.items = List.copyOf(items);
            fireTableDataChanged();
        }

        RunInfo get(int row) { return items.get(row); }

        @Override public int getRowCount() { return items.size(); }

        @Override public int getColumnCount() { return 1; }

        @Override public String getColumnName(int c) { return "Test instance"; }

        @Override public Object getValueAt(int row, int c) { return RunDescription.label(items.get(row)); }
    }

    /** Group titles bold and shaded, rows indented under them; right-aligned values, the best of each row bold on green. */
    private final class BestRenderer extends DefaultTableCellRenderer {
        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean selected, boolean focus, int row, int col) {
            Component c = super.getTableCellRendererComponent(table, value, selected, focus, row, col);
            setHorizontalAlignment(col == 0 ? LEFT : RIGHT);
            boolean best = metricsModel.isBest(row, col);
            boolean group = metricsModel.isGroup(row);
            setBorder(javax.swing.BorderFactory.createEmptyBorder(0, col == 0 ? 6 + 18 * metricsModel.level(row) : 2, 0, 4));
            c.setFont(c.getFont().deriveFont(best || group ? Font.BOLD : Font.PLAIN));
            if (!selected) c.setBackground(best ? new Color(0xD8F0D8) : group ? new Color(0xE4E8EE) : table.getBackground());
            return c;
        }
    }
}
