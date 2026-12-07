package com.mongzera.grrstudio.lang.grrts;

import com.mongzera.grrstudio.stdlib.StandardLibrary;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Loads a Studio project into the virtual filesystem consumed by the GRR-TS
 * module linker, and defines where generated artifacts live.
 */
public final class GrrTsProject {

    private static final Set<String> SKIPPED_DIRECTORIES = Set.of(
            ".git", ".idea", ".mvn", "bin", "target", "node_modules"
    );

    private GrrTsProject() {
    }

    public static Map<String, String> loadSources(Path projectRoot)
            throws IOException {
        Map<String, String> files = new LinkedHashMap<>();
        Path root = projectRoot.toAbsolutePath().normalize();

        if (!Files.isDirectory(root)) {
            return files;
        }

        try (Stream<Path> paths = Files.walk(root)) {
            for (Path path : paths.toList()) {
                if (!Files.isRegularFile(path)) continue;
                if (!isGrrTsSource(path)) continue;

                Path relative = root.relativize(path);

                if (isSkipped(relative)) continue;

                files.put(
                        key(root, path),
                        Files.readString(path, StandardCharsets.UTF_8)
                );
            }
        }

        // Bundled modules are importable as "std/<file>.grrts" unless the
        // project ships its own file under the same path.
        for (Map.Entry<String, String> module
                : StandardLibrary.sources().entrySet()) {
            files.putIfAbsent(module.getKey(), module.getValue());
        }

        return files;
    }

    public static String key(Path projectRoot, Path file) {
        Path root = projectRoot.toAbsolutePath().normalize();
        Path source = file.toAbsolutePath().normalize();

        if (source.startsWith(root)) {
            return root.relativize(source).toString().replace('\\', '/');
        }

        Path fileName = source.getFileName();
        return fileName == null ? source.toString() : fileName.toString();
    }

    public static boolean isGrrTsSource(Path path) {
        String name = path.getFileName().toString().toLowerCase();
        return name.endsWith(".grrts") || name.endsWith(".ts");
    }

    public static String baseName(Path source) {
        String name = source.getFileName().toString();

        if (name.toLowerCase().endsWith(".grrts")) {
            return name.substring(0, name.length() - ".grrts".length());
        }

        if (name.toLowerCase().endsWith(".ts")) {
            return name.substring(0, name.length() - ".ts".length());
        }

        int dot = name.lastIndexOf('.');

        return dot > 0 ? name.substring(0, dot) : name;
    }

    public static Path generatedDirectory(Path projectRoot) {
        return projectRoot.toAbsolutePath().normalize()
                .resolve("bin")
                .resolve("grrts");
    }

    public static Path generatedSource(Path projectRoot, Path source) {
        return generatedDirectory(projectRoot)
                .resolve(baseName(source) + ".grr");
    }

    public static Path generatedObject(Path projectRoot, Path source) {
        return generatedDirectory(projectRoot)
                .resolve(baseName(source) + ".grr.o");
    }

    private static boolean isSkipped(Path relative) {
        for (Path segment : relative) {
            if (SKIPPED_DIRECTORIES.contains(segment.toString())) {
                return true;
            }
        }

        return false;
    }
}
