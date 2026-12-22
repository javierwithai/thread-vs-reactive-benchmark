package org.example.bench.ui;

import org.example.bench.model.ScenarioConfig;

import javax.swing.table.AbstractTableModel;
import java.util.ArrayList;
import java.util.List;

/** Editable table of scenarios; each edit replaces the (immutable) scenario record. */
final class ScenarioTableModel extends AbstractTableModel {

    private static final String[] COLUMNS = {"Name", "Type", "Rate (req/s)", "Duration (s)", "Start rate", "End rate",
            "Step", "Step duration (s)", "Mock delay (ms)"};

    private final List<ScenarioConfig> rows = new ArrayList<>();

    List<ScenarioConfig> scenarios() { return List.copyOf(rows); }

    void setScenarios(List<ScenarioConfig> scenarios) {
        rows.clear();
        rows.addAll(scenarios);
        fireTableDataChanged();
    }

    void add(ScenarioConfig s) {
        rows.add(s);
        fireTableRowsInserted(rows.size() - 1, rows.size() - 1);
    }

    void remove(int row) {
        if (row >= 0 && row < rows.size()) {
            rows.remove(row);
            fireTableRowsDeleted(row, row);
        }
    }

    @Override public int getRowCount() { return rows.size(); }

    @Override public int getColumnCount() { return COLUMNS.length; }

    @Override public String getColumnName(int c) { return COLUMNS[c]; }

    @Override public boolean isCellEditable(int r, int c) { return true; }

    @Override
    public Object getValueAt(int r, int c) {
        ScenarioConfig s = rows.get(r);
        return switch (c) {
            case 0 -> s.name();
            case 1 -> s.type().name();
            case 2 -> s.rate();
            case 3 -> s.durationSeconds();
            case 4 -> s.startRate();
            case 5 -> s.endRate();
            case 6 -> s.step();
            case 7 -> s.stepDurationSeconds();
            default -> s.mockDelayMs();
        };
    }

    @Override
    public void setValueAt(Object value, int r, int c) {
        ScenarioConfig s = rows.get(r);
        String text = String.valueOf(value).trim();
        int n = 0;
        if (c >= 2) {
            try {
                n = Integer.parseInt(text);
            } catch (NumberFormatException e) {
                return; // ignore non-numeric input
            }
        }
        ScenarioConfig updated = switch (c) {
            case 0 -> new ScenarioConfig(text, s.type(), s.rate(), s.durationSeconds(), s.startRate(), s.endRate(), s.step(), s.stepDurationSeconds(), s.mockDelayMs());
            case 1 -> new ScenarioConfig(s.name(), ScenarioConfig.Type.valueOf(text), s.rate(), s.durationSeconds(), s.startRate(), s.endRate(), s.step(), s.stepDurationSeconds(), s.mockDelayMs());
            case 2 -> new ScenarioConfig(s.name(), s.type(), n, s.durationSeconds(), s.startRate(), s.endRate(), s.step(), s.stepDurationSeconds(), s.mockDelayMs());
            case 3 -> new ScenarioConfig(s.name(), s.type(), s.rate(), n, s.startRate(), s.endRate(), s.step(), s.stepDurationSeconds(), s.mockDelayMs());
            case 4 -> new ScenarioConfig(s.name(), s.type(), s.rate(), s.durationSeconds(), n, s.endRate(), s.step(), s.stepDurationSeconds(), s.mockDelayMs());
            case 5 -> new ScenarioConfig(s.name(), s.type(), s.rate(), s.durationSeconds(), s.startRate(), n, s.step(), s.stepDurationSeconds(), s.mockDelayMs());
            case 6 -> new ScenarioConfig(s.name(), s.type(), s.rate(), s.durationSeconds(), s.startRate(), s.endRate(), n, s.stepDurationSeconds(), s.mockDelayMs());
            case 7 -> new ScenarioConfig(s.name(), s.type(), s.rate(), s.durationSeconds(), s.startRate(), s.endRate(), s.step(), n, s.mockDelayMs());
            default -> new ScenarioConfig(s.name(), s.type(), s.rate(), s.durationSeconds(), s.startRate(), s.endRate(), s.step(), s.stepDurationSeconds(), n);
        };
        rows.set(r, updated);
        fireTableRowsUpdated(r, r);
    }
}
