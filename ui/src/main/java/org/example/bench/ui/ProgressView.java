package org.example.bench.ui;

import org.example.bench.model.Plan;
import org.example.bench.model.PlanPhase;
import org.example.bench.model.Progress;
import org.example.bench.model.Progress.PhaseState;
import org.example.bench.model.Progress.State;

import javax.swing.*;
import javax.swing.table.AbstractTableModel;
import java.awt.*;
import java.util.ArrayList;
import java.util.List;

/**
 * Bottom area of the Perform screen: an overall line, notes (plan errors/warnings) and one table row per phase.
 * Static text and a table only: no animation, and only changed rows repaint. The owner refreshes it every 20 s.
 */
final class ProgressView extends JPanel {

    private final JLabel overall = new JLabel(" ");
    private final JTextArea notes = new JTextArea(2, 60);
    private final JScrollPane notesScroll = new JScrollPane(notes);
    private final PhaseTable model = new PhaseTable();
    private final JTable table = new JTable(model);

    private List<PhaseState> phases = List.of();
    private boolean finished;
    private boolean monitorInPath;
    private long nowMs = System.currentTimeMillis();

    ProgressView() {
        super(new BorderLayout(4, 4));
        notes.setEditable(false);
        notes.setLineWrap(true);
        notes.setWrapStyleWord(true);
        notes.setOpaque(false);
        notesScroll.setBorder(BorderFactory.createEmptyBorder());
        notesScroll.setVisible(false);
        JPanel head = new JPanel(new BorderLayout());
        head.add(overall, BorderLayout.NORTH);
        head.add(notesScroll, BorderLayout.CENTER);
        add(head, BorderLayout.NORTH);
        table.setRowHeight(20);
        table.setFillsViewportHeight(true);
        table.getColumnModel().getColumn(0).setPreferredWidth(30);
        table.getColumnModel().getColumn(1).setPreferredWidth(420);
        table.getColumnModel().getColumn(2).setPreferredWidth(100);
        table.getColumnModel().getColumn(3).setPreferredWidth(70);
        table.getColumnModel().getColumn(4).setPreferredWidth(200);
        JScrollPane scroll = new JScrollPane(table);
        scroll.setPreferredSize(new Dimension(700, 170));
        add(scroll, BorderLayout.CENTER);
        setBorder(BorderFactory.createTitledBorder("Plan and progress"));
    }

    /** The plan before the run: every phase NOT_STARTED. Errors and warnings are shown above the table. */
    void showPlan(Plan plan) {
        List<PhaseState> list = new ArrayList<>();
        for (PlanPhase p : plan.phases()) {
            list.add(new PhaseState(p.id(), p.label(), State.NOT_STARTED, p.plannedSeconds(), null, 0, 0, 0, 0, null));
        }
        phases = list;
        finished = false;
        monitorInPath = plan.monitorInPath();
        nowMs = System.currentTimeMillis();
        StringBuilder n = new StringBuilder();
        if (!plan.wouldStart()) {
            n.append("THE RUN WOULD NOT START:\n");
            plan.errors().forEach(e -> n.append("  - ").append(e).append('\n'));
        }
        plan.warnings().forEach(w -> n.append("Warning: ").append(w).append('\n'));
        setNotes(n.toString().stripTrailing());
        String start = plan.wouldStart() ? "" : "  (would not start)";
        overall.setText("Plan: " + phases.size() + " phases, about " + clock(plan.totalSeconds())
                + " in total (approximate: JVM start-up and shutdown times are estimated)" + start
                + (monitorInPath ? "  [verification run: monitor in the path]" : ""));
        model.fireTableDataChanged();
    }

