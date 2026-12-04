# Assembler Bytecode Specification

## Data types

Primitive datatypes available to variables and typed immediates:

- `uint8` / `int8`
- `uint16` / `int16`
- `uint32` / `int32`
- `float`
- `char`

`uint64`, `int64`, and `double` exist in the datatype table (see the data types
and layout reference) but the VM cannot represent them for typed immediates.

## Variables

Global variables are declared in the reserved data subroutines
`::_const_data` (immutable) and `::_data` (mutable).

### Immutable variables

```asm
:=_const_data
  uint8 lvl 42
  char first_name "ethan", 0
  char last_name 'g','a','m','a','t'
```

### Mutable variables

```asm
:=_data
  uint8 lvl 42
  char first_name "ethan", 0
  char last_name 'g','a','m','a','t'
```

## Subroutines

Subroutines are reusable code blocks called by name.

```asm
::_global ; main subroutine, called first
  PUSH 5
  STORE_L 0 ; store 5 at local index 0
  PUSH 6
  STORE_L 1 ; store 6 at local index 1

  LOAD_L 0
  LOAD_L 1
  CALL add

  LOAD_L 0
  LOAD_L 1
  CALL sub

  HALT ; the main subroutine ends with HALT

::add
  ADD
  RET ; all user subroutines end with RET

::sub
  SUB
  RET
```

### `CALL`

Calls a subroutine by name. It pushes a new call stack frame so locals in the
callee do not interfere with the caller's frame.

### `RET`

Pops the top call stack frame and returns to the calling subroutine.

### `HALT`

Stops execution. The `::_global` subroutine must end with `HALT`; other
subroutines end with `RET`.

## Labels

Labels mark a location inside a subroutine and are targets for `JUMP`, `JZ`,
and `JNZ`.

```asm
::_global
    CALL label_sample
    HALT

::label_sample
    PUSH 5
    PUSH 6
    CMPNEQ   ; pushes 1 when not equal, 0 when equal
    JNZ .equal
    PUSH 0
    POP
    RET

    .equal:
        PUSH 1
        POP
    RET
```

## Comments

Source comments begin with `;` and run to the end of the line. Comments may
appear after instructions or on their own line.
