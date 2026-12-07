# Overview

GRRVM Studio is a Java 21 Swing desktop IDE for GRR/GRRVM projects targeting
RP2040-based boards. It provides project browsing, a code editor, assembling
`.grr` sources, uploading the resulting object files, and a console for
device/UART output.

## Features

- Project explorer with lazy tree loading and create/rename/delete operations.
- Tabbed editor based on RSyntaxTextArea with separate `.grr` and `.grrts`
  syntax highlighting, dirty tracking, and save/close prompts.
- Recent-project persistence: the last valid project reopens on startup; when
  none exists, a modal offers Create Project or Open Project.
- Build the current `.grr` file into `<project>/bin/<name>.grr.o` using the
  bundled `lib/grrasm.jar` assembler.
- Compile the TypeScript-like GRR-TS language (`.grrts`) with the Java port of
  the web compiler, then assemble it into `<project>/bin/grrts/<name>.grr.o`.
  The `.grr` language, tokenizer, and output path are unchanged.
- Upload a built image to the device using the `grr-upload v1` protocol,
  implemented directly in Java over jSerialComm.
- Detect RP2040 boards over serial ports and show connection status.
- Console pane that collects build, upload, connection, and live UART output.

## Package layout

```
com.mongzera.grrstudio
├── Main                    application entry point
├── core
│   ├── GrrAssembler        invokes the assembler CLI
│   └── RecentProjects      persisted recent project folders
├── lang/grrts
│   ├── GrrTsCompiler       GRR-TS entry point and module linking
│   ├── GrrTsLexer/Parser   front end
│   ├── GrrTs*CodeGen       type, memory, expression, statement lowering
│   └── GrrTsProject        project source loading and output paths
├── device
│   ├── GrrUploader         grr-upload v1 protocol implementation
│   └── Rp2040Connection    serial detection, connection, UART reader
└── gui
    ├── ConsolePanel        console output pane
    ├── GrrWindow           main window and feature wiring
    ├── Ribbon              menus, toolbar, device status
    ├── StartupDialog       startup Create/Open prompt
    ├── editor
    │   ├── Editor          tab management and save/close logic
    │   └── EditorTab       RSyntaxTextArea document
    └── explorer
        ├── Explorer        project tree and file operations
        └── FileNode        tree node backed by a Path
```

## Known gaps

- The Find/Replace, Run, and Stop ribbon actions are declared but not wired.
- There is no automatic hot-plug polling; use **Reload Device** to rescan.
- `.grr` build outputs are flattened into `bin/`; two sources with the same
  filename in different folders overwrite each other's object file. GRR-TS
  artifacts use `bin/grrts/` to avoid colliding with `.grr` output.
- The bundled GRR-TS standard library (`std/*.grrts`) is read-only; copy a
  module into the project to change it. Wide source types (`char`, `double`,
  64-bit integers) are lowered to the bundled assembler's supported VM types.
- `.grr.o` files are binary; opening one in the text editor produces an error
  because `EditorTab` reads files as text.
