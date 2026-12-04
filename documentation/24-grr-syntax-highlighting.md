# GRR Syntax Highlighting

`.grr` files use a custom RSyntaxTextArea token maker
(`gui.editor.GrrTokenMaker`, style key `text/grr`) instead of plain text.

## Token mapping

| Syntax | Token type | Dark theme appearance |
| --- | --- | --- |
| `::_global`, `:=_data`, `_global`, `_data`, `_const` | `PREPROCESSOR` | Purple |
| Instructions such as `PUSH`, `STORE_L`, `H_ALLOC`, `INVOKE_NATIVE` | `RESERVED_WORD` | Green, bold |
| Labels and references such as `.loop:`, `.done` | `VARIABLE` | Purple, bold |
| Data types `uint8`, `uint16`, `uint32`, `uint64`, `int8`, `int16`, `int32`, `int64`, `float`, `double`, `char` | `DATA_TYPE` | Blue, bold |
| Names after `INVOKE_NATIVE` or `CALL` (native/subroutine names) | `FUNCTION` | Light |
| Decimal, negative, hex (`0xFF`), and binary (`0b1010`) numbers | Literal number | Yellow |
| Strings, characters | String/char literal | Orange |
| `;` line comments | `COMMENT_EOL` | Gray |
| Commas and other punctuation | `OPERATOR` | Light |

Instructions are recognized by being uppercase identifiers, so newly added
opcodes are highlighted without updating a list. Data types are matched from a
fixed lowercase set.

## Registration

`EditorTab` wraps the currently installed `TokenMakerFactory` in
`GrrTokenMakerFactory` once, in a static initializer. The wrapper:

- returns a new `GrrTokenMaker` for `text/grr`, and
- delegates every other syntax style to the original factory, preserving JSON,
  C, JavaScript, and the other built-in highlights.

`EditorTab.getSyntaxStyle()` returns the `text/grr` key for `.grr` files.

## Editing and indentation

The editor keeps its existing 4-space tab emulation, auto-indent, bracket
matching, mark-occurrences, and code folding. There is no automatic
"reformat document" command; whitespace is preserved as written.
