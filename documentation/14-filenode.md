# FileNode

`com.mongzera.grrstudio.gui.explorer.FileNode` is a `DefaultMutableTreeNode`
that represents one filesystem entry.

## API

| Member | Description |
| --- | --- |
| `FileNode(Path)` | Stores the path and sets `allowsChildren` based on whether it is a directory |
| `getFilePath()` | Returns the backing `Path` |
| `isDirectory()` | Queries `Files.isDirectory(path)` (not cached) |
| `isLoaded()` / `setLoaded(boolean)` | Tracks whether children have been read |
| `toString()` | Returns the file name, or the full path when there is no name (filesystem root) |

`Explorer` uses `isLoaded` to avoid repeated directory listings and clears it
when the directory contents change.
