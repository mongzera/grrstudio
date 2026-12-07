# GRR-TS Compiler

`com.mongzera.grrstudio.lang.grrts` is a Java port of the web GRR-TS compiler.
It compiles source text to GRR assembly and returns structured diagnostics and
telemetry. It does not touch the `.grr` assembler or tokenizer.

## Public API

```java
GrrTsCompiler compiler = new GrrTsCompiler();

GrrTsCompilationResult result = compiler.compile(
        source,
        projectFiles,     // Map<String,String> keyed by project-relative path
        "src/main.grrts",
        Map.of()          // optional stdlib files
);

if (result.success()) {
    Files.writeString(generated, result.assembly());
}
```

`GrrTsCompilationResult` contains:

- `success` and generated `assembly`;
- `asmLines`, with source-line and subroutine mapping;
- `diagnostics`, `structs`, `functions`, and local/heap/global allocation
  metadata;
- the parsed `ast`.

## Pipeline

1. **Lexing** — `GrrTsLexer` produces tokens for keywords, literals, operators,
   punctuation, comments, and source positions.
2. **Parsing** — `GrrTsParser` builds the immutable AST in `GrrTsAst` with
   recursive-descent precedence handling and parser recovery diagnostics.
3. **Module linking** — `GrrTsCompiler.parseAndLinkModules` resolves imports,
   detects cycles, merges unqualified exports, or rewrites aliased modules into
   `alias.name` declarations.
4. **Type and symbol registration** — `GrrTsTypeSystem` resolves struct layouts,
   checks cycles/duplicate fields, registers function signatures, validates
   literal bounds and operand types.
5. **Memory layout** — `GrrTsMemoryLayout.allocateVariable` flattens structs into
   local frame slots and records heap references and allocation metadata.
6. **Code generation** — `GrrTsExpressionCodeGen` and
   `GrrTsStatementCodeGen` lower declarations, expressions, control flow,
   arrays, structs, and calls to GRR instructions. Array data sections are
   module-qualified: `const` arrays become static data in `:=_const_<module>`
   (`:=_const_data` for the entry file), and mutable arrays with a literal or
   missing initializer become writable static data in `:=<module>` (`:=_data`
   for the entry file), addressed with `PUSH_ADDR`. Arrays initialized by a
   call, `new`, or another variable use
   a frame slot in the declaring scope (`::_global` included) so the caller owns
   the returned pointer. Local heap arrays are `H_ALLOC`-ed and `H_FREE`-d when
   their declaring scope exits unless returned; `::_global` frees before `HALT`.
7. **Result assembly** — `GrrTsCompiler.buildResult` emits global data
   sections, `::_global`, and user subroutines, then joins the assembly text.

## Class map

| Class | Responsibility |
| --- | --- |
| `GrrTsAst` | Immutable AST records |
| `GrrTsLexer` | Tokenizer and lexical diagnostics |
| `GrrTsParser` | Recursive-descent parser |
| `GrrTsImportResolver` | Import path resolution |
| `GrrTsTypes` | Primitive metadata and VM type lowering |
| `GrrTsState` | Shared state, diagnostics, scopes, emission |
| `GrrTsTypeSystem` | Structs, function signatures, type checks |
| `GrrTsMemoryLayout` | Local/frame slot allocation |
| `GrrTsExpressionCodeGen` | Expressions, addresses, calls |
| `GrrTsStatementCodeGen` | Globals, functions, control flow |
| `GrrTsCompiler` | Entry point, module linking, result building |
| `GrrTsProject` | Loads project sources (plus bundled stdlib) and defines output paths |

## Notes and limitations

- `GrrTsImportResolver.DEFAULT_STDLIB_MODULES` is empty. `GrrTsProject`
  injects the bundled `std/<file>.grrts` modules into the files map instead, so
  projects get them automatically while a same-named project file takes
  precedence. Callers that drive the compiler directly can pass additional
  stdlib files through the fourth `compile` argument.
- The port preserves the supplied compiler's type rules, including its
  `isIntegerType` set and visibility rules.
- The bundled assembler does not implement `char`, `double`, or 64-bit
  `PUSH_T` operands. The compiler lowers those source types to compatible VM
  types at emission time (see the GRR-TS language document).
- Compilation runs synchronously on the build action, like `.grr` assembly.
  Diagnostics go to the console; inline editor squiggles are not implemented.
