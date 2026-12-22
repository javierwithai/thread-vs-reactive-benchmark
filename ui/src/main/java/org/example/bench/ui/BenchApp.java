package org.example.bench.ui;

import org.example.bench.model.OutStore;
import org.example.bench.runner.BenchHome;

import javax.swing.*;
import java.awt.*;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;

/** Swing application: start screen with "See results" and "Perform tests". */
public final class BenchApp {

    private static final String START = "start";
    private static final String RESULTS = "results";
    private static final String PERFORM = "perform";

    private BenchApp() { }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(BenchApp::show);
    }

    private static void show() {
        try {
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
        } catch (Exception ignored) {
            // default look and feel
        }
        BenchHome home;
        try {
            home = BenchHome.locate();
        } catch (RuntimeException e) {
            JOptionPane.showMessageDialog(null, e.getMessage(), "Cannot start", JOptionPane.ERROR_MESSAGE);
            return;
        }
        JFrame frame = new JFrame("Concurrency benchmark");
        CardLayout cards = new CardLayout();
        JPanel root = new JPanel(cards);
        OutStore store = new OutStore(home.out());

        ResultsPanel results = new ResultsPanel(store, () -> cards.show(root, START));
        PerformPanel perform = new PerformPanel(home, () -> cards.show(root, START), results::reload);
        root.add(new StartPanel(
                () -> { results.reload(); cards.show(root, RESULTS); },
                () -> cards.show(root, PERFORM)), START);
        root.add(results, RESULTS);
        root.add(perform, PERFORM);

        frame.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        frame.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                if (perform.isRunning()) {
                    int answer = JOptionPane.showConfirmDialog(frame, "A test run is in progress. Cancel it and exit?",
                            "Run in progress", JOptionPane.OK_CANCEL_OPTION);
                    if (answer != JOptionPane.OK_OPTION) return;
                    Process p = perform.currentProcess();
                    p.destroy();
                    try {
                        p.waitFor(30, java.util.concurrent.TimeUnit.SECONDS);
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                    }
                    p.descendants().forEach(ProcessHandle::destroyForcibly);
                    p.destroyForcibly();
                }
                frame.dispose();
                System.exit(0);
            }
        });
        frame.setContentPane(root);
        frame.setSize(1200, 800);
        frame.setLocationRelativeTo(null);
        frame.setVisible(true);
    }
}
