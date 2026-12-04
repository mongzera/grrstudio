# ConsolePanel

`com.mongzera.grrstudio.gui.ConsolePanel` is the read-only console at the bottom
of the main window.

It uses a monospaced 12 pt `JTextPane` inside a borderless `JScrollPane`, with a
`CONSOLE` header. A `JTextPane` is required so that styled runs can be inserted
with `StyledDocument.insertString`.

## Behavior

- `append(String)` adds raw text, used for UART output that may not end on a
  line boundary.
- `appendLine(String)` adds text followed by the platform line separator.
- Both methods are thread-safe: calls from background threads are forwarded to
  the event dispatch thread with `SwingUtilities.invokeLater`.
- The caret is moved to the end after every append so output auto-scrolls.
- The document is capped at 200,000 characters; older content is trimmed from
  the beginning to keep memory bounded during continuous UART output.

## ANSI support

Common ANSI SGR escape sequences are parsed incrementally and rendered as text
styles instead of appearing as raw bytes:

- reset (`0`, empty parameters), bold (`1`/`22`), italic (`3`/`23`);
- standard foreground colors 30–37 and bright colors 90–97;
- default foreground (`39`).

Escape state is kept across `append` calls by a `StringBuilder`, so a sequence
split between UART chunks (for example `ESC[3` followed by `2m`) is still
recognized. Other ANSI sequences such as cursor movement or screen clears are
discarded, and `\r` is stripped so progress updates do not leave stray carriage
returns in the document. Colors use a palette tuned for the dark theme.

## Sources

- Build results from `GrrAssembler`.
- GRR-TS compiler diagnostics and build results from `GrrTsCompiler`,
  formatted as `[grrts] file:line:column: message`.
- Upload progress and errors from `GrrUploader`.
- Device detection messages from `GrrWindow.detectDevice()`.
- Live UART bytes from `Rp2040Connection` (decoded as UTF-8).
