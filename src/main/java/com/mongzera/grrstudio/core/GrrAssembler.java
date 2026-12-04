package com.mongzera.grrstudio.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * Runs the GRR assembler ({@code lib/grrasm.jar}) on a .grr source file.
 *
 * <p>The assembler is a standalone executable jar:
 * {@code grrasm <file>.grr > <file>.grr.o}.</p>
 */
public final class GrrAssembler {

    private static final String JAR_PROPERTY = "grrasm.jar";
    private static final Path DEFAULT_JAR = Path.of("lib", "grrasm.jar");

    private final Path jar;

    public GrrAssembler() {
        this(resolveJar());
    }

    public GrrAssembler(Path jar) {
        this.jar = jar;
    }

    /**
     * Assembles {@code source} into {@code <projectRoot>/bin/<name>.grr.o},
     * creating the bin directory when needed and replacing any existing
     * output.
     *
     * @return the generated object file
     * @throws IOException if the assembler is missing, fails, or cannot write
     */
    public Path assemble(Path source, Path projectRoot) throws IOException {
        return assembleInto(
                source,
                projectRoot.toAbsolutePath().normalize().resolve("bin")
        );
    }

    /**
     * Assembles {@code source} into {@code outputDirectory}, creating that
     * directory when needed and replacing any existing output. This is used by
     * the GRR-TS extension so generated artifacts do not share the normal
     * {@code bin} namespace with hand-written .grr builds.
     */
    public Path assembleInto(
            Path source,
            Path outputDirectory
    ) throws IOException {
        Path input = source.toAbsolutePath().normalize();
        Path assembler = jar.toAbsolutePath().normalize();
        Path outputDir = outputDirectory.toAbsolutePath().normalize();

        if (!Files.isRegularFile(input)) {
            throw new IOException("File not found: " + input);
        }

        if (!Files.isRegularFile(assembler)) {
            throw new IOException("Assembler not found: " + assembler);
        }

        Files.createDirectories(outputDir);

        Path output = outputDir.resolve(
                objectName(input.getFileName().toString())
        );

        ProcessBuilder builder = new ProcessBuilder(
                javaExecutable().toString(),
                "-jar", assembler.toString(),
                input.toString()
        );

        builder.redirectOutput(output.toFile());

        Process process = builder.start();
        String error;

        try (var stream = process.getErrorStream()) {
            error = new String(stream.readAllBytes(), StandardCharsets.UTF_8)
                    .trim();
        }

        int exitCode;

        try {
            exitCode = process.waitFor();
        } catch (InterruptedException e) {
            process.destroy();
            Thread.currentThread().interrupt();
            throw new IOException("Assembly interrupted.", e);
        }

        if (exitCode != 0) {
            String outputText = "";

            // The assembler reports parse errors on stdout, which lands in
            // the redirected output file. Recover that message if possible.
            try {
                outputText = Files.readString(output, StandardCharsets.UTF_8)
                        .trim();
            } catch (IOException ignored) {
                // Output is missing or not text; use stderr instead.
            }

            Files.deleteIfExists(output);

            String message = !outputText.isEmpty()
                    ? outputText
                    : (!error.isEmpty()
                            ? error
                            : "Assembler exited with code " + exitCode);

            throw new IOException(message);
        }

        moveDumpFile(input, outputDir);

        return output;
    }

    public static String objectName(String fileName) {
        String base = fileName.endsWith(".grr")
                ? fileName.substring(0, fileName.length() - ".grr".length())
                : fileName;

        return base + ".grr.o";
    }

    private static void moveDumpFile(Path input, Path outputDirectory) {
        Path dump = input.resolveSibling(input.getFileName() + ".dump.txt");

        if (!Files.isRegularFile(dump)) return;

        try {
            Files.move(
                    dump,
                    outputDirectory.resolve(dump.getFileName()),
                    StandardCopyOption.REPLACE_EXISTING
            );
        } catch (IOException ignored) {
            // Keep the object file even if the debug dump cannot be moved.
        }
    }

    private static Path resolveJar() {
        String override = System.getProperty(JAR_PROPERTY);

        if (override != null && !override.isBlank()) {
            return Path.of(override);
        }

        if (Files.isRegularFile(DEFAULT_JAR)) {
            return DEFAULT_JAR;
        }

        // When launched from target/classes, look for lib/ in the project root.
        try {
            Path location = Path.of(GrrAssembler.class
                    .getProtectionDomain()
                    .getCodeSource()
                    .getLocation()
                    .toURI());

            Path base = Files.isDirectory(location)
                    ? location
                    : location.getParent();

            for (int i = 0; i < 3 && base != null; i++, base = base.getParent()) {
                Path candidate = base.resolve("lib").resolve("grrasm.jar");

                if (Files.isRegularFile(candidate)) {
                    return candidate;
                }
            }
        } catch (Exception ignored) {
            // Fall through to the default path for the error message.
        }

        return DEFAULT_JAR;
    }

    private static Path javaExecutable() {
        boolean windows = System.getProperty("os.name", "")
                .toLowerCase()
                .contains("win");

        return Path.of(
                System.getProperty("java.home"),
                "bin",
                windows ? "java.exe" : "java"
        );
    }
}
