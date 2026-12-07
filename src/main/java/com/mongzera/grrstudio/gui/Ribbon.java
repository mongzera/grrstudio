package com.mongzera.grrstudio.gui;

import javax.swing.*;
import java.awt.*;

public class Ribbon extends JPanel {

    private Runnable onNewFile = () -> {};
    private Runnable onOpenFile = () -> {};
    private Runnable onOpenFolder = () -> {};

    private Runnable onSave = () -> {};
    private Runnable onSaveAll = () -> {};
    private Runnable onCloseFile = () -> {};

    private Runnable onUndo = () -> {};
    private Runnable onRedo = () -> {};
    private Runnable onFind = () -> {};
    private Runnable onReplace = () -> {};

    private Runnable onBuild = () -> {};
    private Runnable onUpload = () -> {};
    private Runnable onRun = () -> {};
    private Runnable onStop = () -> {};
    private Runnable onReloadDevice = () -> {};
    private Runnable onRestart = () -> {};
    private Runnable onRestartRuntime = () -> {};
    private Runnable onStdLibrary = () -> {};

    private final JLabel deviceStatus =
            new JLabel("Disconnected");

    public Ribbon() {
        super(new BorderLayout());

        add(createMenuBar(), BorderLayout.NORTH);
        add(createToolBar(), BorderLayout.CENTER);
    }

    // ==========================
    // Menu Bar
    // ==========================

    private JMenuBar createMenuBar() {
        JMenuBar menuBar = new JMenuBar();

        menuBar.add(createFileMenu());
        menuBar.add(createEditMenu());
        menuBar.add(createBuildMenu());
        menuBar.add(createLibraryMenu());

        return menuBar;
    }

    private JMenu createFileMenu() {
        JMenu menu = new JMenu("File");

        menu.add(menuItem(
                "New File", "control N",
                () -> onNewFile.run()
        ));

        menu.add(menuItem(
                "Open File", "control O",
                () -> onOpenFile.run()
        ));

        menu.add(menuItem(
                "Open Folder", "control shift O",
                () -> onOpenFolder.run()
        ));

        menu.addSeparator();

        menu.add(menuItem(
                "Save", "control S",
                () -> onSave.run()
        ));

        menu.add(menuItem(
                "Save All", "control shift S",
                () -> onSaveAll.run()
        ));

        menu.addSeparator();

        menu.add(menuItem(
                "Close File", "control W",
                () -> onCloseFile.run()
        ));

        return menu;
    }

    private JMenu createEditMenu() {
        JMenu menu = new JMenu("Edit");

        menu.add(menuItem(
                "Undo", "control Z",
                () -> onUndo.run()
        ));

        menu.add(menuItem(
                "Redo", "control Y",
                () -> onRedo.run()
        ));

        menu.addSeparator();

        menu.add(menuItem(
                "Find", "control F",
                () -> onFind.run()
        ));

        menu.add(menuItem(
                "Replace", "control H",
                () -> onReplace.run()
        ));

        return menu;
    }

    private JMenu createBuildMenu() {
        JMenu menu = new JMenu("Build");

        menu.add(menuItem(
                "Build Project", "control B",
                () -> onBuild.run()
        ));

        menu.add(menuItem(
                "Upload", "control U",
                () -> onUpload.run()
        ));

        menu.addSeparator();

        menu.add(menuItem(
                "Run", "F5",
                () -> onRun.run()
        ));

        menu.add(menuItem(
                "Stop", "shift F5",
                () -> onStop.run()
        ));

        menu.addSeparator();

        menu.add(menuItem(
                "Restart", "control R",
                () -> onRestart.run()
        ));

        return menu;
    }

    private JMenu createLibraryMenu() {
        JMenu menu = new JMenu("Library");

        menu.add(menuItem(
                "Standard Library", "control shift L",
                () -> onStdLibrary.run()
        ));

        return menu;
    }

    // ==========================
    // Toolbar
    // ==========================