    /** Applies the content of progress.json; {@code now} is the refresh time used for the countdowns. */
    void update(Progress p, long now) {
        phases = p.phases();
        finished = p.finished();
        monitorInPath = p.monitorInPath();
        nowMs = now;
        setNotes(monitorInPath ? "Verification run: the monitor server is in the request path; latency and CPU are not comparable with runs without it." : "");
        int done = 0;
        for (PhaseState s : phases) if (s.state() == State.FINISHED || s.state() == State.FAILED || s.state() == State.SKIPPED) done++;
        double elapsed = (now - p.runStartedEpochMs()) / 1000.0;
        double remaining = finished ? 0 : remainingSeconds(now);
        PhaseState active = phases.stream().filter(s -> s.state() == State.IN_PROGRESS).findFirst().orElse(null);
        int activeIndex = active == null ? Math.min(done + 1, phases.size()) : phases.indexOf(active) + 1;
        overall.setText((finished ? "Finished: " : "Phase " + activeIndex + " of " + phases.size() + ", ")
                + done + " of " + phases.size() + " phases done, elapsed " + clock(elapsed)
                + (finished ? "" : ", about " + clock(remaining) + " remaining")
                + (monitorInPath ? "  [verification run]" : "") + "  (updated " + java.time.LocalTime.now().withNano(0) + ")");
        model.fireTableDataChanged();
    }

    /** Estimated seconds left: rest of the active phase plus the planned time of the others, corrected by the
     *  average deviation seen on the run phases that already finished. */
    private double remainingSeconds(long now) {
        double deviationSum = 0;
        int deviationCount = 0;
        for (PhaseState s : phases) {
            if (s.state() == State.FINISHED && s.actualSeconds() > 0 && s.id().contains("/rep-")) {
                deviationSum += s.actualSeconds() - s.plannedSeconds();
                deviationCount++;
            }
        }
        double avgDeviation = deviationCount == 0 ? 0 : deviationSum / deviationCount;
        double remaining = 0;
        for (PhaseState s : phases) {
            if (s.state() == State.NOT_STARTED) {
                remaining += Math.max(0, s.plannedSeconds() + (s.id().contains("/rep-") ? avgDeviation : 0));
            } else if (s.state() == State.IN_PROGRESS) {
                double sinceStart = (now - s.startedEpochMs()) / 1000.0;
                remaining += Math.max(0, s.plannedSeconds() - sinceStart);
            }
        }
        return remaining;
    }

    private void setNotes(String text) {
        notes.setText(text);
        notesScroll.setVisible(!text.isEmpty());
        notes.setRows(Math.min(4, Math.max(1, text.split("\n").length)));
        revalidate();
    }

    static String clock(double seconds) {
        long s = Math.round(Math.max(0, seconds));
        return s >= 3600 ? String.format("%d:%02d:%02d", s / 3600, (s / 60) % 60, s % 60) : String.format("%d:%02d", s / 60, s % 60);
    }

    private final class PhaseTable extends AbstractTableModel {

        private final String[] cols = {"#", "Phase", "State", "Planned", "Detail"};

        @Override public int getRowCount() { return phases.size(); }

        @Override public int getColumnCount() { return cols.length; }

        @Override public String getColumnName(int c) { return cols[c]; }

        @Override
        public Object getValueAt(int r, int c) {
            PhaseState s = phases.get(r);
            return switch (c) {
                case 0 -> r + 1;
                case 1 -> s.label();
                case 2 -> s.state().name().replace('_', ' ');
                case 3 -> clock(s.plannedSeconds());
                default -> detail(s);
            };
        }

        private String detail(PhaseState s) {
            return switch (s.state()) {
                case IN_PROGRESS -> {
                    if (s.subPhase() == null) yield "running";
                    double left = s.subPhasePlannedSeconds() - (nowMs - s.subPhaseStartedEpochMs()) / 1000.0;
                    yield s.subPhase() + (left > 0 ? ", about " + clock(left) + " left" : ", taking longer than planned");
                }
                case FINISHED -> "took " + clock(s.actualSeconds()) + (s.note() == null ? "" : ", " + s.note());
                case FAILED -> "took " + clock(s.actualSeconds()) + ", " + s.note();
                case SKIPPED -> s.note() == null ? "" : s.note();
                default -> "";
            };
        }
    }
}
