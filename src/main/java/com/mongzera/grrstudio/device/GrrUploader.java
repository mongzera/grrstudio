package com.mongzera.grrstudio.device;

import com.fazecast.jSerialComm.SerialPort;
import com.fazecast.jSerialComm.SerialPortTimeoutException;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.function.Consumer;
import java.util.zip.CRC32;

/**
 * Uploads a compiled {@code .grr.o} image to a GRRVM device using the
 * "grr-upload v1" protocol (see {@code upload_grr.py} for the reference
 * implementation).
 */
public final class GrrUploader {

    private static final int PROTOCOL_VERSION = 1;
    private static final int IMAGE_FORMAT_VERSION = 1;
    private static final int CHUNK_SIZE = 256;
    private static final int HEADER_PAYLOAD_SIZE = 48;
    private static final int RESP_FRAME_SIZE = 13;

    private static final byte FRAME_HEADER = 0x01;
    private static final byte FRAME_CHUNK = 0x02;
    private static final byte FRAME_RESP = (byte) 0x80;

    private static final int RESP_OK = 0x00;
    private static final int RESP_VERIFIED = 0x01;
    private static final int RESP_ERR_BAD_VERSION = 0x02;
    private static final int RESP_ERR_BAD_LENGTH = 0x03;
    private static final int RESP_ERR_FORMAT = 0x04;
    private static final int RESP_ERR_SEQ = 0x05;
    private static final int RESP_ERR_CRC = 0x06;
    private static final int RESP_ERR_FLASH = 0x07;
    private static final int RESP_ERR_HASH = 0x08;
    private static final int RESP_ERR_STRUCTURE = 0x09;
    private static final int RESP_ERR_VM_MEMORY = 0x0A;
    private static final int RESP_ERR_BUSY = 0x0B;
    private static final int RESP_ERR_FRAME = 0x0C;
    private static final int RESP_ERR_CANCELLED = 0x0D;

    private static final int BAUD_RATE = 115200;
    private static final int CHUNK_TIMEOUT_MS = 2000;
    private static final int HEADER_TIMEOUT_MS = 3000;
    private static final int VERIFY_TIMEOUT_MS = 30000;
    private static final int RETRIES = 3;

    /**
     * Uploads {@code image}. The port must not be open elsewhere.
     *
     * @param log receives progress and diagnostic lines
     * @throws IOException when the image is invalid, the port cannot be
     *         opened, or the device rejects/times out the transfer
     */
    public void upload(String portName, Path image, Consumer<String> log)
            throws IOException {
        byte[] bytes = Files.readAllBytes(image);

        if (bytes.length == 0) {
            throw new IOException(image + " is empty");
        }

        if (bytes.length % 4 != 0) {
            throw new IOException(
                    image + " is " + bytes.length + " bytes - not a multiple"
                            + " of 4, so it cannot be a .grr.o word stream"
            );
        }

        byte[] digest = sha256(bytes);

        log.accept("image:    " + image + " (" + bytes.length + " bytes)");
        log.accept("sha256:   " + hex(digest));
        log.accept("port:     " + portName);

        SerialPort port = SerialPort.getCommPort(portName);

        port.setBaudRate(BAUD_RATE);
        port.setNumDataBits(8);
        port.setNumStopBits(SerialPort.ONE_STOP_BIT);
        port.setParity(SerialPort.NO_PARITY);
        port.setFlowControl(SerialPort.FLOW_CONTROL_DISABLED);
        port.setComPortTimeouts(
                SerialPort.TIMEOUT_READ_SEMI_BLOCKING,
                100,
                0
        );

        if (!port.openPort()) {
            throw new IOException(
                    "Could not open " + portName
                            + " (error " + port.getLastErrorCode() + ")"
            );
        }

        try (InputStream in = port.getInputStream();
             OutputStream out = port.getOutputStream()) {

            Transport transport = new Transport(in, out);
            transport.drain();

            sendHeader(transport, bytes, digest, log);
            sendChunks(transport, bytes, log);
            awaitVerification(transport, log);

        } finally {
            port.closePort();
        }
    }

    private void sendHeader(
            Transport transport,
            byte[] image,
            byte[] digest,
            Consumer<String> log
    ) throws IOException {
        byte[] header = buildHeader(image, digest);

        for (int attempt = 1; attempt <= RETRIES; attempt++) {
            transport.write(header);

            Response response = transport.readResponse(HEADER_TIMEOUT_MS);

            if (response == null) {
                log.accept("  no response to header (attempt "
                        + attempt + "/" + RETRIES + ")");
                continue;
            }

            if (response.status == RESP_OK && response.ack == 0x01) {
                log.accept("  READY (chunk size " + response.aux + ")");
                return;
            }

            throw new IOException(
                    "Device rejected the header: " + hint(response.status)
            );
        }

        throw new IOException(
                "Device never answered READY - is it plugged in, running"
                        + " GRRVM firmware, and on the right serial port?"
        );
    }