    private JToolBar createToolBar() {
        JToolBar toolbar = new JToolBar();

        toolbar.setFloatable(false);
        toolbar.setRollover(true);

        toolbar.add(toolButton(
                "New", RibbonIcons.newFile(), () -> onNewFile.run()
        ));

        toolbar.add(toolButton(
                "Open Folder", RibbonIcons.openFolder(),
                () -> onOpenFolder.run()
        ));

        toolbar.add(toolButton(
                "Save", RibbonIcons.save(), () -> onSave.run()
        ));

        toolbar.add(toolButton(
                "Save All", RibbonIcons.saveAll(), () -> onSaveAll.run()
        ));

        toolbar.addSeparator();

        toolbar.add(toolButton(
                "Build", RibbonIcons.build(), () -> onBuild.run()
        ));

        toolbar.add(toolButton(
                "Upload", RibbonIcons.upload(), () -> onUpload.run()
        ));

        toolbar.add(toolButton(
                "Run", RibbonIcons.run(), () -> onRun.run()
        ));

        toolbar.add(toolButton(
                "Stop", RibbonIcons.stop(), () -> onStop.run()
        ));

        toolbar.add(toolButton(
                "Restart", RibbonIcons.restart(), () -> onRestart.run()
        ));

        toolbar.addSeparator();

        JButton stdLibrary = toolButton(
                "Std Library", RibbonIcons.library(),
                () -> onStdLibrary.run()
        );

        stdLibrary.setToolTipText(
                "Browse the bundled GRRVM standard library"
        );

        toolbar.add(stdLibrary);

        toolbar.add(Box.createHorizontalGlue());

        JButton reloadDevice = toolButton(
                "Reload Device", RibbonIcons.reload(),
                () -> onReloadDevice.run()
        );

        reloadDevice.setToolTipText(
                "Scan serial ports and reconnect to the microcontroller"
        );

        toolbar.add(reloadDevice);

        deviceStatus.setBorder(
                BorderFactory.createEmptyBorder(0, 8, 0, 8)
        );

        toolbar.add(deviceStatus);

        return toolbar;
    }

    // ==========================
    // Component Helpers
    // ==========================

    private JMenuItem menuItem(
            String name,
            String shortcut,
            Runnable action
    ) {
        JMenuItem item = new JMenuItem(name);

        if (shortcut != null) {
            item.setAccelerator(
                    KeyStroke.getKeyStroke(shortcut)
            );
        }

        item.addActionListener(e -> action.run());

        return item;
    }

    private JButton toolButton(
            String name,
            Icon icon,
            Runnable action
    ) {
        JButton button = new JButton(name, icon);

        button.setFocusable(false);
        button.setIconTextGap(6);
        button.addActionListener(e -> action.run());

        return button;
    }

    // ==========================
    // Device Status
    // ==========================

    public void setDeviceStatus(String status) {
        deviceStatus.setText(status);
    }

    // ==========================
    // Callback Setters
    // ==========================

    public void setOnNewFile(Runnable callback) {
        onNewFile = callback;
    }

    public void setOnOpenFile(Runnable callback) {
        onOpenFile = callback;
    }

    public void setOnOpenFolder(Runnable callback) {
        onOpenFolder = callback;
    }

    public void setOnSave(Runnable callback) {
        onSave = callback;
    }

    public void setOnSaveAll(Runnable callback) {
        onSaveAll = callback;
    }

    public void setOnCloseFile(Runnable callback) {
        onCloseFile = callback;
    }

    public void setOnUndo(Runnable callback) {
        onUndo = callback;
    }

    public void setOnRedo(Runnable callback) {
        onRedo = callback;
    }

    public void setOnFind(Runnable callback) {
        onFind = callback;
    }

    public void setOnReplace(Runnable callback) {
        onReplace = callback;
    }

    public void setOnBuild(Runnable callback) {
        onBuild = callback;
    }

    public void setOnUpload(Runnable callback) {
        onUpload = callback;
    }

    public void setOnRun(Runnable callback) {
        onRun = callback;
    }

    public void setOnStop(Runnable callback) {
        onStop = callback;
    }

    public void setOnReloadDevice(Runnable callback) {
        onReloadDevice = callback;
    }

    public void setOnRestart(Runnable callback) {
        onRestart = callback;
        onRestartRuntime = callback;
    }

    public void setOnRestartRuntime(Runnable callback) {
        onRestartRuntime = callback;
        onRestart = callback;
    }

    public void setOnStdLibrary(Runnable callback) {
        onStdLibrary = callback;
    }
}