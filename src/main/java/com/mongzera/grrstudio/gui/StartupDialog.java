package com.mongzera.grrstudio.gui;

import javax.swing.*;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;

/**
 * Modal shown at startup when there is no recent project to reopen.
 */
public class StartupDialog extends JDialog {

    public enum Choice {
        CREATE, OPEN, NONE
    }

    private Choice choice = Choice.NONE;

    public static Choice show(JFrame owner) {
        StartupDialog dialog = new StartupDialog(owner);

        dialog.setVisible(true);

        return dialog.choice;
    }

    private StartupDialog(JFrame owner) {
        super(owner, "GRRVM Studio", true);

        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        setResizable(false);

        JPanel content = new JPanel(new BorderLayout(0, 16));
        content.setBorder(
                BorderFactory.createEmptyBorder(24, 24, 24, 24)
        );

        content.add(createHeader(), BorderLayout.NORTH);
        content.add(createActions(), BorderLayout.CENTER);

        setContentPane(content);

        registerKeyBindings();

        pack();
        setLocationRelativeTo(owner);
    }

    private JPanel createHeader() {
        JPanel header = new JPanel(new BorderLayout(0, 6));

        JLabel title = new JLabel("GRRVM Studio");
        title.setFont(title.getFont().deriveFont(Font.BOLD, 22f));

        JLabel subtitle = new JLabel(
                "No recent project found. Create a new one or open an existing folder."
        );

        header.add(title, BorderLayout.NORTH);
        header.add(subtitle, BorderLayout.SOUTH);

        return header;
    }

    private JPanel createActions() {
        JPanel actions = new JPanel(
                new FlowLayout(FlowLayout.LEFT, 8, 0)
        );

        JButton create = new JButton("Create Project\u2026");
        JButton open = new JButton("Open Project\u2026");

        create.addActionListener(e -> choose(Choice.CREATE));
        open.addActionListener(e -> choose(Choice.OPEN));

        actions.add(create);
        actions.add(open);

        return actions;
    }

    private void choose(Choice selection) {
        choice = selection;
        dispose();
    }

    private void registerKeyBindings() {
        JRootPane root = getRootPane();

        root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "cancel");

        root.getActionMap().put("cancel", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                dispose();
            }
        });
    }
}
