package com.mongzera.grrstudio.lang.grrts;

import com.mongzera.grrstudio.lang.grrts.GrrTsModel.GrrTsCompilationResult;
import com.mongzera.grrstudio.stdlib.StandardLibrary;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GrrTsStandardLibraryTest {

    private static GrrTsCompilationResult compile(
            String source,
            Map<String, String> files,
            String entryFile
    ) {
        return new GrrTsCompiler().compile(
                source, files, entryFile, Map.of()
        );
    }

    @Test
    void everyBundledModuleCompiles() throws IOException {
        for (StandardLibrary.Module module : StandardLibrary.MODULES) {
            String source = StandardLibrary.source(module);
            GrrTsCompilationResult result = compile(
                    source,
                    Map.of(),
                    "std/" + module.fileName()
            );

            assertTrue(
                    result.success(),
                    () -> module.id() + " failed: " + result.diagnostics()
            );

            assertTrue(
                    !StandardLibrary.declarations(module).isEmpty(),
                    module.id() + " exports no declarations"
            );
        }
    }

    @Test
    void stdImportResolvesThroughProjectLoader(@TempDir Path root)
            throws IOException {
        Files.writeString(
                root.resolve("main.grrts"),
                "import \"std/gpio.grrts\" as gpio;\n"
                        + "import \"std/math.grrts\" as math;\n\n"
                        + "gpio.init(1, gpio.OUTPUT, gpio.PULL_DOWN);\n"
                        + "gpio.write(1, 1);\n"
                        + "let highest: int32 = math.max(3, 7);\n"
        );

        Map<String, String> files = GrrTsProject.loadSources(root);

        assertTrue(files.containsKey("std/gpio.grrts"));
        assertTrue(files.containsKey("std/math.grrts"));

        GrrTsCompilationResult result = compile(
                files.get("main.grrts"),
                files,
                "main.grrts"
        );

        assertTrue(
                result.success(),
                () -> "unexpected diagnostics: " + result.diagnostics()
        );
        assertTrue(result.assembly().contains("gpio_init"));
        assertTrue(result.assembly().contains("INVOKE_NATIVE"));
    }

    @Test
    void projectFileShadowsBundledModule(@TempDir Path root)
            throws IOException {
        Path std = Files.createDirectories(root.resolve("std"));
        String custom = "export const ANSWER: int32 = 42;\n";

        Files.writeString(std.resolve("gpio.grrts"), custom);

        Map<String, String> files = GrrTsProject.loadSources(root);

        assertEquals(custom, files.get("std/gpio.grrts"));
    }
}