    private void sendChunks(
            Transport transport,
            byte[] image,
            Consumer<String> log
    ) throws IOException {
        int totalChunks = (image.length + CHUNK_SIZE - 1) / CHUNK_SIZE;
        int index = 0;
        int retriesUsed = 0;

        while (index < totalChunks) {
            int offset = index * CHUNK_SIZE;
            int length = Math.min(CHUNK_SIZE, image.length - offset);
            byte[] chunk = Arrays.copyOfRange(image, offset, offset + length);

            transport.write(buildChunk(index, chunk));

            Response response = transport.readResponse(CHUNK_TIMEOUT_MS);

            if (response == null) {
                if (retriesUsed >= RETRIES) {
                    throw new IOException(
                            "Timeout waiting for ACK of chunk " + index
                    );
                }

                retriesUsed++;
                log.accept("  timeout on chunk " + index + ", resending ("
                        + retriesUsed + "/" + RETRIES + ")");
                continue;
            }

            if (response.status == RESP_OK
                    && response.ack == 0x02
                    && response.aux == index) {

                index++;

                if (index % 16 == 0 || index == totalChunks) {
                    int percent = 100 * index / totalChunks;
                    log.accept("  " + index + "/" + totalChunks
                            + " chunks (" + percent + "%)");
                }

                continue;
            }

            if (response.status == RESP_ERR_SEQ) {
                if (response.aux <= index && retriesUsed < RETRIES) {
                    retriesUsed++;
                    index = response.aux;
                    log.accept("  device expects chunk " + response.aux
                            + ", resuming");
                    continue;
                }

                throw new IOException(
                        "Sequence error, device expects chunk " + response.aux
                );
            }

            if (response.status == RESP_ERR_CRC) {
                if (retriesUsed >= RETRIES) {
                    throw new IOException("Chunk " + response.aux
                            + " failed CRC " + RETRIES + " times");
                }

                retriesUsed++;
                index = response.aux;
                log.accept("  CRC error on chunk " + response.aux
                        + ", resending");
                continue;
            }

            throw new IOException(
                    "Chunk " + index + " rejected: " + hint(response.status)
            );
        }
    }

    private void awaitVerification(Transport transport, Consumer<String> log)
            throws IOException {
        log.accept("  image sent, waiting for device verification...");

        Response response = transport.readResponse(VERIFY_TIMEOUT_MS);

        if (response == null) {
            throw new IOException(
                    "Timeout waiting for the final verification - the upload"
                            + " is incomplete; run the upload again"
            );
        }

        if (response.status == RESP_VERIFIED) {
            log.accept(
                    "SUCCESS: device verified SHA-256, validated the binary"
                            + " and installed the program."
            );
            return;
        }

        if (response.status == RESP_OK && response.ack == 0x01) {
            throw new IOException(
                    "Device re-answered READY instead of VERIFIED;"
                            + " re-run the upload"
            );
        }

        throw new IOException(
                "Device rejected the image: " + hint(response.status)
        );
    }

    // ==========================
    // Frame construction
    // ==========================

    private static byte[] buildHeader(byte[] image, byte[] digest) {
        ByteBuffer payload = ByteBuffer
                .allocate(HEADER_PAYLOAD_SIZE)
                .order(ByteOrder.LITTLE_ENDIAN);

        payload.put((byte) PROTOCOL_VERSION);
        payload.put((byte) 0);
        payload.putShort((short) IMAGE_FORMAT_VERSION);
        payload.putInt(image.length);
        payload.putInt(CHUNK_SIZE);
        payload.put(digest);
        payload.putInt(crc32(payload.array(), 0, 44));

        ByteBuffer frame = ByteBuffer
                .allocate(1 + 4 + HEADER_PAYLOAD_SIZE)
                .order(ByteOrder.LITTLE_ENDIAN);

        frame.put(FRAME_HEADER);
        frame.putInt(HEADER_PAYLOAD_SIZE);
        frame.put(payload.array());

        return frame.array();
    }

    private static byte[] buildChunk(int index, byte[] data) {
        ByteBuffer body = ByteBuffer
                .allocate(8 + data.length)
                .order(ByteOrder.LITTLE_ENDIAN);

        body.putInt(index);
        body.putInt(data.length);
        body.put(data);

        byte[] bodyBytes = body.array();

        ByteBuffer frame = ByteBuffer
                .allocate(1 + 4 + bodyBytes.length + 4)
                .order(ByteOrder.LITTLE_ENDIAN);

        frame.put(FRAME_CHUNK);
        frame.putInt(bodyBytes.length + 4);
        frame.put(bodyBytes);
        frame.putInt(crc32(bodyBytes, 0, bodyBytes.length));

        return frame.array();
    }

    // ==========================
    // Helpers
    // ==========================

