package com.mongzera.grrstudio.gui;

import com.mongzera.grrstudio.core.GrrAssembler;
import com.mongzera.grrstudio.core.RecentProjects;
import com.mongzera.grrstudio.device.GrrUploader;
import com.mongzera.grrstudio.device.Rp2040Connection;
import com.mongzera.grrstudio.gui.editor.Editor;
import com.mongzera.grrstudio.gui.editor.EditorTab;
import com.mongzera.grrstudio.gui.explorer.Explorer;
import com.mongzera.grrstudio.lang.grrts.GrrTsCompiler;
import com.mongzera.grrstudio.lang.grrts.GrrTsModel.GrrTsCompilationResult;
import com.mongzera.grrstudio.lang.grrts.GrrTsProject;

import javax.swing.*;
import java.awt.*;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

public class GrrWindow extends JFrame {

    private final Explorer explorer;
    private final Ribbon ribbon;
    private final Editor editor;
    private final RecentProjects recentProjects;
    private final GrrAssembler assembler;
    private final GrrUploader uploader;
    private final Rp2040Connection device;
    private final ConsolePanel console;

    public GrrWindow() {
        super("GRRVM Studio");

        explorer = new Explorer();
        ribbon = new Ribbon();
        editor = new Editor();
        recentProjects = new RecentProjects();
        assembler = new GrrAssembler();
        uploader = new GrrUploader();
        device = new Rp2040Connection();
        console = new ConsolePanel();

        device.setOnData(console::append);

        initializeLayout();
        registerCallbacks();

        setSize(1200, 800);
        setLocationRelativeTo(null);
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);

        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                device.disconnect();
            }
        });
    }

    /**
     * Reopens the most recent project folder, or asks the user to create or
     * open one when there is nothing to restore.
     */
    public void startSession() {
        Path lastProject = recentProjects.getLastValid().orElse(null);

        if (lastProject != null) {
            openFolder(lastProject);
        } else {
            switch (StartupDialog.show(this)) {
                case CREATE -> createProject();
                case OPEN -> openFolder();
                case NONE -> { }
            }
        }

        detectDevice();
    }

    private void detectDevice() {
        ribbon.setDeviceStatus("Detecting device…");

        Thread thread = new Thread(() -> {
            String status;

            try {
                if (device.connect()) {
                    status = "Connected: " + device.getPortName();
                    console.appendLine(
                            "[device] connected: " + device.getPortName()
                    );
                } else {
                    status = "Disconnected";
                    console.appendLine("[device] no RP2040 found");
                }
            } catch (IOException e) {
                status = "Connection failed: " + e.getMessage();
                console.appendLine("[device] " + e.getMessage());
            }

            String finalStatus = status;

            SwingUtilities.invokeLater(
                    () -> ribbon.setDeviceStatus(finalStatus)
            );
        }, "rp2040-detect");

        thread.setDaemon(true);
        thread.start();
    }

    private void initializeLayout() {
        setLayout(new BorderLayout());

        JSplitPane workspace = new JSplitPane(
                JSplitPane.HORIZONTAL_SPLIT,
                explorer,
                editor
        );

        explorer.setMinimumSize(new Dimension(150, 0));
        editor.setMinimumSize(new Dimension(300, 0));

        workspace.setDividerLocation(240);
        workspace.setResizeWeight(0);
        workspace.setDividerSize(4);
        workspace.setBorder(null);
        workspace.setContinuousLayout(true);

        console.setMinimumSize(new Dimension(0, 80));

        JSplitPane content = new JSplitPane(
                JSplitPane.VERTICAL_SPLIT,
                workspace,
                console
        );

        content.setDividerLocation(540);
        content.setResizeWeight(1);
        content.setDividerSize(4);
        content.setBorder(null);
        content.setContinuousLayout(true);

        add(ribbon, BorderLayout.NORTH);
        add(content, BorderLayout.CENTER);
    }

    private void registerCallbacks() {

        // Explorer
        explorer.setOnFileOpen(editor::openFile);
        explorer.setOnFileRenamed(editor::onFileRenamed);

        // File operations
        ribbon.setOnNewFile(explorer::createFile);
        ribbon.setOnOpenFolder(this::openFolder);
        ribbon.setOnOpenFile(this::openFile);
        ribbon.setOnBuild(this::buildCurrentFile);
        ribbon.setOnUpload(this::uploadCurrentFile);
        ribbon.setOnReloadDevice(this::detectDevice);
        ribbon.setOnRestart(this::restartRuntime);
        ribbon.setOnRestartRuntime(this::restartRuntime);
        ribbon.setOnStdLibrary(this::showStdLibrary);

        // Editor operations
        ribbon.setOnSave(editor::saveCurrentFile);
        ribbon.setOnSaveAll(editor::saveAll);
        ribbon.setOnCloseFile(editor::closeCurrentFile);

        // Undo
        ribbon.setOnUndo(() -> {
            var tab = editor.getCurrentTab();

            if (tab != null) {
                tab.getTextArea().undoLastAction();
            }
        });

        // Redo
        ribbon.setOnRedo(() -> {
            var tab = editor.getCurrentTab();

            if (tab != null) {
                tab.getTextArea().redoLastAction();
            }
        });
    }

    public void openFile() {
        JFileChooser chooser = new JFileChooser();

        chooser.setFileSelectionMode(
                JFileChooser.FILES_ONLY
        );

        if (explorer.getRootPath() != null) {
            chooser.setCurrentDirectory(
                    explorer.getRootPath().toFile()
            );
        }

        int result = chooser.showOpenDialog(this);

        if (result == JFileChooser.APPROVE_OPTION) {
            editor.openFile(
                    chooser.getSelectedFile().toPath()
            );
        }
    }

    private void showStdLibrary() {
        new StdLibraryDialog(this, editor).setVisible(true);
    }

    public void openFolder() {
        Path folder = chooseFolder(
                "Open Project Folder",
                "Open"
        );

        if (folder != null) {
            openFolder(folder);
        }
    }

    public void createProject() {
        Path parent = chooseFolder(
                "Select Parent Folder for New Project",
                "Select"
        );

        if (parent == null) return;

        String name = JOptionPane.showInputDialog(
                this,
                "Project name:",
                "New Project",
                JOptionPane.PLAIN_MESSAGE
        );

        if (name == null) return;

        name = name.trim();

        if (name.isEmpty() ||
                name.equals(".") ||
                name.equals("..") ||
                name.contains("/") ||
                name.contains("\\")) {

            JOptionPane.showMessageDialog(
                    this,
                    "Invalid project name.",
                    "New Project",
                    JOptionPane.ERROR_MESSAGE
            );
            return;
        }

        try {
            Path folder = parent.resolve(name);

            Files.createDirectories(folder);

            openFolder(folder);

        } catch (IOException | InvalidPathException e) {
            showError("Could not create project", e);
        }
    }

    private void buildCurrentFile() {
        EditorTab tab = editor.getCurrentTab();

        if (tab == null) {
            JOptionPane.showMessageDialog(
                    this,
                    "Open a .grr or .grrts file to build.",
                    "Build",
                    JOptionPane.INFORMATION_MESSAGE
            );
            return;
        }

        if (tab.isReadOnly()) {
            JOptionPane.showMessageDialog(
                    this,
                    "Standard library files are read-only. Copy them \n"
                            + "into your project to build or change them.",
                    "Build",
                    JOptionPane.INFORMATION_MESSAGE
            );
            return;
        }

        Path source = tab.getFilePath();
        String fileName = source.getFileName().toString();

        if (fileName.endsWith(".grrts")) {
            buildGrrTs(tab, source);
            return;
        }

        if (!fileName.endsWith(".grr")) {
            JOptionPane.showMessageDialog(
                    this,
                    "The current file is not a .grr or .grrts file.",
                    "Build",
                    JOptionPane.INFORMATION_MESSAGE
            );
            return;
        }

        // Assemble what is on disk, so save pending edits first.
        if (tab.isDirty()) {
            editor.saveFile(tab);

            if (tab.isDirty()) return;
        }

        try {
            Path projectRoot = explorer.getRootPath() != null
                    ? explorer.getRootPath()
                    : source.getParent();

            console.appendLine("> build " + source.getFileName());

            Path output = assembler.assemble(source, projectRoot);

            explorer.refresh();

            console.appendLine("[build] OK " + output);

        } catch (IOException e) {
            console.appendLine("[build] FAILED: " + e.getMessage());
        }
    }

    /**
     * Compiles a .grrts source and assembles the generated GRR into
     * {@code bin/grrts}, keeping it separate from ordinary .grr builds.
     */
    private void buildGrrTs(EditorTab tab, Path source) {
        if (tab.isDirty()) {
            editor.saveFile(tab);

            if (tab.isDirty()) return;
        }

        Path projectRoot = explorer.getRootPath() != null
                ? explorer.getRootPath()
                : source.getParent();

        console.appendLine("> build " + source.getFileName());

        try {
            Map<String, String> files = GrrTsProject.loadSources(projectRoot);
            String entryKey = GrrTsProject.key(projectRoot, source);
            files.put(entryKey, Files.readString(source));

            GrrTsCompilationResult result = new GrrTsCompiler().compile(
                    files.get(entryKey),
                    files,
                    entryKey,
                    Map.of()
            );

            for (var diagnostic : result.diagnostics()) {
                console.appendLine(
                        "[grrts] " + diagnostic.file() + ":"
                                + diagnostic.line() + ":"
                                + diagnostic.column() + ": "
                                + diagnostic.message()
                );

                if (diagnostic.fixHint() != null
                        && !diagnostic.fixHint().isBlank()) {
                    console.appendLine("         "
                            + diagnostic.fixHint());
                }
            }

            if (!result.success()) {
                console.appendLine(
                        "[build] FAILED: GRR-TS compilation failed"
                );
                return;
            }

            Path generated = GrrTsProject.generatedSource(
                    projectRoot, source
            );
            Files.createDirectories(generated.getParent());
            Files.writeString(generated, result.assembly());

            Path output = assembler.assembleInto(
                    generated, generated.getParent()
            );

            explorer.refresh();
            console.appendLine("[build] OK " + output);

        } catch (IOException | RuntimeException e) {
            console.appendLine("[build] FAILED: " + e.getMessage());
        }
    }

    private void uploadCurrentFile() {
        String port = device.getPortName();

        if (!device.isConnected() || port == null) {
            JOptionPane.showMessageDialog(
                    this,
                    "No device connected. Press Reload Device.",
                    "Upload",
                    JOptionPane.INFORMATION_MESSAGE
            );
            return;
        }

        Path projectRoot = explorer.getRootPath();
        EditorTab tab = editor.getCurrentTab();

        if (projectRoot == null) {
            if (tab != null) {
                projectRoot = tab.getFilePath().getParent();
            } else {
                JOptionPane.showMessageDialog(
                        this,
                        "Open a project folder to upload.",
                        "Upload",
                        JOptionPane.INFORMATION_MESSAGE
                );
                return;
            }
        }

        List<Path> images;

        try {
            images = findObjectFiles(projectRoot);
        } catch (IOException | UncheckedIOException | SecurityException e) {
            JOptionPane.showMessageDialog(
                    this,
                    "Could not scan the project: " + e.getMessage(),
                    "Upload",
                    JOptionPane.ERROR_MESSAGE
            );
            return;
        }

        if (images.isEmpty()) {
            JOptionPane.showMessageDialog(
                    this,
                    "No .grr.o files found. Build a .grr or .grrts file first.",
                    "Upload",
                    JOptionPane.INFORMATION_MESSAGE
            );
            return;
        }

        Path image = images.size() == 1
                ? images.get(0)
                : chooseImage(projectRoot, images);

        if (image == null) return;

        // The uploader needs exclusive access to the serial port.
        device.disconnect();

        ribbon.setDeviceStatus("Uploading " + image.getFileName() + "…");
        console.appendLine("> upload " + image + " via " + port);

        Thread thread = new Thread(() -> {
            String status;

            try {
                uploader.upload(port, image, console::appendLine);

                status = "Upload verified";

            } catch (IOException e) {
                status = "Upload failed";
                console.appendLine("[upload] FAILED: " + e.getMessage());
            }

            String finalStatus = status;

            SwingUtilities.invokeLater(() -> {
                ribbon.setDeviceStatus(finalStatus);
                detectDevice();
            });
        }, "grr-upload");

        thread.setDaemon(true);
        thread.start();
    }

    private void restartRuntime() {
        String port = device.getPortName();

        if (!device.isConnected() || port == null) {
            JOptionPane.showMessageDialog(
                    this,
                    "No device connected. Press Reload Device.",
                    "Restart",
                    JOptionPane.INFORMATION_MESSAGE
            );
            return;
        }

        console.appendLine("> restart " + port);
        ribbon.setDeviceStatus("Restarting…");

        Thread thread = new Thread(() -> {
            String status;

            try {
                device.restart();
                status = "Restarted";
                console.appendLine("[restart] OK");
            } catch (IOException e) {
                status = "Restart failed";
                console.appendLine("[restart] FAILED: " + e.getMessage());
            }

            String finalStatus = status;

            SwingUtilities.invokeLater(() -> {
                ribbon.setDeviceStatus(finalStatus);
            });
        }, "grr-restart");

        thread.setDaemon(true);
        thread.start();
    }

    private Path chooseImage(Path projectRoot, List<Path> images) {
        JList<Path> list = new JList<>(images.toArray(new Path[0]));

        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setVisibleRowCount(Math.min(images.size(), 12));

        Path preferred = preferredImage(projectRoot, images);
        int index = preferred != null ? images.indexOf(preferred) : 0;

        list.setSelectedIndex(Math.max(index, 0));

        list.setCellRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(
                    JList<?> source,
                    Object value,
                    int index,
                    boolean selected,
                    boolean focus
            ) {
                super.getListCellRendererComponent(
                        source, value, index, selected, focus
                );

                Path path = (Path) value;

                setText(projectRoot.relativize(path).toString());
                setToolTipText(path.toString());

                return this;
            }
        });

        JScrollPane scroll = new JScrollPane(list);
        scroll.setPreferredSize(new Dimension(520, 240));

        JPanel panel = new JPanel(new BorderLayout(0, 8));
        panel.add(
                new JLabel(
                        "Multiple .grr.o images found. Select one to upload:"
                ),
                BorderLayout.NORTH
        );
        panel.add(scroll, BorderLayout.CENTER);

        int result = JOptionPane.showConfirmDialog(
                this,
                panel,
                "Upload Image",
                JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.PLAIN_MESSAGE
        );

        return result == JOptionPane.OK_OPTION
                ? list.getSelectedValue()
                : null;
    }

    private Path preferredImage(Path projectRoot, List<Path> images) {
        EditorTab tab = editor.getCurrentTab();

        if (tab == null) return null;

        String fileName = tab.getFilePath().getFileName().toString();
        Path candidate;

        if (fileName.endsWith(".grrts")) {
            candidate = GrrTsProject.generatedObject(
                    projectRoot, tab.getFilePath()
            );
        } else if (fileName.endsWith(".grr")) {
            candidate = projectRoot.resolve("bin")
                    .resolve(GrrAssembler.objectName(fileName));
        } else {
            return null;
        }

        candidate = candidate.toAbsolutePath().normalize();
        return images.contains(candidate) ? candidate : null;
    }

    private static List<Path> findObjectFiles(Path projectRoot)
            throws IOException {
        try (Stream<Path> paths = Files.walk(projectRoot)) {
            return paths
                    .filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString()
                            .endsWith(".grr.o"))
                    .map(path -> path.toAbsolutePath().normalize())
                    .sorted(Comparator.comparing(Path::toString))
                    .collect(Collectors.toList());
        }
    }

    public void openFolder(Path path) {
        explorer.openDirectory(path);

        Path root = explorer.getRootPath();

        if (root == null) return;

        recentProjects.add(root);

        String name = root.getFileName() != null
                ? root.getFileName().toString()
                : root.toString();

        setTitle(name + " - GRRVM Studio");
    }

    private Path chooseFolder(String title, String approveText) {
        JFileChooser chooser = new JFileChooser();

        chooser.setDialogTitle(title);
        chooser.setFileSelectionMode(
                JFileChooser.DIRECTORIES_ONLY
        );
        chooser.setAcceptAllFileFilterUsed(false);
        chooser.setApproveButtonText(approveText);

        if (explorer.getRootPath() != null) {
            chooser.setCurrentDirectory(
                    explorer.getRootPath().toFile()
            );
        }

        int result = chooser.showDialog(this, approveText);

        return result == JFileChooser.APPROVE_OPTION
                ? chooser.getSelectedFile().toPath()
                : null;
    }

    private void showError(String title, Exception e) {
        JOptionPane.showMessageDialog(
                this,
                e.getMessage(),
                title,
                JOptionPane.ERROR_MESSAGE
        );
    }
}
