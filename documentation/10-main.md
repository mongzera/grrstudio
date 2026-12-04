# Main

`com.mongzera.grrstudio.Main` is the application entry point.

## Behavior

1. Runs on the Swing event dispatch thread via `SwingUtilities.invokeLater`.
2. Installs the `FlatDarculaLaf` look and feel.
3. Creates `GrrWindow` and makes it visible.
4. Calls `GrrWindow.startSession()`, which restores the last project (or shows
   the startup dialog) and begins device detection.

Starting the session after `setVisible(true)` lets the modal startup dialog
center on an already-displayed main window.
