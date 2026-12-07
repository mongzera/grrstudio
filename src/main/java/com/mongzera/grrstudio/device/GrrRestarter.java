package com.mongzera.grrstudio.device;

import com.fazecast.jSerialComm.SerialPort;
import com.fazecast.jSerialComm.SerialPortTimeoutException;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import java.util.zip.CRC32;

/**
 * Sends a GRRVM Host Protocol v1 (GHP v1) control command to a Pico.
 *
 * <p>By default this sends RESTART ({@code 0x11}), which asks the running
 * device to stop and re-run the program stored in flash. Use
 * {@link #sendCommand(String, String)} with {@code "reexecute"}
 * ({@code 0x12}) to ask it to execute the stored program now.
 *
 * <p>This is the Java port of {@code tools/restart-runtime.py}; transport
 * follows the same jSerialComm-based approach as {@link GrrUploader}.
 */
public class GrrRestarter {

    public static final int GHP_MAGIC0 = 0x47;
    public static final int GHP_MAGIC1 = 0x48;
    public static final int GHP_VERSION = 1;
    public static final int GHP_ORIGIN_HOST = 0;

    public static final int GHP_CODE_RESTART = 0x11;
    public static final int GHP_CODE_REEXECUTE = 0x12;

    public static final Map<String, Integer> COMMANDS = Map.of(
            "restart", GHP_CODE_RESTART,
            "reexecute", GHP_CODE_REEXECUTE
    );

    /**
     * Builds a GHP v1 frame for the given control code. The payload is empty,
     * and the CRC-32 (IEEE 802.3) is computed over
     * {@code version..payload}.
     */
    public static byte[] buildFrame(int code) {
        // CRC covers version..payload, i.e. everything after the magic,
        // including the 4-byte little-endian payload_size field.
        byte[] crcInput = new byte[] {
                (byte) GHP_VERSION,
                (byte) GHP_ORIGIN_HOST,
                (byte) (code & 0xFF),
                0,                       // reserved
                0, 0, 0, 0               // payload_size (little-endian, empty payload)
        };

        CRC32 crc = new CRC32();
        crc.update(crcInput, 0, crcInput.length);
        int crcValue = (int) (crc.getValue() & 0xFFFFFFFFL);

        ByteBuffer buffer = ByteBuffer
                .allocate(2 + crcInput.length + 4)
                .order(ByteOrder.LITTLE_ENDIAN);

        buffer.put((byte) GHP_MAGIC0);
        buffer.put((byte) GHP_MAGIC1);
        buffer.put(crcInput);      // version..payload_size
        buffer.putInt(crcValue);    // crc

        return buffer.array();
    }

    public static byte[] buildFrame(byte code) {
        return buildFrame(code & 0xFF);
    }

    public static byte[] buildFrame(String command) {
        Integer code = COMMANDS.get(command == null ? null
                : command.toLowerCase(Locale.ROOT));
        if (code == null) {
            throw new IllegalArgumentException("unknown command: " + command);
        }
        return buildFrame(code);
    }

    public static byte[] build_frame(int code) {
        return buildFrame(code);
    }

    public static byte[] build_frame(String command) {
        return buildFrame(command);
    }

    public static byte[] buildRestartFrame() {
        return buildFrame(GHP_CODE_RESTART);
    }

    public static byte[] buildReexecuteFrame() {
        return buildFrame(GHP_CODE_REEXECUTE);
    }

    public static void sendCommand(String port, String command)
            throws IOException {
        sendCommand(port, command, 0.5, 2.0, 115200);
    }

    public static void sendCommand(
            String port,
            String command,
            double waitSeconds,
            double timeoutSeconds,
            int baud
    ) throws IOException {
        String normalized = command == null ? null : command.toLowerCase(Locale.ROOT);
        Integer code = COMMANDS.get(normalized);
        if (code == null) {
            throw new IOException("unknown command: " + command);
        }

        byte[] frame = buildFrame(code);

        System.out.println("port:     " + port);
        System.out.println("command:  " + normalized + " (0x"
                + String.format(Locale.ROOT, "%02X", code) + ")");
        System.out.println("frame:    " + hex(frame, ' '));

        SerialTransport transport = new SerialTransport(port, baud, timeoutSeconds);
        try {
            transport.drain();
            transport.write(frame);
            byte[] output = transport.readFor(waitSeconds);
            if (output.length > 0) {
                try {
                    System.out.print(new String(output, StandardCharsets.UTF_8));
                } catch (Exception ignored) {
                    System.out.println(hex(output, ' '));
                }
            }
        } finally {
            transport.close();
        }

        System.out.println("sent " + normalized + " command ("
                + frame.length + " bytes)");
    }

    public static void send(String port, String command) throws IOException {
        sendCommand(port, command);
    }

    public static void send(String port, String command, double waitSeconds,
                            double timeoutSeconds, int baud) throws IOException {
        sendCommand(port, command, waitSeconds, timeoutSeconds, baud);
    }

    public static void restart(String port) throws IOException {
        sendCommand(port, "restart");
    }

    public static void reexecute(String port) throws IOException {
        sendCommand(port, "reexecute");
    }