    private static byte[] sha256(byte[] image) throws IOException {
        try {
            return MessageDigest.getInstance("SHA-256").digest(image);
        } catch (NoSuchAlgorithmException e) {
            throw new IOException("SHA-256 is not available", e);
        }
    }

    private static int crc32(byte[] data, int offset, int length) {
        CRC32 crc = new CRC32();
        crc.update(data, offset, length);
        return (int) crc.getValue();
    }

    private static String hex(byte[] bytes) {
        StringBuilder builder = new StringBuilder(bytes.length * 2);

        for (byte value : bytes) {
            builder.append(String.format("%02x", value & 0xFF));
        }

        return builder.toString();
    }

    private static String hint(int status) {
        return switch (status) {
            case RESP_ERR_BAD_VERSION ->
                    "device speaks an older/newer protocol version";
            case RESP_ERR_BAD_LENGTH ->
                    "image length/chunk size invalid for device storage";
            case RESP_ERR_FORMAT ->
                    "unsupported guest-image format version";
            case RESP_ERR_SEQ ->
                    "chunk sequence error";
            case RESP_ERR_CRC ->
                    "chunk checksum mismatch";
            case RESP_ERR_FLASH ->
                    "device flash erase/program failed";
            case RESP_ERR_HASH ->
                    "stored bytes do not match the SHA-256";
            case RESP_ERR_STRUCTURE ->
                    "image failed structural validation on the device";
            case RESP_ERR_VM_MEMORY ->
                    "not enough VM memory on the device for this image";
            case RESP_ERR_BUSY ->
                    "device not ready (retry)";
            case RESP_ERR_FRAME ->
                    "malformed frame (retry)";
            case RESP_ERR_CANCELLED ->
                    "transfer cancelled";
            default -> String.format("0x%02X", status);
        };
    }

    private record Response(int status, int ack, int aux) {
    }

    private static final class Transport {

        private final InputStream in;
        private final OutputStream out;

        private byte[] buffer = new byte[0];

        Transport(InputStream in, OutputStream out) {
            this.in = in;
            this.out = out;
        }

        void write(byte[] data) throws IOException {
            out.write(data);
            out.flush();
        }

        void drain() throws IOException {
            long deadline = System.currentTimeMillis() + 200;
            byte[] scratch = new byte[1024];

            while (System.currentTimeMillis() < deadline) {
                try {
                    if (in.read(scratch) < 0) {
                        return;
                    }
                } catch (SerialPortTimeoutException ignored) {
                    // No pending bytes; keep draining until the deadline.
                }
            }
        }

        Response readResponse(long timeoutMs) throws IOException {
            long deadline = System.currentTimeMillis() + timeoutMs;
            byte[] scratch = new byte[1024];

            while (System.currentTimeMillis() < deadline) {
                int start = findResponseStart();

                if (start >= 0 && buffer.length >= start + RESP_FRAME_SIZE) {
                    byte[] frame = Arrays.copyOfRange(
                            buffer,
                            start,
                            start + RESP_FRAME_SIZE
                    );

                    buffer = Arrays.copyOfRange(
                            buffer,
                            start + RESP_FRAME_SIZE,
                            buffer.length
                    );

                    Response parsed = parse(frame);

                    if (parsed != null) {
                        return parsed;
                    }

                    continue;
                }

                int count;

                try {
                    count = in.read(scratch);
                } catch (SerialPortTimeoutException e) {
                    count = 0;
                }

                if (count < 0) {
                    return null;
                }

                if (count > 0) {
                    buffer = concat(buffer, scratch, count);
                }

                // Drop leading noise, but never a start marker that just
                // arrived in this read.
                if (findResponseStart() < 0 && buffer.length > 4) {
                    buffer = Arrays.copyOfRange(
                            buffer,
                            buffer.length - 4,
                            buffer.length
                    );
                }
            }

            return null;
        }

        private int findResponseStart() {
            for (int i = 0; i + 5 <= buffer.length; i++) {
                if (buffer[i] == FRAME_RESP
                        && buffer[i + 1] == 8
                        && buffer[i + 2] == 0
                        && buffer[i + 3] == 0
                        && buffer[i + 4] == 0) {
                    return i;
                }
            }

            return -1;
        }

        private static Response parse(byte[] frame) {
            if (frame.length != RESP_FRAME_SIZE || frame[0] != FRAME_RESP) {
                return null;
            }

            ByteBuffer wrapped = ByteBuffer
                    .wrap(frame)
                    .order(ByteOrder.LITTLE_ENDIAN);

            if (wrapped.getInt(1) != 8) {
                return null;
            }

            int status = frame[5] & 0xFF;
            int ack = frame[6] & 0xFF;
            int aux = wrapped.getInt(9);

            return new Response(status, ack, aux);
        }

        private static byte[] concat(byte[] first, byte[] second, int length) {
            byte[] result = Arrays.copyOf(first, first.length + length);
            System.arraycopy(second, 0, result, first.length, length);
            return result;
        }
    }
}
