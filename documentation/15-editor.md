# Editor

`com.mongzera.grrstudio.gui.editor.Editor` is the tabbed editor container. It
extends `JPanel` around a `JTabbedPane` with scrollable tabs.

## Open files

- `openFile(Path)` resolves the path with `toRealPath()`, which both normalizes
  it and rejects missing files.
- `openFiles` maps real paths to `EditorTab` instances, so opening the same file
  twice selects the existing tab instead of creating a duplicate.
- New tabs get a custom header (file name plus a `×` button), a tooltip with the
  full path, and a document listener that updates the dirty marker.
- Syntax style selection: `.grr` uses `GrrTokenMaker`, `.grrts` uses
  `GrrTsTokenMaker`, `.ts` remains JavaScript, and other extensions fall back
  to plain text/JSON/C as before.

## Rename and move synchronization

`onFileRenamed(Path oldPath, Path newPath)` keeps tabs consistent when files or
folders are renamed or moved in the explorer:

- exact matches update the tab's path and header;
- tabs below a moved directory are remapped with
  `newPath.resolve(oldPath.relativize(filePath))`;
- `openFiles` keys are replaced so reopening the new path selects the existing
  tab instead of creating a duplicate;
- the tab tooltip is updated to the new path and the syntax style is reapplied,
  so renaming a file to or from `.grr` changes highlighting immediately.

`GrrWindow` wires this to the explorer's rename and drag-and-drop move callback.

## Dirty state and closing

- Each tab compares its current text with the last saved content.
- Dirty tabs show ` *` after the file name.
- `closeFile(tab)` prompts Save / Don't Save / Cancel. Cancel or closing the
  prompt keeps the tab open; a failed save also keeps it open.
- `closeCurrentFile()` closes the selected tab.

## Saving

- `saveCurrentFile()` saves the selected tab.
- `saveFile(tab)` writes the tab and refreshes its title.
- `saveAll()` saves every open tab.
- Save failures are shown in an "Editor Error" dialog.

## Key bindings

Registered when the editor is an ancestor of the focused component:

| Key | Action |
| --- | --- |
| Ctrl+S | Save current file |
| Ctrl+Shift+S | Save all |
| Ctrl+W | Close current file |

`getCurrentTab()` returns the selected `EditorTab` or `null`.
