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

## Arrays and memory

Arrays are pointers to heap blocks. Multi-dimensional arrays are flattened to a
single dimension in row-major order; an index `[i0][i1]...[in]` is lowered with
Horner's method, `offset = ((i0 * size1) + i1) * size2 + ...`, before the base
reference is added.

The strides come from the inner dimension sizes. They may be written in the
type (`float[2][3]`), or left unsized (`float[][]`). Unsized inner sizes are
passed as hidden arguments at each call, stored in frame slots, and loaded
when the callee computes its Horner offsets, so a function can accept arrays of
different row widths:

```grrts
function printAll(grid: float[][], rows: int32, cols: int32): void {
    for (let r: int32 = 0; r < rows; r++) {
        for (let c: int32 = 0; c < cols; c++) {
            printfloat(grid[r][c]);   // offset = r * width + c
        }
    }
}

let g: float[2][3] = [[1.1, 1.2, 1.3], [2.1, 2.2, 2.3]];
printAll(g, 2, 3);
```

The call site supplies the shape, so the argument must be a shaped value (a
variable whose declaration has a literal shape, or an array literal). Passing
an array whose shape is unknown reports `GRR-HEAP-512`. Array literals must fit
the declared dimensions; a wider row reports `GRR-HEAP-515`.

### Constant arrays

`const` arrays must be initialized with an array literal made of literal values
(integers, floats, chars, booleans, strings, or signed numeric literals). The
values are emitted as static data, flattened in the same Horner order, into the
module's `:=_const_<module>` data section. Declarations in the entry file use
the reserved `:=_const_data` section. Omitting the initializer zero-fills the
declared capacity.

```grrts
const table : int32[3] = [10, 20, 30];
const grid : int32[2][3] = [[1, 2, 3], [4, 5, 6]];
const empty : int32[4];      ; emitted as 0, 0, 0, 0
```

A local `const` array is hoisted into the same const data section
(`:=_const_<module>`, or `:=_const_data` for the entry file) with a
subroutine-qualified symbol name. Its local slot holds the static address; it
is never freed.

A dynamic initializer such as `new int32[3]` or a variable is rejected with
`GRR-HEAP-511`, because constant data must be known at compile time.

### Mutable arrays

Mutable `let` arrays are heap blocks. A top-level array with a literal or
missing initializer is emitted as static data in the module's `:=<module>`
section (`:=_data` for the entry file), flattened in Horner order just like a
constant array. The section stays writable, so elements can be assigned later;
reads and writes address the data directly with `PUSH_ADDR` instead of
allocating a block. Because that storage cannot be rebound, a whole-array
assignment such as `dest = source;` copies the source elements into `dest`
rather than storing a pointer over its first element.

A top-level array initialized by a call, `new`, or another variable receives a
pointer from the calling scope, so its reference is kept in a `::_global` frame
slot instead of static data (`STORE_L`/`LOAD_L`). It is freed when `::_global`
exits, immediately before `HALT`. A local array behaves the same way: allocated
with `H_ALLOC` (or taken from its initializer) and kept in a frame slot.

Local heap arrays are freed with `H_FREE` when the scope that declared them is
popped (including each loop-body exit), so the block is released at the end of
the declaring block. The compiler skips the free when the array is returned from
the function, since ownership passes to the caller.

Escape analysis is limited to `return`: an array stored into a global, into
another heap block, or passed to a native/other subroutine is still freed when
its declaring block ends, so the callee must not retain such a pointer.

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
- Bundled modules are imported with `import "std/<file>.grrts" as <name>;`.
  They live in the Studio's resources (`grrvm/std`), so they do not have to
  exist in the project. `@std/...` paths are accepted as an alias for
  `std/...`. A project file at the same `std/...` path shadows the bundled
  copy.

## Standard library

| Module | Import path | Contents |
| --- | --- | --- |
| Assertions | `std/assert.grrts` | `panic`, `assertTrue`, `assertEqual` |
| Garbage collection | `std/gc.grrts` | heap dump, GC flags, `gcCollect`, `gcGetHeapUsed` |
| GPIO & timing | `std/gpio.grrts` | pin constants, `init`, `read`, `write`, `timer`, `delay` |
| Heap | `std/heap.grrts` | `dumpHeapFile`, `heapCompact`, `heapValidate` |
| Math | `std/math.grrts` | native float arithmetic, `abs`, `max`, `min`, `clamp` |
| Telemetry | `std/telemetry.grrts` | telemetry flag, checkpoint, heap dump, `timer_us` |

The modules were supplied with the project and carried over from the
previous editor/compiler. Their native symbol names are authoritative for
that runtime and are kept verbatim; do not rename them to match a different
native registry. **Library → Standard Library** lists every `.grrts` file in
`grrvm/std` (including files added later) and shows the exact resource text in
its **Source** tab.

```grrts
import "std/gpio.grrts" as gpio;
import "std/math.grrts" as math;

gpio.init(1, gpio.OUTPUT, gpio.PULL_DOWN);
gpio.write(1, 1);
let highest: int32 = math.max(3, 7);
```

Use **Library → Standard Library** to browse each module's exported
declarations and open its implementation. The opened tab is read-only and
cannot be saved.

## Native functions

```grrts
export native function putchar(c: char): void;
```

A native declaration or `native "symbol";` statement emits `INVOKE_NATIVE`.
Arguments are pushed with `PUSH_T` when the parameter type is known.

## Build artifacts

Array data sections are module-qualified so that merged modules do not collide
in the single generated assembly:

| Declaration | Data section |
| --- | --- |
| entry-file `const` array | `:=_const_data` |
| entry-file mutable array (static initializer) | `:=_data` |
| module `const` array | `:=_const_<module>` |
| module mutable array (static initializer) | `:=<module>` |
| top-level array with a call/`new`/variable initializer | `::_global` frame slot |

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
