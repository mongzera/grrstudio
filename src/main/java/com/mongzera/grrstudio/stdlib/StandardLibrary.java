package com.mongzera.grrstudio.stdlib;

import java.io.IOException;
import java.io.InputStream;
import java.net.JarURLConnection;
import java.net.URL;
import java.net.URLConnection;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The GRRVM standard library that ships inside the Studio jar. Its modules are
 * read-only resources under {@code /grrvm/std}, imported with
 * {@code import "std/<file>.grrts" as <name>;}.
 */
public final class StandardLibrary {

    public record Module(String id, String title, String description) {

        public String fileName() {
            return id + ".grrts";
        }

        public String importPath() {
            return "std/" + fileName();
        }

        public String importStatement() {
            return "import \"" + importPath() + "\" as " + id + ";";
        }
    }

    /** One exported top-level declaration, with its 1-based source line. */
    public record Declaration(int line, String text) {
    }

    /**
     * Metadata for the modules supplied with the project. Any additional
     * {@code .grrts} file placed under {@code grrvm/std} is discovered at
     * runtime and listed after these, so the viewer always mirrors the
     * resource folder.
     */
    private static final List<Module> KNOWN_MODULES = List.of(
            new Module(
                    "assert",
                    "Assertions & Panic",
                    "Panic binding plus boolean and integer assertions."
            ),
            new Module(
                    "gc",
                    "Garbage Collection",
                    "Heap dumps, runtime flags, and forced garbage collection."
            ),
            new Module(
                    "gpio",
                    "GPIO & Timing",
                    "Pin modes, pull resistors, reads, writes, and microsecond delays."
            ),
            new Module(
                    "heap",
                    "Heap Memory",
                    "Heap dump, compaction, and validation bindings."
            ),
            new Module(
                    "math",
                    "Math",
                    "Native float arithmetic and integer min/max/clamp helpers."
            ),
            new Module(
                    "telemetry",
                    "Telemetry",
                    "Telemetry flags, checkpoints, heap dumps, and timers."
            )
    );

    private static final String RESOURCE_ROOT = "/grrvm/std/";

    private static final String CACHE_DIRECTORY = ".grrstudio";

    public static final List<Module> MODULES = discoverModules();

    private StandardLibrary() {
    }

    /**
     * All bundled modules keyed by their import path, for injection into the
     * compiler's virtual project filesystem.
     */
    public static Map<String, String> sources() throws IOException {
        Map<String, String> sources = new LinkedHashMap<>();

        for (Module module : MODULES) {
            sources.put(module.importPath(), source(module));
        }

        return sources;
    }

    public static String source(Module module) throws IOException {
        Path workingCopy = sourceDirectory();

        if (workingCopy != null) {
            Path file = workingCopy.resolve(module.fileName());

            if (Files.isRegularFile(file)) {
                return Files.readString(file, StandardCharsets.UTF_8);
            }
        }

        String resource = RESOURCE_ROOT + module.fileName();

        try (InputStream input = StandardLibrary.class
                .getResourceAsStream(resource)) {

            if (input == null) {
                throw new IOException(
                        "Missing bundled standard library module: " + resource
                );
            }

            return new String(
                    input.readAllBytes(),
                    StandardCharsets.UTF_8
            );
        }
    }

    /**
     * Extracts a module to a per-user cache directory so the editor can open it
     * as a normal file. The editor still treats the tab as read-only.
     */
    public static Path materialize(Module module) throws IOException {
        Path directory = cacheDirectory();

        Files.createDirectories(directory);

        Path target = directory.resolve(module.fileName());
        String content = source(module);

        if (!Files.exists(target)
                || !Files.readString(target, StandardCharsets.UTF_8)
                        .equals(content)) {
            Files.writeString(target, content, StandardCharsets.UTF_8);
        }

        return target;
    }

    /**
     * True when {@code path} is a materialized standard library copy, which the
     * editor must always open read-only.
     */
    public static boolean isBundledSource(Path path) {
        return path.toAbsolutePath().normalize()
                .startsWith(cacheDirectory());
    }

