# GrrUploader

`com.mongzera.grrstudio.device.GrrUploader` implements the host side of the
**grr-upload v1** protocol in pure Java over jSerialComm. It replaces the
earlier Python uploader, so no Python installation or `pyserial` is required.

`pythonutils/upload_grr.py` remains in the repository as the reference
implementation but is not executed by the application.

## Image validation

Before opening the port, the uploader:

- reads the entire `.grr.o` file as bytes,
- rejects empty images,
- rejects images whose length is not a multiple of 4 (they cannot be a word
  stream),
- computes the SHA-256 of the exact bytes on disk.

## Port configuration

The port is opened at 115200 8N1, no parity, no flow control, with
`TIMEOUT_READ_SEMI_BLOCKING` reads at 100 ms. The caller (`GrrWindow`) closes
the application's own serial connection first, because the uploader needs
exclusive access to the port.

## Protocol

Frames are little-endian.

| Frame | Layout |
| --- | --- |
| Header | `0x01`, u32 payload length (48), payload |
| Header payload | u8 protocol version (1), u8 flags (0), u16 image format (1), u32 image length, u32 chunk size (256), 32-byte SHA-256, u32 CRC32 of the preceding 44 bytes |
| Chunk | `0x02`, u32 body length + 4, body, u32 CRC32 of body |
| Chunk body | u32 index, u32 data length, data |
| Response | `0x80`, u32 length (8), u8 status, u8 ack, 2 reserved bytes, u32 aux |

### Flow

1. **Header handshake** — send the header up to 3 times with a 3 s response
   timeout until the device answers `status=OK, ack=0x01` (READY). `aux`
   reports the device chunk size.
2. **Chunks** — send 256-byte chunks in order with a 2 s ACK timeout. Missing
   ACKs, CRC errors (`0x06`), and sequence errors (`0x05`) are retried within a
   shared budget of 3 retries; sequence errors resume at the index requested by
   the device.
3. **Verification** — after the last chunk, wait up to 30 s for the final
   response. Only `status=VERIFIED (0x01)` counts as success; the device sends
   it after re-reading the image, comparing the SHA-256, and validating the
   structure.

Status codes include bad version/length/format, CRC, flash, hash,
structure, VM memory, busy, malformed frame, and cancelled; each maps to a
human-readable rejection message.

## Logging

Progress is delivered through a `Consumer<String>`: image name/size, SHA-256,
port, READY, chunk percentages every 16 chunks, verification wait, and the
final SUCCESS line. `GrrWindow` sends these to `ConsolePanel`.

## Timeout handling

jSerialComm's input stream throws `SerialPortTimeoutException` on an idle
timeout rather than returning zero bytes. The transport catches that exception
and treats it as "no data yet", inside both the initial drain and the response
reader.