    public static void restartRuntime(String port) throws IOException {
        restart(port);
    }

    public static void main(String[] args) {
        String port = null;
        int baud = 115200;
        String command = "restart";
        double wait = 0.5;
        double timeout = 2.0;

        int i = 0;
        while (i < args.length) {
            String arg = args[i];
            if (arg.equals("--baud")) {
                baud = Integer.parseInt(args[++i]);
            } else if (arg.equals("--command")) {
                command = args[++i];
            } else if (arg.equals("--wait")) {
                wait = Double.parseDouble(args[++i]);
            } else if (arg.equals("--timeout")) {
                timeout = Double.parseDouble(args[++i]);
            } else if (arg.startsWith("--")) {
                fail("unknown option: " + arg);
            } else {
                if (port != null) {
                    fail("unexpected argument: " + arg);
                }
                port = arg;
            }
            i++;
        }

        if (port == null) {
            fail("missing serial port");
        }

        if (!COMMANDS.containsKey(command.toLowerCase(Locale.ROOT))) {
            fail("invalid command: " + command);
        }

        try {
            sendCommand(port, command, wait, timeout, baud);
        } catch (IOException e) {
            fail(e.getMessage());
        }
    }

    private static void fail(String message) {
        System.err.println("error: " + message);
        System.exit(1);
    }

    private static String hex(byte[] data, char separator) {
        StringBuilder builder = new StringBuilder(data.length * 3);
        for (int i = 0; i < data.length; i++) {
            if (i > 0) {
                builder.append(separator);
            }
            builder.append(String.format(Locale.ROOT, "%02x", data[i] & 0xFF));
        }
        return builder.toString();
    }

    /**
     * Serial transport matching the Python reference: prefers a normal
     * read/write over jSerialComm (the codebase's serial library).
     */
    public static final class SerialTransport {

        private SerialPort port;
        private InputStream in;
        private OutputStream out;
        private final double timeoutSeconds;

        public SerialTransport(String portName, int baud, double timeoutSeconds)
                throws IOException {
            this.timeoutSeconds = timeoutSeconds;

            SerialPort candidate = SerialPort.getCommPort(portName);
            candidate.setBaudRate(baud);
            candidate.setNumDataBits(8);
            candidate.setNumStopBits(SerialPort.ONE_STOP_BIT);
            candidate.setParity(SerialPort.NO_PARITY);
            candidate.setFlowControl(SerialPort.FLOW_CONTROL_DISABLED);
            candidate.setComPortTimeouts(
                    SerialPort.TIMEOUT_READ_SEMI_BLOCKING,
                    100,
                    0
            );

            if (!candidate.openPort()) {
                throw new IOException(
                        "Could not open " + portName
                                + " (error " + candidate.getLastErrorCode() + ")"
                );
            }

            port = candidate;
            in = candidate.getInputStream();
            out = candidate.getOutputStream();
        }

        public void write(byte[] data) throws IOException {
            out.write(data);
            out.flush();
        }

        public void drain() {
            drain(0.2);
        }

        public void drain(double seconds) {
            long deadline = System.currentTimeMillis()
                    + (long) (seconds * 1000.0);
            byte[] scratch = new byte[1024];

            while (System.currentTimeMillis() < deadline) {
                try {
                    int count = readSome(scratch);
                    if (count <= 0) {
                        try {
                            Thread.sleep(10);
                        } catch (InterruptedException ignored) {
                            Thread.currentThread().interrupt();
                            return;
                        }
                    }
                } catch (IOException ignored) {
                    // Keep draining until the deadline.
                }
            }
        }

        public byte[] readFor(double seconds) {
            ByteArrayOutputStream collected = new ByteArrayOutputStream();
            long deadline = System.currentTimeMillis()
                    + (long) (seconds * 1000.0);
            byte[] scratch = new byte[1024];

            while (System.currentTimeMillis() < deadline) {
                try {
                    int count = readSome(scratch);
                    if (count > 0) {
                        collected.write(scratch, 0, count);
                    } else {
                        try {
                            Thread.sleep(10);
                        } catch (InterruptedException ignored) {
                            Thread.currentThread().interrupt();
                            break;
                        }
                    }
                } catch (IOException ignored) {
                    // Treat as "no data yet".
                }
            }

            return collected.toByteArray();
        }

        private int readSome(byte[] scratch) throws IOException {
            int available;
            try {
                available = in.available();
            } catch (IOException e) {
                available = 0;
            }

            if (available > 0) {
                int toRead = Math.min(available, scratch.length);
                int count = in.read(scratch, 0, toRead);
                return count < 0 ? 0 : count;
            }

            try {
                int count = in.read(scratch, 0, scratch.length);
                return count < 0 ? 0 : count;
            } catch (SerialPortTimeoutException e) {
                return 0;
            }
        }

        public void close() {
            try {
                if (in != null) in.close();
            } catch (IOException ignored) {
            }
            try {
                if (out != null) out.close();
            } catch (IOException ignored) {
            }
            if (port != null && port.isOpen()) {
                port.closePort();
            }
            port = null;
        }
    }
}