    private static Path cacheDirectory() {
        return Path.of(
                System.getProperty("user.home"),
                CACHE_DIRECTORY,
                "stdlib",
                "std"
        ).toAbsolutePath().normalize();
    }

    private static List<Module> discoverModules() {
        Map<String, Module> known = new LinkedHashMap<>();

        for (Module module : KNOWN_MODULES) {
            known.put(module.id(), module);
        }

        List<Module> modules = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();

        for (String id : resourceModuleIds()) {
            Module module = known.get(id);

            if (module == null) {
                module = new Module(
                        id,
                        prettify(id),
                        "Bundled GRRVM standard library module."
                );
            }

            modules.add(module);
            seen.add(id);
        }

        for (Module module : KNOWN_MODULES) {
            if (seen.add(module.id())) {
                modules.add(module);
            }
        }

        return List.copyOf(modules);
    }

    /**
     * Lists the {@code .grrts} files next to this class, whether the Studio
     * runs from {@code target/classes} or from a packaged jar.
     */
    private static List<String> resourceModuleIds() {
        Path workingCopy = sourceDirectory();

        if (workingCopy != null) {
            try (var files = Files.list(workingCopy)) {
                return files
                        .map(path -> path.getFileName().toString())
                        .filter(name -> name.endsWith(".grrts"))
                        .map(name -> name.substring(
                                0, name.length() - ".grrts".length()
                        ))
                        .sorted()
                        .toList();
            } catch (IOException ignored) {
                // Fall back to the classpath copy.
            }
        }

        try {
            URL url = StandardLibrary.class.getResource(RESOURCE_ROOT);

            if (url == null) return List.of();

            if ("file".equals(url.getProtocol())) {
                try (var files = Files.list(Path.of(url.toURI()))) {
                    return files
                            .map(path -> path.getFileName().toString())
                            .filter(name -> name.endsWith(".grrts"))
                            .map(name -> name.substring(
                                    0, name.length() - ".grrts".length()
                            ))
                            .sorted()
                            .toList();
                }
            }

            URLConnection connection = url.openConnection();

            if (connection instanceof JarURLConnection jar) {
                String prefix = RESOURCE_ROOT.substring(1);
                List<String> ids = new ArrayList<>();
                var entries = jar.getJarFile().entries();

                while (entries.hasMoreElements()) {
                    String name = entries.nextElement().getName();

                    if (!name.startsWith(prefix)
                            || !name.endsWith(".grrts")
                            || name.indexOf('/', prefix.length()) >= 0) {
                        continue;
                    }

                    ids.add(name.substring(
                            prefix.length(),
                            name.length() - ".grrts".length()
                    ));
                }

                ids.sort(String::compareTo);
                return ids;
            }
        } catch (Exception ignored) {
            // Fall back to the known modules below.
        }

        return List.of();
    }

    /**
     * When the Studio runs from a source checkout, read the files under
     * {@code src/main/resources/grrvm/std} directly so the viewer always shows
     * the working copy instead of a stale {@code target/classes} copy.
     */
    private static Path sourceDirectory() {
        for (String candidate : List.of(
                "src/main/resources/grrvm/std",
                "resources/grrvm/std"
        )) {
            Path path = Path.of(candidate);

            if (Files.isDirectory(path)) {
                return path;
            }
        }

        return null;
    }

    private static String prettify(String id) {
        String spaced = id.replace('_', ' ');

        return spaced.isEmpty()
                ? spaced
                : Character.toUpperCase(spaced.charAt(0))
                + spaced.substring(1);
    }

    public static List<Declaration> declarations(Module module)
            throws IOException {
        List<Declaration> declarations = new ArrayList<>();
        String[] lines = source(module).split("\n", -1);

        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].strip();

            if (!line.startsWith("export ")) continue;

            int brace = line.indexOf('{');

            if (brace >= 0) {
                line = line.substring(0, brace).strip();
            }

            declarations.add(new Declaration(i + 1, line));
        }

        return declarations;
    }
}
