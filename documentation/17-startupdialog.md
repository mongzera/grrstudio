# StartupDialog

`com.mongzera.grrstudio.gui.StartupDialog` is a modal `JDialog` shown at
startup when no recent project can be restored.

## Behavior

- Displays the title "GRRVM Studio" and a short message explaining that no
  recent project was found.
- **Create Project…** returns `Choice.CREATE`.
- **Open Project…** returns `Choice.OPEN`.
- Escape, the window close button, or dismissing the dialog returns
  `Choice.NONE`.
- `StartupDialog.show(JFrame owner)` blocks until the dialog is disposed and
  returns the selected choice.

The dialog is non-resizable and centered on the owner. The caller (`GrrWindow`)
performs the actual folder chooser and project creation/opening.
