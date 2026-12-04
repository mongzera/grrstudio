# GrrWindow

`com.mongzera.grrstudio.gui.GrrWindow` is the main `JFrame` and the wiring point
between the UI panels, the assembler, the uploader, and the device connection.

## Layout

- **North:** `Ribbon` (menu bar, toolbar, device status).
- **Center:** a vertical `JSplitPane`:
  - top: horizontal split with `Explorer` on the left and `Editor` on the right;
  - bottom: `ConsolePanel`, resizable and with a minimum height of 80 px.

The horizontal divider starts at 240 px, the vertical divider at 540 px.

## Startup

`startSession()` restores the most recent valid project from `RecentProjects`.
If none exists, `StartupDialog` offers **Create Project** or **Open Project**.
Device detection then starts in the background.

## Project operations

- **Open File** chooses a single file and opens it in `Editor`; the chooser
  starts in the project root when one is open.
- **Open Folder** chooses a directory, loads it into `Explorer`, records it in
  `RecentProjects`, and updates the title to `<folder> - GRRVM Studio`.
- **Create Project** chooses a parent folder, asks for a name (rejecting empty,
  `.`, `..`, and path separators), creates the directory with
  `Files.createDirectories`, and opens it.

## Build

`buildCurrentFile()` accepts a current editor tab ending in `.grr` or
`.grrts`.

For `.grr`:

1. Saves the tab if dirty; aborts when saving fails.
2. Resolves the project root from the explorer, falling back to the source
   file's parent.
3. Calls `GrrAssembler.assemble(source, projectRoot)`.
4. Refreshes the explorer and logs the result to the console:

   ```
   > build main.grr
   [build] OK /path/to/project/bin/main.grr.o
   ```

For `.grrts`, `buildGrrTs()` loads the project, runs `GrrTsCompiler`, logs
`[grrts] file:line:column` diagnostics, writes
`<project>/bin/grrts/<name>.grr`, and assembles it into
`<project>/bin/grrts/<name>.grr.o` with `GrrAssembler.assembleInto`. This keeps
GRR-TS artifacts separate from the normal `bin` namespace.

Assembler and compiler failures are logged as
`[build] FAILED: <message>`.

## Upload

`uploadCurrentFile()`:

1. Requires a connected device and captures its port name.
2. Determines the project root from the explorer, falling back to the current
   tab's parent.
3. Scans the whole project recursively for `.grr.o` files, sorted by path:

   - no images: the user is told to build first;
   - one image: it is used automatically;
   - several images: a single-selection picker lists project-relative paths.
     When the current tab is a `.grr` file, its
     `<project>/bin/<name>.grr.o` is preselected. Cancelling aborts.

4. Closes the Java serial connection so the uploader has exclusive port access.
5. Runs `GrrUploader.upload(port, image, console::appendLine)` on a background
   thread, logging the chosen image and progress to the console.
6. Sets the device status to `Upload verified` or `Upload failed` and re-runs
   detection to reconnect.

Upload does not assemble implicitly; it only sends an existing object file.
Because the picker searches the entire project, images outside `bin` (for
example an older build in another directory) can also be selected.

## Device status

`detectDevice()` runs detection on a daemon thread, logs
`[device] connected: <port>` / `[device] no RP2040 found` / errors, and updates
the ribbon status (`Detecting device…`, `Connected: <port>`, `Disconnected`,
`Connection failed: ...`).

The serial connection is closed in a window-closing listener, releasing the
port on exit.

## Other wiring

- Explorer double-click/Enter opens files in the editor.
- Explorer rename and drag-and-drop move fire `Editor.onFileRenamed`, which
  remaps open tabs and their titles to the new paths.
- Ribbon New File delegates to `Explorer.createFile`.
- Save / Save All / Close File delegate to `Editor`.
- Undo / Redo call `undoLastAction` / `redoLastAction` on the current tab.
- **Reload Device** re-runs `detectDevice()`.
