# Ribbon

`com.mongzera.grrstudio.gui.Ribbon` is a `JPanel` containing the menu bar and
toolbar. It is a view-only component: every action is exposed as a settable
`Runnable` whose default is a no-op.

## Menus and shortcuts

| Menu | Item | Shortcut | Callback |
| --- | --- | --- | --- |
| File | New File | Ctrl+N | `onNewFile` |
| File | Open File | Ctrl+O | `onOpenFile` |
| File | Open Folder | Ctrl+Shift+O | `onOpenFolder` |
| File | Save | Ctrl+S | `onSave` |
| File | Save All | Ctrl+Shift+S | `onSaveAll` |
| File | Close File | Ctrl+W | `onCloseFile` |
| Edit | Undo | Ctrl+Z | `onUndo` |
| Edit | Redo | Ctrl+Y | `onRedo` |
| Edit | Find | Ctrl+F | `onFind` (not wired) |
| Edit | Replace | Ctrl+H | `onReplace` (not wired) |
| Build | Build Project | Ctrl+B | `onBuild` |
| Build | Upload | Ctrl+U | `onUpload` |
| Build | Run | F5 | `onRun` (not wired) |
| Build | Stop | Shift+F5 | `onStop` (not wired) |

## Toolbar

Buttons: New, Open Folder, Save, Save All, Build, Upload, Run, Stop, then
**Reload Device** and the device status label. Run and Stop are present but have
no wired callbacks yet.

Each toolbar button has a 16×16 icon drawn by `RibbonIcons` with Java2D, so no
image resources are needed and the icons scale cleanly with HiDPI rendering:

| Button | Icon |
| --- | --- |
| New | page outline with a blue plus |
| Open Folder | amber folder |
| Save | blue floppy disk |
| Save All | two overlapping floppy disks |
| Build | amber hammer |
| Upload | green upward arrow above a tray |
| Run | green play triangle |
| Stop | red rounded square |
| Reload Device | grey circular arrow |

## Device status

- `setDeviceStatus(String)` updates the label at the right edge.
- `setOnReloadDevice(Runnable)` handles the Reload Device button, which rescans
  serial ports and reconnects.
