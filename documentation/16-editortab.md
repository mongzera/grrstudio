# EditorTab

`com.mongzera.grrstudio.gui.editor.EditorTab` is one open file: an
`RSyntaxTextArea` inside an `RTextScrollPane` with line numbers.

## Loading

The constructor reads the file with `Files.readString`, stores that content as
`savedContent`, creates the text area, applies the configuration, sets the
initial text, discards undo history, and moves the caret to the start.

## Editor configuration

- Syntax style selected by extension (see below).
- Code folding, anti-aliasing, auto-indent, bracket matching, and mark
  occurrences enabled.
- Tab size 4 with tabs emulated as spaces.
- Dark theme loaded from RSyntaxTextArea's `/themes/dark.xml`.
- Monospaced 14 pt font.

## Syntax styles

| Extension | Style |
| --- | --- |
| `.ts` | JavaScript |
| `.json` | JSON |
| `.c`, `.h` | C |
| `.grr` | GRR assembly (custom token maker) |
| anything else | Plain text |

## Saving and dirty state

- `save()` writes the text area contents with `Files.writeString` and updates
  `savedContent`.
- `isDirty()` compares `savedContent` with the current text.
- `getContent()` returns the current text; `getTextArea()` exposes the
  RSyntaxTextArea for undo/redo and focus.

`getFilePath()` and `getFileName()` expose the backing path and file name.
`updatePath(Path)` replaces the backing path after a rename or move and
reapplies the syntax style for the new extension.
