package com.mongzera.grrstudio.device;

import com.fazecast.jSerialComm.SerialPort;
import com.fazecast.jSerialComm.SerialPortTimeoutException;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * Finds and opens the serial port of an RP2040-based board.
 */
public final class Rp2040Connection {

    /** USB vendor ID assigned to Raspberry Pi (RP2040 boards). */
    public static final int RASPBERRY_PI_VID = 0x2E8A;

    private static final int BAUD_RATE = 115200;

    private SerialPort port;
    private String portName;
    private volatile Consumer<String> onData = chunk -> {};
    private volatile boolean reading;

    /**
     * Opens the first serial port that looks like an RP2040 board.
     *
     * @return {@code true} when a device was found and connected, {@code false}
     *         when no RP2040 port is present
     * @throws IOException when the port exists but cannot be opened
     */
    public synchronized boolean connect() throws IOException {
        disconnect();

        SerialPort candidate = find().orElse(null);

        if (candidate == null) {
            return false;
        }

        candidate.setBaudRate(BAUD_RATE);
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
                    "Could not open " + candidate.getSystemPortName()
                            + " (error " + candidate.getLastErrorCode() + ")"
            );
        }

        port = candidate;
        portName = candidate.getSystemPortName();

        startReader(candidate);

        return true;
    }

    private void startReader(SerialPort serialPort) {
        reading = true;

        Thread thread = new Thread(() -> {
            byte[] buffer = new byte[1024];

            try (InputStream in = serialPort.getInputStream()) {
                while (reading && serialPort.isOpen()) {
                    int count;

                    try {
                        count = in.read(buffer);
                    } catch (SerialPortTimeoutException e) {
                        continue;
                    }

                    if (count > 0) {
                        onData.accept(new String(
                                buffer,
                                0,
                                count,
                                StandardCharsets.UTF_8
                        ));
                    }
                }
            } catch (IOException | RuntimeException ignored) {
                // Port closed or device removed.
            }
        }, "rp2040-uart");

        thread.setDaemon(true);
        thread.start();
    }

    public synchronized void disconnect() {
        reading = false;

        if (port != null) {
            if (port.isOpen()) {
                port.closePort();
            }

            port = null;
            portName = null;
        }
    }

    public synchronized boolean isConnected() {
        return port != null && port.isOpen();
    }

    public synchronized String getPortName() {
        return portName;
    }

    public synchronized SerialPort getPort() {
        return port;
    }

    /** Receives UART output while a device is connected. */
    public void setOnData(Consumer<String> listener) {
        onData = listener != null ? listener : chunk -> {};
    }

    /**
     * Sends a GHP v1 control command over the currently open port.
     *
     * @param code one of {@link GrrRestarter#GHP_CODE_RESTART} or
     *             {@link GrrRestarter#GHP_CODE_REEXECUTE}
     */
    public synchronized void sendControlCommand(int code) throws IOException {
        if (!isConnected() || port == null) {
            throw new IOException("no device connected");
        }

        byte[] frame = GrrRestarter.buildFrame(code);

        OutputStream out = port.getOutputStream();
        out.write(frame);
        out.flush();
    }

    /** Asks the device to stop and re-run the program stored in flash. */
    public synchronized void restart() throws IOException {
        sendControlCommand(GrrRestarter.GHP_CODE_RESTART);
    }

    /** Asks the device to execute the stored program now. */
    public synchronized void reexecute() throws IOException {
        sendControlCommand(GrrRestarter.GHP_CODE_REEXECUTE);
    }

    /** First available serial port that identifies as an RP2040 board. */
    public static Optional<SerialPort> find() {
        for (SerialPort candidate : SerialPort.getCommPorts()) {
            if (isRp2040(candidate)) {
                return Optional.of(candidate);
            }
        }

        return Optional.empty();
    }

    /**
     * Matches Raspberry Pi's USB vendor ID, or a port description mentioning
     * the RP2040/Pico for boards that enumerate with another vendor ID.
     */
    static boolean isRp2040(SerialPort candidate) {
        if (candidate.getVendorID() == RASPBERRY_PI_VID) {
            return true;
        }

        String details = (candidate.getPortDescription() + " "
                + candidate.getDescriptivePortName() + " "
                + candidate.getManufacturer())
                .toLowerCase(Locale.ROOT);

        return details.contains("rp2040")
                || details.contains("pico")
                || details.contains("raspberry pi");
    }
}
