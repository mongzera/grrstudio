package com.mongzera.grrstudio.gui.explorer;

import javax.swing.*;
import javax.swing.TransferHandler.TransferSupport;
import javax.swing.tree.*;
import javax.swing.event.*;

import java.awt.*;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import java.awt.event.*;
import java.nio.file.*;
import java.io.File;
import java.io.IOException;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.stream.Stream;

public class Explorer extends JPanel {

    private final JTree tree;
    private final DefaultTreeModel model;

    private Path rootPath;

    private Consumer<Path> onFileOpen = path -> {};
    private BiConsumer<Path, Path> onFileRenamed = (from, to) -> {};

    public Explorer() {
        super(new BorderLayout());

        model = new DefaultTreeModel(
                new DefaultMutableTreeNode("No project"),
                true
        );

        tree = new JTree(model);

        configureTree();
        registerListeners();

        add(createHeader(), BorderLayout.NORTH);
        add(new JScrollPane(tree), BorderLayout.CENTER);
    }

    private void configureTree() {
        tree.setRootVisible(true);
        tree.setShowsRootHandles(true);

        tree.setRowHeight(24);

        tree.getSelectionModel().setSelectionMode(
                TreeSelectionModel.SINGLE_TREE_SELECTION
        );

        if (!GraphicsEnvironment.isHeadless()) {
            tree.setDragEnabled(true);
            tree.setDropMode(DropMode.ON);
            tree.setTransferHandler(new FileTransferHandler());
        }
    }

    private JPanel createHeader() {
        JPanel header = new JPanel(new BorderLayout());

        JLabel title = new JLabel("EXPLORER");

        title.setBorder(
                BorderFactory.createEmptyBorder(8, 8, 8, 8)
        );

        JPanel actions = new JPanel(
                new FlowLayout(FlowLayout.RIGHT, 2, 2)
        );

        JButton newFile = new JButton("+F");
        JButton newFolder = new JButton("+D");
        JButton refresh = new JButton("↻");

        newFile.setToolTipText("New File");
        newFolder.setToolTipText("New Folder");
        refresh.setToolTipText("Refresh Explorer");

        newFile.addActionListener(e -> createFile());
        newFolder.addActionListener(e -> createFolder());
        refresh.addActionListener(e -> refresh());

        actions.add(newFile);
        actions.add(newFolder);
        actions.add(refresh);

        header.add(title, BorderLayout.WEST);
        header.add(actions, BorderLayout.EAST);

        return header;
    }

    // ==========================
    // Project management
    // ==========================

    public void openDirectory(Path path) {
        path = path.toAbsolutePath().normalize();

        if (!Files.isDirectory(path)) {
            showError("Invalid project directory.");
            return;
        }

        rootPath = path;

        FileNode root = new FileNode(path);

        model.setRoot(root);

        loadChildren(root);

        tree.expandPath(new TreePath(root.getPath()));
    }

    public void refresh() {
        if (rootPath != null) {
            openDirectory(rootPath);
        }
    }

    public Path getRootPath() {
        return rootPath;
    }

    // ==========================
    // Directory loading
    // ==========================

    private void loadChildren(FileNode node) {
        if (!node.isDirectory() || node.isLoaded()) {
            return;
        }

        try (Stream<Path> paths = Files.list(node.getFilePath())) {

            java.util.List<Path> children = paths
                    .sorted(
                            Comparator
                                    .comparing((Path p) ->
                                            !Files.isDirectory(p))
                                    .thenComparing(p ->
                                                    p.getFileName().toString(),
                                            String.CASE_INSENSITIVE_ORDER)
                    )
                    .collect(
                            java.util.stream.Collectors.toList()
                    );

            node.removeAllChildren();

            for (Path path : children) {
                node.add(new FileNode(path));
            }

            node.setLoaded(true);
            model.nodeStructureChanged(node);

        } catch (IOException | SecurityException e) {
            showError(e.getMessage());
        }
    }

    // ==========================
    // Event listeners
    // ==========================

