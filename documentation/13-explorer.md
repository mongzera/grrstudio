# Explorer

`com.mongzera.grrstudio.gui.explorer.Explorer` is the project file tree. It
extends `JPanel` and wraps a `JTree` backed by `DefaultTreeModel`.

## Tree loading

- `openDirectory(Path)` normalizes and validates the directory, creates a
  `FileNode` root, and loads its children.
- Children are listed lazily when a directory node is expanded.
- Sorting places directories first, then names case-insensitively.
- Loaded state is tracked on each `FileNode` to avoid re-reading directories.
- `refresh()` reloads the current root.

## Opening files

- Double-clicking a regular file, or selecting it and pressing Enter, invokes
  the `onFileOpen` consumer (wired to the editor).
- `setOnFileOpen(Consumer<Path>)` installs the callback.

## Header actions

The header contains **+F** (new file), **+D** (new folder), and **↻** (refresh)
buttons.

## Context menu

- **Open** — for regular files only.
- **New File** / **New Folder** — enabled when a project is open.
- **Rename** / **Delete** — enabled for nodes other than the project root.
- **Refresh** — reloads the project root.

## File operations

- `createFile()` asks for a name, creates the file, refreshes its directory, and
  opens it in the editor.
- `createFolder()` asks for a name and creates a directory.
- `renameSelected()` asks for a new name, moves the node, and notifies the
  editor through `onFileRenamed` so open tabs pick up the new name.
- `deleteSelected()` confirms, then deletes a file or empty directory. Non-empty
  directories produce a clear error.
- Names are validated by `resolveChild`: trimmed, non-empty, not `.` or `..`,
  no `/` or `\`, not absolute, and exactly one path element.

Mutation methods locate the affected directory node with `findNode`, mark it
unloaded, reload its children, and expand it.

## Moving files with drag and drop

The tree accepts internal drags using `DataFlavor.javaFileListFlavor` and
`DropMode.ON`. Dropping a node onto a directory moves it there with
`Files.move`; dropping onto a file targets that file's parent. Both the source
and destination directories are refreshed, and `onFileRenamed` updates any tab
that was showing a moved file.

A move is rejected when:

- the source is the project root or lies outside the project;
- the destination lies outside the project;
- the destination is the source itself or one of its descendants;
- the source is already in the destination directory;
- the destination already contains an entry with the same name.

`setOnFileRenamed(BiConsumer<Path, Path>)` installs the callback with the old and
new paths. The drag handler is disabled automatically in headless environments.

## Errors

`IOException` and `SecurityException` during listing and file operations are
shown in an "Explorer Error" message dialog.
