# Rp2040Connection

`com.mongzera.grrstudio.device.Rp2040Connection` finds, opens, reads from, and
closes the serial port of an RP2040-based board.

## Detection

`find()` enumerates `SerialPort.getCommPorts()` and matches the first port that
either:

- reports USB vendor ID `0x2E8A` (Raspberry Pi), or
- has a description/name/manufacturer containing `rp2040`, `pico`, or
  `raspberry pi` — a fallback for boards that enumerate with another vendor ID.

## Connecting

`connect()` is synchronized and starts by closing any existing connection. It
configures the candidate at 115200 8N1, no parity, no flow control, with
semi-blocking 100 ms reads, then opens it. On failure it throws an `IOException`
containing the port name and jSerialComm error code. It returns `false` when no
RP2040 port is present (a normal "no device" result, not an error).

## UART reader

On a successful open, a daemon thread reads bytes from the port and forwards
each chunk as a UTF-8 `String` to the listener registered with
`setOnData(Consumer<String>)`. `SerialPortTimeoutException` is treated as idle
and ignored. The thread exits when `disconnect()` closes the port or the device
is removed.

## API

| Member | Description |
| --- | --- |
| `connect()` | Returns true if connected, false if no RP2040 is present |
| `disconnect()` | Stops the reader and closes the port |
| `isConnected()` | True when a port is open |
| `getPortName()` | System port name (e.g. `COM3`, `/dev/ttyACM0`) |
| `getPort()` | Raw jSerialComm `SerialPort` |
| `setOnData(Consumer<String>)` | Installs the UART output listener |
| `find()` | First matching port, if any |

`GrrWindow` uses this class for startup detection, the **Reload Device** action,
and UART output to the console. The port is disconnected before every upload so
the uploader process has exclusive access.
