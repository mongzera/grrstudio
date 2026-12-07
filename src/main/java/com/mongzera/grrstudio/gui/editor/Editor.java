package com.mongzera.grrstudio.gui.editor;

import com.mongzera.grrstudio.stdlib.StandardLibrary;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

import java.awt.*;
import java.awt.event.*;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class Editor extends JPanel {

    private final JTabbedPane tabs;

    private final Map<Path, EditorTab> openFiles =
            new HashMap<>();

    private final Timer externalChangeTimer;

    public Editor() {
        super(new BorderLayout());

        tabs = new JTabbedPane();
        tabs.setTabLayoutPolicy(
                JTabbedPane.SCROLL_TAB_LAYOUT
        );

        add(tabs, BorderLayout.CENTER);

        registerKeyBindings();

        externalChangeTimer = new Timer(1500, e -> reloadChangedFiles());
        externalChangeTimer.start();
    }

    public void openFile(Path path) {
        // Standard library copies are never editable, even when opened
        // through the file chooser.
        if (StandardLibrary.isBundledSource(path)) {
            openReadOnly(path);
            return;
        }

        try {
            path = path.toRealPath();

            // Prevent duplicate tabs, but pick up changes written by
            // another program while the tab was open.
            if (openFiles.containsKey(path)) {
                EditorTab open = openFiles.get(path);

                reloadTab(open);
                tabs.setSelectedComponent(open);
                return;
            }

            addTab(new EditorTab(path));

        } catch (IOException e) {
            showError(e);
        }
    }

    /**
     * Opens a bundled standard library file. The tab cannot be edited or
     * saved, and nothing is written back to the resource.
     */
    public void openReadOnly(Path path) {
        openReadOnly(path, 0);
    }

    /**
     * Opens a read-only file and, when {@code line} is positive, moves the
     * caret to that 1-based line.
     */
    public void openReadOnly(Path path, int line) {
        try {
            path = path.toRealPath();

            EditorTab tab = openFiles.get(path);

            if (tab == null) {
                tab = new EditorTab(path, true);
                addTab(tab);
            } else {
                tabs.setSelectedComponent(tab);
            }

            if (line > 0) {
                var area = tab.getTextArea();
                int target = Math.min(line - 1, area.getLineCount() - 1);

                if (target >= 0) {
                    area.setCaretPosition(target == 0
                            ? 0
                            : area.getLineStartOffset(target));
                }
            }

            tab.getTextArea().requestFocusInWindow();

        } catch (IOException | javax.swing.text.BadLocationException e) {
            showError(e);
        }
    }

    private void addTab(EditorTab tab) {
        openFiles.put(tab.getFilePath(), tab);

        tabs.addTab(tab.getFileName(), tab);
        tabs.setSelectedComponent(tab);

        registerDocumentListener(tab);
        createTabHeader(tab);
        updateTabTitle(tab);

        tab.getTextArea().requestFocusInWindow();
    }

    public void saveCurrentFile() {
        EditorTab tab = getCurrentTab();

        if (tab != null) {
            saveFile(tab);
        }
    }

    public void saveFile(EditorTab tab) {
        if (tab.isReadOnly()) return;

        try {
            tab.save();
            updateTabTitle(tab);

        } catch (IOException e) {
            showError(e);
        }
    }

    public void saveAll() {
        for (EditorTab tab : openFiles.values()) {
            saveFile(tab);
        }
    }

    public void closeFile(EditorTab tab) {
        if (tab.isDirty()) {
            int result = JOptionPane.showConfirmDialog(
                    this,
                    "Save changes to " + tab.getFileName() + "?",
                    "Unsaved Changes",
                    JOptionPane.YES_NO_CANCEL_OPTION
            );

            if (result == JOptionPane.CANCEL_OPTION ||
                    result == JOptionPane.CLOSED_OPTION) {
                return;
            }

            if (result == JOptionPane.YES_OPTION) {
                saveFile(tab);

                // Do not close if saving failed
                if (tab.isDirty()) {
                    return;
                }
            }
        }

        openFiles.remove(tab.getFilePath());
        tabs.remove(tab);
    }

    public void closeCurrentFile() {
        EditorTab tab = getCurrentTab();

        if (tab != null) {
            closeFile(tab);
        }
    }

    public EditorTab getCurrentTab() {
        return (EditorTab) tabs.getSelectedComponent();
    }

    /**
     * Keeps open tabs pointing at their files after a rename or move. If a
     * directory is moved, tabs below it are updated too.
     */
    public void onFileRenamed(Path oldPath, Path newPath) {
        Path from = oldPath.toAbsolutePath().normalize();
        Path to = newPath.toAbsolutePath().normalize();

        List<Map.Entry<Path, EditorTab>> entries =
                new ArrayList<>(openFiles.entrySet());

        for (Map.Entry<Path, EditorTab> entry : entries) {
            Path path = entry.getKey().toAbsolutePath().normalize();

            if (!path.equals(from) && !path.startsWith(from)) {
                continue;
            }

            Path updated = to.resolve(from.relativize(path));
            EditorTab tab = entry.getValue();

            openFiles.remove(entry.getKey());
            tab.updatePath(updated);
            openFiles.put(updated, tab);

            updateTabTitle(tab);

            int index = tabs.indexOfComponent(tab);

            if (index >= 0) {
                tabs.setToolTipTextAt(index, updated.toString());
            }
        }
    }

    private void reloadChangedFiles() {
        for (EditorTab tab : new ArrayList<>(openFiles.values())) {
            reloadTab(tab);
        }
    }

    /**
     * Re-reads a tab's file when it changed on disk. Unsaved edits are never
     * discarded: a dirty tab keeps its buffer until the user saves or reverts.
     */
    private void reloadTab(EditorTab tab) {
        if (tab.isDirty()) return;

        try {
            if (tab.reloadFromDisk()) {
                updateTabTitle(tab);
            }
        } catch (IOException e) {
            // File removed or unreadable; keep showing the current buffer.
        }
    }

    private void registerDocumentListener(EditorTab tab) {
        tab.getTextArea().getDocument()
                .addDocumentListener(new DocumentListener() {

                    @Override
                    public void insertUpdate(DocumentEvent e) {
                        updateTabTitle(tab);
                    }

                    @Override
                    public void removeUpdate(DocumentEvent e) {
                        updateTabTitle(tab);
                    }

                    @Override
                    public void changedUpdate(DocumentEvent e) {
                        updateTabTitle(tab);
                    }
                });
    }

    private void updateTabTitle(EditorTab tab) {
        int index = tabs.indexOfComponent(tab);

        if (index == -1) return;

        String title = tab.getFileName();

        if (tab.isReadOnly()) {
            title += " [read-only]";
        }

        if (tab.isDirty()) {
            title += " *";
        }

        tabs.setTitleAt(index, title);

        Component component =
                tabs.getTabComponentAt(index);

        if (component instanceof JPanel) {
            JPanel header = (JPanel) component;
            JLabel label = (JLabel) header.getComponent(0);

            label.setText(title);
        }
    }

    private void createTabHeader(EditorTab tab) {
        JPanel header = new JPanel(
                new FlowLayout(FlowLayout.LEFT, 5, 0)
        );

        header.setOpaque(false);

        JLabel title = new JLabel(tab.getFileName());
        JButton close = new JButton("×");

        close.setFocusable(false);
        close.setBorderPainted(false);
        close.setContentAreaFilled(false);
        close.setMargin(new Insets(0, 3, 0, 3));

        close.addActionListener(e -> closeFile(tab));

        header.add(title);
        header.add(close);

        int index = tabs.indexOfComponent(tab);

        tabs.setTabComponentAt(index, header);
        tabs.setToolTipTextAt(
                index,
                tab.getFilePath().toString()
        );
    }

    private void registerKeyBindings() {
        InputMap inputMap = getInputMap(
                JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT
        );

        ActionMap actionMap = getActionMap();

        inputMap.put(
                KeyStroke.getKeyStroke("control S"),
                "save"
        );

        actionMap.put("save", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                saveCurrentFile();
            }
        });

        inputMap.put(
                KeyStroke.getKeyStroke("control W"),
                "close"
        );

        actionMap.put("close", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                closeCurrentFile();
            }
        });

        inputMap.put(
                KeyStroke.getKeyStroke("control shift S"),
                "saveAll"
        );

        actionMap.put("saveAll", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                saveAll();
            }
        });
    }

    private void showError(Exception e) {
        JOptionPane.showMessageDialog(
                this,
                e.getMessage(),
                "Editor Error",
                JOptionPane.ERROR_MESSAGE
        );
    }
}