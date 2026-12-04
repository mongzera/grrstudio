# Assembler Opcodes and Instruction Set

The assembler instruction set is grouped into opcode classes. The high-order
nibble (base byte offset) selects the category.

## Opcode classes

| Class constant | Hex | Category |
| --- | --- | --- |
| `OPC_STACK_OPERAND` | `0x00` | Basic stack manipulation |
| `OPC_ARITHMETIC` | `0x10` | Mathematical calculations |
| `OPC_CONDITIONAL` | `0x20` | Comparison operations |
| `OPC_BRANCHING` | `0x30` | Control flow and subroutines |
| `OPC_BITWISE` | `0x40` | Bitwise logical operations |
| `OPC_MEMORY_LOCAL` | `0x50` | Local frame memory |
| `OPC_MEMORY_GLOBAL` | `0x60` | Global memory |
| `OPC_MEMORY_HEAP` | `0x70` | Dynamic heap memory |
| `OPC_SYS` | `0x80` | System operations (reserved) |
| `OPC_UART` | `0x90` | Serial I/O operations (reserved) |
| `OPC_NATIVE` | `0xA0` | Native function calls (reserved) |

## Instructions

| Class | Sub-code | Mnemonic | Args | Description |
| --- | --- | --- | --- | --- |
| Stack | `0x00` | `HALT` | 0 | Stops execution |
| Stack | `0x01` | `PUSH <value>` | 1 | Pushes a raw value |
| Stack | `0x02` | `POP` | 0 | Removes the top item |
| Stack | `0x03` | `DUP` | 0 | Duplicates the top item |
| Stack | `0x04` | `ROT` | 0 | Rotates stack elements |
| Stack | `0x05` | `SWAP` | 0 | Swaps the top two items |
| Stack | `0x06` | `PUSH_ADDR <var_name>` | 1 | Pushes a global variable's address |
| Stack | `0x07` | `PUSH_T <type> <value>` | 2 | Pushes a typed value |
| Arithmetic | `0x00` | `ADD` | 0 | Adds the top two items |
| Arithmetic | `0x01` | `SUB` | 0 | Subtracts the top two items |
| Arithmetic | `0x02` | `MUL` | 0 | Multiplies the top two items |
| Arithmetic | `0x03` | `DIV` | 0 | Divides the top two items |
| Arithmetic | `0x04` | `MOD` | 0 | Modulo of the top two items |
| Arithmetic | `0x05` | `INC <value>` | 1 | Increments the top item |
| Arithmetic | `0x06` | `DEC <value>` | 1 | Decrements the top item |
| Conditional | `0x00` | `CMPEQ` | 0 | Equal comparison |
| Conditional | `0x01` | `CMPNEQ` | 0 | Not-equal comparison |
| Conditional | `0x02` | `CMPLT` | 0 | Less-than comparison |
| Conditional | `0x03` | `CMPLTE` | 0 | Less-than-or-equal comparison |
| Conditional | `0x04` | `CMPGT` | 0 | Greater-than comparison |
| Conditional | `0x05` | `CMPGTE` | 0 | Greater-than-or-equal comparison |
| Branching | `0x00` | `JUMP <label>` | 1 | Unconditional jump |
| Branching | `0x01` | `JZ <label>` | 1 | Jump if zero |
| Branching | `0x02` | `JNZ <label>` | 1 | Jump if not zero |
| Branching | `0x03` | `CALL <subroutine>` | 1 | Call a subroutine |
| Branching | `0x04` | `RET` | 0 | Return from a subroutine |
| Bitwise | `0x00` | `AND` | 0 | Bitwise AND |
| Bitwise | `0x01` | `OR` | 0 | Bitwise OR |
| Bitwise | `0x02` | `XOR` | 0 | Bitwise XOR |
| Bitwise | `0x03` | `NOT` | 0 | Bitwise NOT |
| Bitwise | `0x04` | `LSHIFT` | 0 | Logical shift left |
| Bitwise | `0x05` | `RSHIFT` | 0 | Logical shift right |
| Local mem | `0x00` | `STORE_L <index>` | 1 | Store to a local frame index |
| Local mem | `0x01` | `LOAD_L <index>` | 1 | Load from a local frame index |
| Global mem | `0x00` | `STORE <var_name>` | 1 | Store to a global variable |
| Global mem | `0x01` | `LOAD <var_name>` | 1 | Load a global variable |
| Global mem | `0x02` | `LOCK <reference>` | 1 | Memory synchronization lock |
| Global mem | `0x03` | `UNLOCK <reference>` | 1 | Memory synchronization unlock |
| Heap mem | `0x00` | `H_ALLOC` | 0 | Allocate a heap block |
| Heap mem | `0x01` | `H_FREE` | 0 | Free a heap block |
| Heap mem | `0x02` | `H_STORE` | 0 | Store at a heap address |
| Heap mem | `0x03` | `H_LOAD` | 0 | Load from a heap address |
| Heap mem | `0x04` | `H_STORE_OFF` | 0 | Store at heap reference + offset |
| Heap mem | `0x05` | `H_LOAD_OFF` | 0 | Load from heap reference + offset |
| Heap mem | `0x06` | `H_SET_TYPE <type>` | 1 | Retag a heap block |
| System | `0x00` | — | — | Not implemented |
| UART | `0x00` | — | — | Not implemented |
| Native | `0x00` | `INVOKE_NATIVE <name>` | 1 | Invoke a native function |

## Heap operand order

Heap opcodes take operands from the operand stack, not from instruction
arguments. The reference is pushed last and therefore popped first.

| Opcode | Popped (in order) | Pushed |
| --- | --- | --- |
| `H_STORE` | `reference`, `value` | — |
| `H_LOAD` | `reference` | `value` |
| `H_STORE_OFF` | `reference`, `offset`, `value` | — |
| `H_LOAD_OFF` | `reference`, `offset` | `value` |

## Implementation notes

- `LOCK` and `UNLOCK` are declared and encoded, but the VM's global memory
  evaluator has no handler for them and no default case, so they currently act
  as no-ops. Their arg count is also inconsistent: the assembler declares `0`
  while this reference lists `1`.
- `PUSH_T` and `H_SET_TYPE` accept only `uint8`, `uint16`, `uint32`, `int8`,
  `int16`, `int32`, and `float`. `uint64`, `int64`, `double`, and `char` are
  rejected for these immediates; they are still accepted in data declarations.
- `OPC_SYS` (`0x80`) and `OPC_UART` (`0x90`) are reserved and have no
  evaluator.
