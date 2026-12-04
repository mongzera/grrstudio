# GRR-TS Editor Integration

GRR-TS is exposed as the `.grrts` extension. The existing `.grr` extension and
`GrrTokenMaker` are left intact.

## Syntax highlighting

`GrrTsTokenMaker` registers the syntax style `text/grrts`:

- keywords (`let`, `const`, `function`, `struct`, `import`, `export`, `if`,
  `for`, and others) use the reserved-word token type;
- primitive types (`uint8` … `double`, `char`, `boolean`, `void`) use the data
  type token type;
- identifiers followed by `(` use the function token type;
- `true` / `false`, strings, chars, numbers (decimal, hex, binary, float), line
  comments, and block comments (including multi-line continuation) are
  highlighted.

`GrrTokenMakerFactory` returns `GrrTokenMaker` for `text/grr` and
`GrrTsTokenMaker` for `text/grrts`, delegating all other syntax styles to the
previously installed RSyntaxTextArea factory. `EditorTab` selects the GRR-TS
style for file names ending in `.grrts`; `.grr` continues to use the GRR
assembly style, and `.ts` continues to use the JavaScript style.

## Building

**Build** accepts a current `.grr` or `.grrts` tab. For `.grrts`:

1. Saves the tab.
2. Loads project `.grrts` and `.ts` sources into the module filesystem.
3. Compiles the current file with `GrrTsCompiler`.
4. Prints diagnostics to the console.
5. Writes generated assembly to `bin/grrts/<name>.grr`.
6. Runs `GrrAssembler.assembleInto` to produce
   `bin/grrts/<name>.grr.o`.
7. Refreshes the explorer and logs `[build] OK`.

`GrrAssembler.assembleInto` is a new scoped-output overload. The existing
`assemble(source, projectRoot)` method still writes to `<project>/bin`, so
legacy `.grr` builds are unchanged.

## Upload

Upload still scans the entire project recursively for `.grr.o` files. When the
current tab is `.grrts`, the picker preselects
`bin/grrts/<name>.grr.o`; for `.grr` it preselects `bin/<name>.grr.o` as
before.
