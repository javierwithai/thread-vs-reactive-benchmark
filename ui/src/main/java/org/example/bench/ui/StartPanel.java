package org.example.bench.ui;

import javax.swing.*;
import java.awt.*;

/** The initial screen with the two options. */
final class StartPanel extends JPanel {

    StartPanel(Runnable seeResults, Runnable performTests) {
        super(new GridBagLayout());
        JLabel title = new JLabel("Concurrency benchmark");
        title.setFont(title.getFont().deriveFont(Font.BOLD, 26f));
        JButton results = new JButton("See results");
        JButton perform = new JButton("Perform tests");
        for (JButton b : new JButton[]{results, perform}) {
            b.setFont(b.getFont().deriveFont(18f));
            b.setPreferredSize(new Dimension(260, 60));
        }
        results.addActionListener(e -> seeResults.run());
        perform.addActionListener(e -> performTests.run());
        GridBagConstraints c = new GridBagConstraints();
        c.gridx = 0;
        c.insets = new Insets(12, 12, 12, 12);
        add(title, c);
        add(results, c);
        add(perform, c);
    }
}