    private void registerListeners() {

        tree.addTreeWillExpandListener(
                new TreeWillExpandListener() {

                    @Override
                    public void treeWillExpand(
                            TreeExpansionEvent event) {

                        Object node = event.getPath()
                                .getLastPathComponent();

                        if (node instanceof FileNode) {
                            loadChildren((FileNode) node);
                        }
                    }

                    @Override
                    public void treeWillCollapse(
                            TreeExpansionEvent event) {
                    }
                });

        tree.addMouseListener(new MouseAdapter() {

            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 &&
                        SwingUtilities.isLeftMouseButton(e)) {

                    TreePath path = tree.getPathForLocation(
                            e.getX(),
                            e.getY()
                    );

                    if (path == null) return;

                    Object selected =
                            path.getLastPathComponent();

                    if (selected instanceof FileNode) {
                        FileNode node = (FileNode) selected;

                        if (Files.isRegularFile(node.getFilePath())) {
                            onFileOpen.accept(node.getFilePath());
                        }
                    }
                }
            }

            @Override
            public void mousePressed(MouseEvent e) {
                handlePopup(e);
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                handlePopup(e);
            }
        });

        tree.getInputMap().put(
                KeyStroke.getKeyStroke("ENTER"),
                "openFile"
        );

        tree.getActionMap().put(
                "openFile",
                new AbstractAction() {
                    @Override
                    public void actionPerformed(ActionEvent e) {
                        openSelectedFile();
                    }
                });
    }

    public void setOnFileOpen(Consumer<Path> callback) {
        onFileOpen = callback;
    }

    public void setOnFileRenamed(BiConsumer<Path, Path> callback) {
        onFileRenamed = callback;
    }

    private void openSelectedFile() {
        FileNode node = getSelectedNode();

        if (node != null &&
                Files.isRegularFile(node.getFilePath())) {

            onFileOpen.accept(node.getFilePath());
        }
    }

    // ==========================
    // Context menu
    // ==========================

    private void handlePopup(MouseEvent e) {
        if (!e.isPopupTrigger()) return;

        TreePath path = tree.getPathForLocation(
                e.getX(),
                e.getY()
        );

        if (path == null) {
            tree.clearSelection();
        } else {
            tree.setSelectionPath(path);
        }

        createContextMenu().show(
                tree,
                e.getX(),
                e.getY()
        );
    }

    private JPopupMenu createContextMenu() {
        JPopupMenu menu = new JPopupMenu();

        FileNode node = getSelectedNode();

        if (node != null && !node.isDirectory()) {
            JMenuItem open = new JMenuItem("Open");

            open.addActionListener(
                    e -> openSelectedFile()
            );

            menu.add(open);
            menu.addSeparator();
        }

        JMenuItem newFile = new JMenuItem("New File");
        JMenuItem newFolder = new JMenuItem("New Folder");
        JMenuItem rename = new JMenuItem("Rename");
        JMenuItem delete = new JMenuItem("Delete");
        JMenuItem refresh = new JMenuItem("Refresh");

        newFile.addActionListener(e -> createFile());
        newFolder.addActionListener(e -> createFolder());
        rename.addActionListener(e -> renameSelected());
        delete.addActionListener(e -> deleteSelected());
        refresh.addActionListener(e -> refresh());

        boolean hasProject = rootPath != null;

        boolean editable = node != null &&
                !node.getFilePath().equals(rootPath);

        newFile.setEnabled(hasProject);
        newFolder.setEnabled(hasProject);

        rename.setEnabled(editable);
        delete.setEnabled(editable);

        menu.add(newFile);
        menu.add(newFolder);

        menu.addSeparator();

        menu.add(rename);
        menu.add(delete);

        menu.addSeparator();
        menu.add(refresh);

        return menu;
    }

    // ==========================
    // File operations
    // ==========================

    public void createFile() {
        Path directory = getTargetDirectory();

        if (directory == null) return;

        String name = JOptionPane.showInputDialog(
                this,
                "File name:"
        );

        if (name == null) return;

        try {
            Path file = resolveChild(directory, name);

            Files.createFile(file);

            refreshDirectory(directory);

            onFileOpen.accept(file);

        } catch (IOException | IllegalArgumentException e) {
            showError(e.getMessage());
        }
    }

    public void createFolder() {
        Path directory = getTargetDirectory();

        if (directory == null) return;

        String name = JOptionPane.showInputDialog(
                this,
                "Folder name:"
        );

        if (name == null) return;

        try {
            Path folder = resolveChild(directory, name);

            Files.createDirectory(folder);

            refreshDirectory(directory);

        } catch (IOException | IllegalArgumentException e) {
            showError(e.getMessage());
        }
    }

    public void renameSelected() {
        FileNode node = getSelectedNode();

        if (node == null ||
                node.getFilePath().equals(rootPath)) {
            return;
        }

        Path oldPath = node.getFilePath();

        String name = JOptionPane.showInputDialog(
                this,
                "New name:",
                oldPath.getFileName().toString()
        );

        if (name == null) return;

        try {
            Path newPath = resolveChild(
                    oldPath.getParent(),
                    name
            );

            if (oldPath.equals(newPath)) return;

            Files.move(oldPath, newPath);

            onFileRenamed.accept(oldPath, newPath);

            refreshDirectory(oldPath.getParent());

        } catch (IOException | IllegalArgumentException e) {
            showError(e.getMessage());
        }
    }

    public void deleteSelected() {
        FileNode node = getSelectedNode();

        if (node == null ||
                node.getFilePath().equals(rootPath)) {
            return;
        }

        Path path = node.getFilePath();
        boolean hasContents = hasContents(path);

        int result = JOptionPane.showConfirmDialog(
                this,
                "Delete " + node + "?",
                "Confirm Delete",
                JOptionPane.YES_NO_OPTION,
                JOptionPane.WARNING_MESSAGE
        );

        if (result != JOptionPane.YES_OPTION) {
            return;
        }

        if (hasContents) {
            int contents = JOptionPane.showConfirmDialog(
                    this,
                    "This folder contains files.\n"
                            + "Delete all of its contents as well?",
                    "Confirm Recursive Delete",
                    JOptionPane.YES_NO_OPTION,
                    JOptionPane.WARNING_MESSAGE
            );

            if (contents != JOptionPane.YES_OPTION) {
                return;
            }
        }

        try {
            if (hasContents) {
                deleteRecursively(path);
            } else {
                Files.delete(path);
            }

            refreshDirectory(path.getParent());

        } catch (IOException e) {
            showError(e.getMessage());
        }
    }

    private static boolean hasContents(Path path) {
        if (Files.isSymbolicLink(path) || !Files.isDirectory(path)) {
            return false;
        }

        try (Stream<Path> children = Files.list(path)) {
            return children.findAny().isPresent();
        } catch (IOException e) {
            return false;
        }
    }

    private static void deleteRecursively(Path path) throws IOException {
        if (!Files.isSymbolicLink(path) && Files.isDirectory(path)) {
            try (Stream<Path> children = Files.list(path)) {
                for (Path child : children.toList()) {
                    deleteRecursively(child);
                }
            }
        }

        Files.delete(path);
    }

    // ==========================
    // Drag and drop
    // ==========================

    private final class FileTransferHandler extends TransferHandler {

        @Override
        protected Transferable createTransferable(JComponent component) {
            FileNode node = getSelectedNode();

            if (node == null || node.getFilePath().equals(rootPath)) {
                return null;
            }

            Path path = node.getFilePath();

            return new Transferable() {
                @Override
                public DataFlavor[] getTransferDataFlavors() {
                    return new DataFlavor[]{DataFlavor.javaFileListFlavor};
                }

                @Override
                public boolean isDataFlavorSupported(DataFlavor flavor) {
                    return DataFlavor.javaFileListFlavor.equals(flavor);
                }

                @Override
                public Object getTransferData(DataFlavor flavor) {
                    return List.of(path.toFile());
                }
            };
        }

        @Override
        public int getSourceActions(JComponent component) {
            return MOVE;
        }

        @Override
        public boolean canImport(TransferSupport support) {
            if (!support.isDrop()
                    || !support.isDataFlavorSupported(
                            DataFlavor.javaFileListFlavor)) {
                return false;
            }

            Path target = getDropDirectory(support);

            if (target == null) return false;

            try {
                List<?> items = (List<?>) support.getTransferable()
                        .getTransferData(DataFlavor.javaFileListFlavor);

                if (items.isEmpty()) return false;

                for (Object item : items) {
                    Path source = ((File) item).toPath();

                    if (!isMovable(source, target)) return false;
                }

                return true;

            } catch (Exception e) {
                return false;
            }
        }

        @Override
        public boolean importData(TransferSupport support) {
            if (!canImport(support)) return false;

            Path target = getDropDirectory(support);

            if (target == null) return false;

            try {
                List<?> items = (List<?>) support.getTransferable()
                        .getTransferData(DataFlavor.javaFileListFlavor);

                Set<Path> directories = new LinkedHashSet<>();
                directories.add(target);

                boolean moved = false;

                for (Object item : items) {
                    Path source = ((File) item).toPath()
                            .toAbsolutePath()
                            .normalize();

                    Path destination = target.resolve(source.getFileName());

                    if (Files.exists(destination)) {
                        showError("Already exists: " + destination);
                        continue;
                    }

                    try {
                        Files.move(source, destination);

                        onFileRenamed.accept(source, destination);

                        if (source.getParent() != null) {
                            directories.add(source.getParent());
                        }

                        moved = true;

                    } catch (IOException | IllegalArgumentException e) {
                        showError(e.getMessage());
                    }
                }

                for (Path directory : directories) {
                    refreshDirectory(directory);
                }

                return moved;

            } catch (Exception e) {
                showError(e.getMessage());
                return false;
            }
        }
    }

    private Path getDropDirectory(TransferSupport support) {
        if (rootPath == null) return null;

        if (!(support.getDropLocation() instanceof JTree.DropLocation location)) {
            return null;
        }

        TreePath path = location.getPath();

        if (path == null) return rootPath;

        Object node = path.getLastPathComponent();

        if (!(node instanceof FileNode fileNode)) return null;

        return fileNode.isDirectory()
                ? fileNode.getFilePath()
                : fileNode.getFilePath().getParent();
    }

    private boolean isMovable(Path source, Path target) {
        if (rootPath == null) return false;

        Path root = rootPath.toAbsolutePath().normalize();
        Path from = source.toAbsolutePath().normalize();
        Path to = target.toAbsolutePath().normalize();

        if (from.equals(root) || !from.startsWith(root)) return false;
        if (!to.startsWith(root)) return false;
        if (from.equals(to)) return false;

        if (from.getParent() != null && from.getParent().equals(to)) {
            return false;
        }

        return !Files.isDirectory(from) || !to.startsWith(from);
    }

    // ==========================
    // Utility methods
    // ==========================

    private FileNode getSelectedNode() {
        Object selected =
                tree.getLastSelectedPathComponent();

        return selected instanceof FileNode
                ? (FileNode) selected
                : null;
    }

    private Path getTargetDirectory() {
        FileNode selected = getSelectedNode();

        if (selected == null) {
            return rootPath;
        }

        return selected.isDirectory()
                ? selected.getFilePath()
                : selected.getFilePath().getParent();
    }

    private Path resolveChild(Path directory, String name) {
        name = name.trim();

        if (name.isEmpty() ||
                name.equals(".") ||
                name.equals("..") ||
                name.contains("/") ||
                name.contains("\\")) {

            throw new IllegalArgumentException(
                    "Invalid file or folder name."
            );
        }

        Path child = Path.of(name);

        if (child.isAbsolute() ||
                child.getNameCount() != 1 ||
                child.getRoot() != null) {

            throw new IllegalArgumentException(
                    "Invalid file or folder name."
            );
        }

        return directory.resolve(child);
    }

    private void refreshDirectory(Path directory) {
        Object root = model.getRoot();

        if (!(root instanceof FileNode)) return;

        FileNode node = findNode(
                (FileNode) root,
                directory
        );

        if (node != null) {
            node.setLoaded(false);

            loadChildren(node);

            tree.expandPath(
                    new TreePath(node.getRoot())
            );
        }
    }

    private FileNode findNode(FileNode node, Path path) {
        if (node.getFilePath().equals(path)) {
            return node;
        }

        for (int i = 0; i < node.getChildCount(); i++) {
            FileNode child = (FileNode) node.getChildAt(i);

            FileNode result = findNode(child, path);

            if (result != null) {
                return result;
            }
        }

        return null;
    }

    private void showError(String message) {
        JOptionPane.showMessageDialog(
                this,
                message,
                "Explorer Error",
                JOptionPane.ERROR_MESSAGE
        );
    }
}