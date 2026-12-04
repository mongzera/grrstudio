# Assembler Data Types and Binary Layout

Reference for the GRRVM assembler's datatype encoding and executable layout.

## Datatype IDs

| Datatype | ID |
| --- | --- |
| `TYPE_UINT8` | `0x01` |
| `TYPE_UINT16` | `0x02` |
| `TYPE_UINT32` | `0x03` |
| `TYPE_UINT64` | `0x04` |
| `TYPE_INT8` | `0x05` |
| `TYPE_INT16` | `0x06` |
| `TYPE_INT32` | `0x07` |
| `TYPE_INT64` | `0x08` |
| `TYPE_FLOAT` | `0x09` |
| `TYPE_DOUBLE` | `0x0A` |
| `TYPE_CHAR` | `0x0B` |

## Mutability flag

| Mutable | Immutable |
| --- | --- |
| `0` | `1` |

The mutability bit is combined with the datatype id to form a 32-bit word, with
the mutability bit above the datatype bits:

| isConstant | Datatype | Binary |
| --- | --- | --- |
| yes | `uint8` | `0b1000000000000001` |
| no | `uint8` | `0b0000000000000001` |
| yes | `uint16` | `0b1000000000000010` |
| no | `uint16` | `0b0000000000000010` |

## Executable binary layout

The executable is a stream of 32-bit words:

| Word offset | Segment |
| --- | --- |
| 0 | `program_offset` |
| 1 | `program_size` |
| 2 | `global_start` |
| 3 | `memory_decl` |
| `program_start` | `program` |

`program_start` marks the first instruction word; the preceding words describe
the program and its global memory declaration.

## Notes

- `PUSH_T` and `H_SET_TYPE` only accept types the VM can represent:
  `uint8`, `uint16`, `uint32`, `int8`, `int16`, `int32`, `float`.
- `uint64`, `int64`, `double`, and `char` are accepted in data declarations,
  but the loader rejects unsupported headers for VM immediates.
