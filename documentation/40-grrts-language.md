# GRR-TS Language Extension

GRR-TS is a TypeScript-like language that compiles to GRR assembly. It is an
extension of the Studio: `.grr` files, the GRR tokenizer, and the normal
assembler workflow are unchanged. GRR-TS sources use the `.grrts` extension.

## Source language

Supported declarations and statements:

- `let` / `const` with mandatory type annotations;
- `struct` / `interface` declarations with flattened field layout;
- `function` declarations, including exported and native functions;
- `if` / `else`, `while`, `do ... while`, and C-style `for` loops;
- `break`, `continue`, `return`, blocks, and expression statements;
- assignments, compound assignments, `++` / `--`, and casts with `as`.

Expressions include arithmetic, comparisons, bitwise/logical operators, calls,
member access, array indexing, array literals, `new T[n]` heap allocation, and
struct literals.

Primitive source types are `uint8`, `uint16`, `uint32`, `uint64`, `int8`,
`int16`, `int32`, `int64`, `float`, `double`, `char`, and `boolean`. Heap array
types use suffixes such as `int32[8]` or `int32[2][3]`.

## Modules

```grrts
import "./math.grrts";
import "./inventory.grrts" as inv;

let item : inv.Item = { id: 1, qty: 3 };
let total : int32 = inv.tax + inv.total(item);
```

- An unqualified import merges exported declarations into the global
  namespace.
- An aliased import namespaces top-level declarations as `alias.name`.
- Imports resolve relative paths, extension-less paths, and `.ts` / `.grrts`
  files.
- Circular imports, unresolved modules, and exported-name collisions are
  reported as compiler diagnostics.
- This desktop port does not ship the web compiler's stdlib modules, so
  `@std/...` imports require the files to exist in the project.

## Native functions

```grrts
export native function putchar(c: char): void;
```

A native declaration or `native "symbol";` statement emits `INVOKE_NATIVE`.
Arguments are pushed with `PUSH_T` when the parameter type is known.

## Build artifacts

Building `src/main.grrts` produces:

```
<project>/bin/grrts/main.grr      generated GRR assembly
<project>/bin/grrts/main.grr.o    assembled object file
```

The generated directory keeps GRR-TS output separate from ordinary
`<project>/bin/<name>.grr.o` builds, so a `.grr` and a `.grrts` file with the
same base name do not overwrite each other. Upload searches the whole project
for `.grr.o` files and preselects the generated GRR-TS object when the current
tab is a `.grrts` file.

## VM type compatibility

The bundled `lib/grrasm.jar` only accepts `uint8`, `uint16`, `uint32`, `int8`,
`int16`, `int32`, and `float` for immediate/type-bearing instructions. GRR-TS
keeps the wider source types for checking, but lowers them when emitting GRR:

| GRR-TS type | Emitted VM type |
| --- | --- |
| `char` | `uint8` (ASCII value) |
| `double` | `float` |
| `uint64` | `uint32` |
| `int64` | `int32` |

This keeps generated projects assemblable with the existing toolchain. Values
outside the emitted type's range are truncated by the VM.

## Diagnostics

The compiler reports lexical, parser, module, type, memory, struct, heap, and
native-call diagnostics with file, line, column, cause, and a suggested fix.
Build output writes them to the console as:

```
[grrts] src/main.grrts:3:5: <message>
         <fix hint>
[build] FAILED: GRR-TS compilation failed
```

The editor highlighting is independent of diagnostics; there are no inline
error squiggles in this desktop port.
