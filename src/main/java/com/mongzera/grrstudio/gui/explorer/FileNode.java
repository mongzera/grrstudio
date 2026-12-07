package com.mongzera.grrstudio.gui.explorer;

import javax.swing.tree.DefaultMutableTreeNode;
import java.nio.file.Path;
import java.nio.file.Files;

public class FileNode extends DefaultMutableTreeNode {

    private final Path path;
    private boolean loaded = false;

    public FileNode(Path path) {
        super(path);

        this.path = path;
        setAllowsChildren(Files.isDirectory(path));
    }

    public Path getFilePath() {
        return path;
    }

    public boolean isDirectory() {
        return Files.isDirectory(path);
    }

    public boolean isLoaded() {
        return loaded;
    }

    public void setLoaded(boolean loaded) {
        this.loaded = loaded;
    }

    @Override
    public String toString() {
        Path name = path.getFileName();

        return name != null
                ? name.toString()
                : path.toString();
    }
}
