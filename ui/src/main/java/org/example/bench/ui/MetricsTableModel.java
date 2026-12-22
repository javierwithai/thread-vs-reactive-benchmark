package org.example.bench.ui;

import org.example.bench.model.MetricRows;
import org.example.bench.model.OptionId;

import javax.swing.table.AbstractTableModel;
import java.util.List;

/** Column 0 = metric, then one column per option; the header row holds the column names. */
final class MetricsTableModel extends AbstractTableModel {

    private List<OptionId> options = List.of();
    private List<MetricRows.Row> rows = List.of();

    void set(List<OptionId> options, List<MetricRows.Row> rows) {
        this.options = List.copyOf(options);
        this.rows = List.copyOf(rows);
        fireTableStructureChanged();
    }

    boolean isBest(int row, int column) {
        return column > 0 && MetricRows.bestIndex(rows.get(row)) == column - 1;
    }

    boolean isGroup(int row) { return rows.get(row).group(); }

    int level(int row) { return rows.get(row).level(); }

    @Override
    public int getRowCount() { return rows.size(); }

    @Override
    public int getColumnCount() { return options.size() + 1; }

    @Override
    public String getColumnName(int column) { return column == 0 ? "Metric" : "<html><center>" + options.get(column - 1).label().replace(" / ", "<br>") + "</center></html>"; }

    @Override
    public Object getValueAt(int row, int column) {
        MetricRows.Row r = rows.get(row);
        return column == 0 ? r.label() : r.text()[column - 1];
    }
}
