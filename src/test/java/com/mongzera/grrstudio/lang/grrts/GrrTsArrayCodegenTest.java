package com.mongzera.grrstudio.lang.grrts;

import com.mongzera.grrstudio.lang.grrts.GrrTsModel.GlobalDataDeclaration;
import com.mongzera.grrstudio.lang.grrts.GrrTsModel.GrrTsCompilationResult;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GrrTsArrayCodegenTest {

    private static final String ENTRY = "src/main.grrts";

    private static GrrTsCompilationResult compile(String source) {
        return compile(source, Map.of(), ENTRY);
    }

    private static GrrTsCompilationResult compile(
            String source,
            Map<String, String> files,
            String entryFile
    ) {
        return new GrrTsCompiler().compile(source, files, entryFile, Map.of());
    }

    private static List<String> instructions(
            GrrTsCompilationResult result,
            String subroutine
    ) {
        return result.asmLines().stream()
                .filter(line -> subroutine.equals(line.subroutine))
                .filter(line -> !line.isCommentOrDirective)
                .map(line -> line.text.trim())
                .toList();
    }

    private static long count(List<String> instructions, String instruction) {
        return instructions.stream()
                .filter(instruction::equals)
                .count();
    }

    private static void assertOrdered(
            List<String> instructions,
            String... expected
    ) {
        int cursor = 0;

        for (String instruction : expected) {
            int found = -1;

            for (int i = cursor; i < instructions.size(); i++) {
                if (instructions.get(i).equals(instruction)) {
                    found = i;
                    break;
                }
            }

            if (found < 0) {
                throw new AssertionError(
                        "Expected ordered " + Arrays.toString(expected)
                                + " but '" + instruction + "' is missing after "
                                + "index " + cursor + "\n" + instructions
                );
            }

            cursor = found + 1;
        }
    }

    private static void assertAdjacent(
            List<String> instructions,
            String first,
            String second
    ) {
        for (int i = 0; i + 1 < instructions.size(); i++) {
            if (instructions.get(i).equals(first)
                    && instructions.get(i + 1).equals(second)) {
                return;
            }
        }

        throw new AssertionError(
                "Expected '" + first + "' immediately followed by '" + second
                        + "'\n" + instructions
        );
    }

    private static GlobalDataDeclaration declaration(
            GrrTsCompilationResult result,
            String section,
            String varName
    ) {
        return result.globalDataDeclarations().stream()
                .filter(d -> d.sectionName.equals(section)
                        && d.varName.equals(varName))
                .findFirst()
                .orElseThrow(() -> new AssertionError(
                        "No data declaration " + section + "." + varName
                                + "\n" + dump(result)
                ));
    }

    private static void assertDiagnostic(
            GrrTsCompilationResult result,
            String code
    ) {
        assertFalse(result.success(), () -> dump(result));
        assertTrue(
                result.diagnostics().stream()
                        .anyMatch(d -> d.code().equals(code)
                                && d.severity().equals("error")),
                () -> "Expected diagnostic " + code + "\n" + dump(result)
        );
    }

    private static String dump(GrrTsCompilationResult result) {
        StringBuilder builder = new StringBuilder("diagnostics:\n");

        for (var diagnostic : result.diagnostics()) {
            builder.append("  ")
                    .append(diagnostic.code())
                    .append(' ')
                    .append(diagnostic.format())
                    .append('\n');
        }

        builder.append("data declarations:\n");

        for (GlobalDataDeclaration data : result.globalDataDeclarations()) {
            builder.append("  ")
                    .append(data.sectionName)
                    .append(' ')
                    .append(data.varName)
                    .append(" = ")
                    .append(data.valueStr)
                    .append('\n');
        }

        builder.append("assembly:\n").append(result.assembly());
        return builder.toString();
    }

    @Nested
    class ConstArrayDataSections {

        @Test
        void oneDimensionalConstArrayIsStaticData() {
            GrrTsCompilationResult result = compile("""
                    const table : int32[3] = [10, 20, 30];
                    let x : int32 = table[1];
                    """);

            assertTrue(result.success(), () -> dump(result));

            GlobalDataDeclaration table = declaration(
                    result, ":=_const_data", "table"
            );
            assertTrue(table.isConst);
            assertEquals("int32", table.typeName);
            assertEquals("10, 20, 30", table.valueStr);
            assertTrue(result.heapAllocations().isEmpty());

            List<String> global = instructions(result, "_global");
            assertOrdered(
                    global,
                    "PUSH_ADDR _const_data.table",
                    "PUSH 1",
                    "ADD",
                    "H_LOAD"
            );
            assertEquals(0, count(global, "H_ALLOC"));
            assertEquals(0, count(global, "H_FREE"));
        }

        @Test
        void twoDimensionalConstArrayIsFlattenedInHornerOrder() {
            GrrTsCompilationResult result = compile("""
                    const grid : int32[2][3] = [[1, 2, 3], [4, 5, 6]];
                    let v : int32 = grid[1][2];
                    """);

            assertTrue(result.success(), () -> dump(result));
            assertEquals(
                    "1, 2, 3, 4, 5, 6",
                    declaration(result, ":=_const_data", "grid").valueStr
            );

            assertOrdered(
                    instructions(result, "_global"),
                    "PUSH_ADDR _const_data.grid",
                    "PUSH 5",
                    "ADD",
                    "H_LOAD"
            );
        }

        @Test
        void threeDimensionalConstArrayUsesHornerOffsets() {
            GrrTsCompilationResult result = compile("""
                    const cube : int32[2][3][4] = [
                        [[1, 2, 3, 4], [5, 6, 7, 8], [9, 10, 11, 12]],
                        [[13, 14, 15, 16], [17, 18, 19, 20], [21, 22, 23, 24]]
                    ];
                    function at(): int32 {
                        return cube[1][2][3];
                    }
                    """);

            assertTrue(result.success(), () -> dump(result));
            assertEquals(
                    "1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, "
                            + "17, 18, 19, 20, 21, 22, 23, 24",
                    declaration(result, ":=_const_data", "cube").valueStr
            );

            assertOrdered(
                    instructions(result, "at"),
                    "PUSH_ADDR _const_data.cube",
                    "PUSH 23",
                    "ADD",
                    "H_LOAD"
            );
        }

        @Test
        void dynamicThreeDimensionalIndexUsesHornerStrides() {
            GrrTsCompilationResult result = compile("""
                    const cube : int32[2][3][4] = [
                        [[1, 2, 3, 4], [5, 6, 7, 8], [9, 10, 11, 12]],
                        [[13, 14, 15, 16], [17, 18, 19, 20], [21, 22, 23, 24]]
                    ];
                    function at(i: int32, j: int32, k: int32): int32 {
                        return cube[i][j][k];
                    }
                    """);

            assertTrue(result.success(), () -> dump(result));
            assertOrdered(
                    instructions(result, "at"),
                    "PUSH 3",
                    "MUL",
                    "PUSH 4",
                    "MUL"
            );
        }

        @Test
        void sizedParameterUsesDeclaredHornerStride() {
            GrrTsCompilationResult result = compile("""
                    function at(grid: float[2][3], i: int32, j: int32): float {
                        return grid[i][j];
                    }
                    """);

            assertTrue(result.success(), () -> dump(result));
            assertOrdered(
                    instructions(result, "at"),
                    "PUSH 3",
                    "MUL",
                    "ADD",
                    "H_LOAD"
            );
        }

        @Test
        void sizedParameterLiteralIndexUsesHornerOffset() {
            GrrTsCompilationResult result = compile("""
                    function at(grid: float[2][3]): float {
                        return grid[1][2];
                    }
                    """);

            assertTrue(result.success(), () -> dump(result));
            assertOrdered(
                    instructions(result, "at"),
                    "PUSH 5",
                    "ADD",
                    "H_LOAD"
            );
        }

        @Test
        void unsizedParameterReceivesShapeFromCallSite() {
            GrrTsCompilationResult result = compile("""
                    let grid : float[][] =
                        [[1.1, 1.2, 1.3], [2.1, 2.2, 2.3]];
                    function at(g: float[][], i: int32, j: int32): float {
                        return g[i][j];
                    }
                    function callIt(): float {
                        return at(grid, 1, 2);
                    }
                    """);

            assertTrue(result.success(), () -> dump(result));

            assertOrdered(
                    instructions(result, "callIt"),
                    "PUSH_ADDR _data.grid",
                    "PUSH 1",
                    "PUSH 2",
                    "PUSH 3",
                    "CALL at"
            );

            // g -> L0, i -> L1, j -> L2, hidden row width -> L3
            assertOrdered(
                    instructions(result, "at"),
                    "LOAD_L 3",
                    "MUL"
            );
        }

        @Test
        void forwardingUnsizedArrayPassesItsHiddenShape() {
            GrrTsCompilationResult result = compile("""
                    function at(g: float[][], i: int32, j: int32): float {
                        return g[i][j];
                    }
                    function outer(
                        g: float[][], i: int32, j: int32
                    ): float {
                        return at(g, i, j);
                    }
                    """);

            assertTrue(result.success(), () -> dump(result));
            assertOrdered(
                    instructions(result, "outer"),
                    "LOAD_L 0",
                    "LOAD_L 1",
                    "LOAD_L 2",
                    "LOAD_L 3",
                    "CALL at"
            );
        }

        @Test
        void arrayLiteralShapeMustFitDeclaredDimensions() {
            GrrTsCompilationResult result = compile("""
                    let bad : float[3][2] =
                        [[1.1, 1.2, 1.3], [2.1, 2.2, 2.3]];
                    """);

            assertDiagnostic(result, "GRR-HEAP-515");
        }

        @Test
        void constArrayWithoutInitializerIsZeroFilled() {
            GrrTsCompilationResult result = compile("""
                    const empty : int32[2][2];
                    """);

            assertTrue(result.success(), () -> dump(result));
            assertEquals(
                    "0, 0, 0, 0",
                    declaration(result, ":=_const_data", "empty").valueStr
            );
        }

        @Test
        void constArrayRejectsDynamicInitializers() {
            assertDiagnostic(compile("""
                    let n : int32 = 3;
                    const values : int32[2] = [n, 1];
                    """), "GRR-HEAP-511");

            assertDiagnostic(compile("""
                    const values : int32[2] = new int32[2];
                    """), "GRR-HEAP-511");

            assertDiagnostic(compile("""
                    let source : int32[2] = [1, 2];
                    const copy : int32[2] = source;
                    """), "GRR-HEAP-511");
        }

        @Test
        void constArrayRejectsOverCapacityLiteral() {
            assertDiagnostic(compile("""
                    const values : int32[2] = [1, 2, 3];
                    """), "GRR-HEAP-502");
        }

        @Test
        void constArrayRequiresKnownSize() {
            assertDiagnostic(compile("""
                    const values : int32[];
                    """), "GRR-HEAP-503");
        }
    }

    @Nested
    class ModuleSections {

        private static final String MODULE = """
                export const limits : int32[2] = [5, 6];
                export let dynamic : int32[3];
                export function read(): int32 {
                    const local : int32[2] = [1, 2];
                    return local[0] + limits[1];
                }
                """;

        @Test
        void moduleArraysUseModuleQualifiedSections() {
            GrrTsCompilationResult result = compile("""
                    import "./lib.grrts" as lib;
                    let x : int32 = lib.limits[0] + lib.dynamic[1] + lib.read();
                    """, Map.of("src/lib.grrts", MODULE), ENTRY);

            assertTrue(result.success(), () -> dump(result));

            GlobalDataDeclaration limits = declaration(
                    result, ":=_const_lib", "limits"
            );
            assertTrue(limits.isConst);
            assertEquals("5, 6", limits.valueStr);

            GlobalDataDeclaration dynamic = declaration(
                    result, ":=lib", "dynamic"
            );
            assertFalse(dynamic.isConst);
            assertEquals("int32", dynamic.typeName);
            assertEquals("0, 0, 0", dynamic.valueStr);

            assertEquals(
                    "0",
                    declaration(result, ":=_data", "x").valueStr
            );

            List<String> global = instructions(result, "_global");
            assertTrue(global.contains("PUSH_ADDR _const_lib.limits"));
            assertTrue(global.contains("PUSH_ADDR lib.dynamic"));
            assertEquals(0, count(global, "H_ALLOC"));
            assertEquals(0, count(global, "H_FREE"));
        }

        @Test
        void moduleLocalConstArrayIsHoistedIntoModuleSection() {
            GrrTsCompilationResult result = compile("""
                    import "./lib.grrts" as lib;
                    let x : int32 = lib.read();
                    """, Map.of("src/lib.grrts", MODULE), ENTRY);

            assertTrue(result.success(), () -> dump(result));

            Set<String> moduleConstSymbols = result.globalDataDeclarations()
                    .stream()
                    .filter(d -> d.sectionName.equals(":=_const_lib"))
                    .map(d -> d.varName)
                    .collect(Collectors.toSet());

            assertTrue(moduleConstSymbols.contains("limits"));
            assertTrue(
                    moduleConstSymbols.stream().anyMatch(
                            name -> name.endsWith("_local")
                    ),
                    () -> dump(result)
            );

            assertTrue(
                    result.assembly().contains(
                            "PUSH_ADDR _const_lib.lib_read_local"
                    ),
                    () -> dump(result)
            );
        }

        @Test
        void localConstArraysInDifferentFunctionsGetUniqueSymbols() {
            GrrTsCompilationResult result = compile("""
                    function first(): int32 {
                        const c : int32[2] = [1, 2];
                        return c[0];
                    }
                    function second(): int32 {
                        const c : int32[2] = [3, 4];
                        return c[0];
                    }
                    """);

            assertTrue(result.success(), () -> dump(result));

            Set<String> symbols = result.globalDataDeclarations().stream()
                    .filter(d -> d.sectionName.equals(":=_const_data"))
                    .map(d -> d.varName)
                    .collect(Collectors.toSet());

            assertEquals(2, symbols.size(), () -> dump(result));
            assertTrue(symbols.contains("first_c"), () -> dump(result));
            assertTrue(symbols.contains("second_c"), () -> dump(result));
        }

        @Test
        void repeatedConstArrayNamesInOneFunctionStayDistinct() {
            GrrTsCompilationResult result = compile("""
                    function f(): int32 {
                        let total : int32 = 0;
                        {
                            const c : int32[2] = [1, 2];
                            total = c[0];
                        }
                        {
                            const c : int32[2] = [3, 4];
                            total = total + c[0];
                        }
                        return total;
                    }
                    """);

            assertTrue(result.success(), () -> dump(result));

            List<String> symbols = result.globalDataDeclarations().stream()
                    .filter(d -> d.sectionName.equals(":=_const_data"))
                    .map(d -> d.varName)
                    .toList();

            assertEquals(2, symbols.size(), () -> dump(result));
            assertNotEquals(symbols.get(0), symbols.get(1));
        }
    }

    @Nested
    class ArrayNameShadowing {

        @Test
        void parameterShadowsGlobalArrayOfTheSameName() {
            GrrTsCompilationResult result = compile("""
                    const values : int32[3] = [1, 2, 3];
                    function read(values: int32[3]): int32 {
                        return values[1];
                    }
                    let x : int32 = read(values);
                    """);

            assertTrue(result.success(), () -> dump(result));

            List<String> body = instructions(result, "read");
            assertOrdered(body, "LOAD_L 0", "PUSH 1", "ADD", "H_LOAD");
            assertFalse(
                    body.contains("PUSH_ADDR _const_data.values"),
                    () -> dump(result)
            );
        }

        @Test
        void localArrayShadowsGlobalArrayOfTheSameName() {
            GrrTsCompilationResult result = compile("""
                    let values : int32[3] = [9, 9, 9];
                    function read(): int32 {
                        let values : int32[3] = [1, 2, 3];
                        return values[1];
                    }
                    """);

            assertTrue(result.success(), () -> dump(result));

            List<String> body = instructions(result, "read");
            assertOrdered(body, "LOAD_L 0", "H_LOAD");
            assertFalse(
                    body.contains("LOAD _data.values"),
                    () -> dump(result)
            );
            assertEquals(1, count(body, "H_FREE"));
        }

        @Test
        void parameterArrayAssignmentTargetsTheParameter() {
            GrrTsCompilationResult result = compile("""
                    let values : int32[2] = [9, 9];
                    function setFirst(values: int32[2]): void {
                        values[0] = 7;
                    }
                    """);

            assertTrue(result.success(), () -> dump(result));

            List<String> body = instructions(result, "setFirst");
            assertOrdered(
                    body,
                    "PUSH 7",
                    "LOAD_L 0",
                    "H_STORE"
            );
            assertFalse(
                    body.contains("LOAD _data.values"),
                    () -> dump(result)
            );
        }
    }

    @Nested
    class MutableGlobalArrays {

        @Test
        void mutableGlobalArrayWithoutInitializerIsStaticData() {
            GrrTsCompilationResult result = compile("""
                    let scratch : int32[4];
                    let first : int32 = scratch[2];
                    """);

            assertTrue(result.success(), () -> dump(result));

            GlobalDataDeclaration scratch = declaration(
                    result, ":=_data", "scratch"
            );
            assertFalse(scratch.isConst);
            assertEquals("int32", scratch.typeName);
            assertEquals("0, 0, 0, 0", scratch.valueStr);

            List<String> global = instructions(result, "_global");
            assertOrdered(
                    global,
                    "PUSH_ADDR _data.scratch",
                    "PUSH 2",
                    "ADD",
                    "H_LOAD"
            );
            assertFalse(global.contains("STORE _data.scratch"));
            assertFalse(global.contains("LOAD _data.scratch"));
            assertEquals(0, count(global, "H_ALLOC"));
            assertEquals(0, count(global, "H_FREE"));
        }

        @Test
        void mutableGlobalArrayLiteralIsStaticData() {
            GrrTsCompilationResult result = compile("""
                    let grid : int32[2][2] = [[1, 2], [3, 4]];
                    let last : int32 = grid[1][1];
                    """);

            assertTrue(result.success(), () -> dump(result));

            GlobalDataDeclaration grid = declaration(
                    result, ":=_data", "grid"
            );
            assertFalse(grid.isConst);
            assertEquals("1, 2, 3, 4", grid.valueStr);

            List<String> global = instructions(result, "_global");
            assertEquals(0, count(global, "H_ALLOC"));
            assertEquals(0, count(global, "H_STORE"));
            assertOrdered(
                    global,
                    "PUSH_ADDR _data.grid",
                    "PUSH 3",
                    "ADD",
                    "H_LOAD"
            );
        }

        @Test
        void mutableGlobalFloatArrayLiteralIsStaticData() {
            GrrTsCompilationResult result = compile("""
                    let weights : float[] = [12.3, 2.2, 1.2];
                    let first : float = weights[0];
                    """);

            assertTrue(result.success(), () -> dump(result));

            GlobalDataDeclaration weights = declaration(
                    result, ":=_data", "weights"
            );
            assertFalse(weights.isConst);
            assertEquals("float", weights.typeName);
            assertEquals("12.3, 2.2, 1.2", weights.valueStr);

            List<String> global = instructions(result, "_global");
            assertOrdered(
                    global,
                    "PUSH_ADDR _data.weights",
                    "H_LOAD"
            );
            assertEquals(0, count(global, "H_ALLOC"));
        }

        @Test
        void mutableGlobalArrayElementAssignmentWritesStaticData() {
            GrrTsCompilationResult result = compile("""
                    let table : float[3] = [1.5, 2.5, 3.5];
                    table[1] = 9.5;
                    """);

            assertTrue(result.success(), () -> dump(result));

            List<String> global = instructions(result, "_global");
            assertOrdered(
                    global,
                    "PUSH_T float 9.5",
                    "PUSH_ADDR _data.table",
                    "PUSH 1",
                    "ADD",
                    "H_STORE"
            );
        }

        @Test
        void wholeArrayAssignmentCopiesElementsIntoStaticData() {
            GrrTsCompilationResult result = compile("""
                    function make(): int32[2] {
                        let out : int32[2] = [5, 6];
                        return out;
                    }
                    let source : int32[2] = [1, 2];
                    let dest : int32[2];
                    dest = source;
                    dest = make();
                    """);

            assertTrue(result.success(), () -> dump(result));

            List<String> global = instructions(result, "_global");
            assertFalse(
                    global.contains("STORE _data.dest"),
                    () -> dump(result)
            );
            assertEquals(4, count(global, "H_STORE"));
            assertOrdered(
                    global,
                    "PUSH_ADDR _data.source",
                    "STORE_L 0",
                    "LOAD_L 0",
                    "H_LOAD",
                    "PUSH_ADDR _data.dest",
                    "H_STORE"
            );
            assertOrdered(
                    global,
                    "CALL make",
                    "STORE_L 1",
                    "LOAD_L 1",
                    "H_LOAD",
                    "PUSH_ADDR _data.dest",
                    "H_STORE",
                    "LOAD_L 1",
                    "H_FREE"
            );
        }

        @Test
        void newArrayInitializerAllocatesOnlyOnce() {
            GrrTsCompilationResult result = compile("""
                    let values : int32[3] = new int32[3];
                    let copy : int32[3] = values;
                    """);

            assertTrue(result.success(), () -> dump(result));
            assertTrue(
                    result.globalDataDeclarations().isEmpty(),
                    () -> dump(result)
            );

            List<String> global = instructions(result, "_global");
            assertEquals(1, count(global, "H_ALLOC"));
            assertOrdered(
                    global,
                    "H_ALLOC",
                    "STORE_L 0",
                    "LOAD_L 0",
                    "STORE_L 1"
            );
        }

        @Test
        void dynamicGlobalArrayUsesGlobalFrameSlot() {
            GrrTsCompilationResult result = compile("""
                    function createArr(): int8[] {
                        let arr : int8[] = [1, 2, 3, 4, 5];
                        return arr;
                    }
                    let f : int8[] = createArr();
                    function first(a: int8[]): int8 {
                        return a[0];
                    }
                    let x : int8 = first(f);
                    """);

            assertTrue(result.success(), () -> dump(result));
            assertTrue(
                    result.globalDataDeclarations().stream()
                            .noneMatch(d -> d.varName.equals("f")),
                    () -> dump(result)
            );

            List<String> global = instructions(result, "_global");
            assertEquals(0, count(global, "H_ALLOC"));
            assertEquals(1, count(global, "H_FREE"));
            assertOrdered(
                    global,
                    "CALL createArr",
                    "DUP",
                    "CALL first"
            );
            assertEquals(0, count(global, "STORE_L 0"));
            assertEquals(0, count(global, "LOAD_L 0"));
            assertTrue(
                    global.indexOf("H_FREE") < global.indexOf("HALT"),
                    () -> dump(result)
            );
            assertFalse(global.contains("STORE _data.f"));
        }
    }

    @Nested
    class LocalArrayLifetime {

        @Test
        void localMutableArrayIsFreedAtBlockExit() {
            GrrTsCompilationResult result = compile("""
                    function f(): int32 {
                        let values : int32[3] = [1, 2, 3];
                        return values[1];
                    }
                    """);

            assertTrue(result.success(), () -> dump(result));

            List<String> body = instructions(result, "f");
            assertEquals(1, count(body, "H_ALLOC"));
            assertEquals(1, count(body, "H_FREE"));
            assertTrue(
                    body.indexOf("H_FREE") < body.lastIndexOf("RET"),
                    () -> dump(result)
            );
        }

        @Test
        void localConstArrayIsHoistedAndNeverFreed() {
            GrrTsCompilationResult result = compile("""
                    function f(): int32 {
                        const values : int32[2] = [7, 8];
                        return values[1];
                    }
                    """);

            assertTrue(result.success(), () -> dump(result));

            GlobalDataDeclaration values = declaration(
                    result, ":=_const_data", "f_values"
            );
            assertEquals("7, 8", values.valueStr);
            assertTrue(result.heapAllocations().isEmpty());

            List<String> body = instructions(result, "f");
            assertEquals(0, count(body, "H_ALLOC"));
            assertEquals(0, count(body, "H_FREE"));
            assertOrdered(
                    body,
                    "PUSH_ADDR _const_data.f_values",
                    "STORE_L 0"
            );
        }

        @Test
        void nestedBlockArrayIsFreedBeforeEnclosingArray() {
            GrrTsCompilationResult result = compile("""
                    function f(): int32 {
                        let outer : int32[2] = [1, 2];
                        {
                            let inner : int32[2] = [3, 4];
                            outer[0] = inner[0];
                        }
                        return outer[1];
                    }
                    """);

            assertTrue(result.success(), () -> dump(result));

            List<String> body = instructions(result, "f");
            assertEquals(2, count(body, "H_ALLOC"));
            assertEquals(2, count(body, "H_FREE"));
            assertAdjacent(body, "LOAD_L 1", "H_FREE");
            assertAdjacent(body, "LOAD_L 0", "H_FREE");
        }

        @Test
        void returnedArrayIsNotFreed() {
            GrrTsCompilationResult result = compile("""
                    function make(): int32[2] {
                        let out : int32[2] = [5, 6];
                        return out;
                    }
                    """);

            assertTrue(result.success(), () -> dump(result));

            List<String> body = instructions(result, "make");
            assertEquals(1, count(body, "H_ALLOC"));
            assertEquals(0, count(body, "H_FREE"));
        }

        @Test
        void returningOneArrayFreesOtherLiveArrays() {
            GrrTsCompilationResult result = compile("""
                    function pick(): int32[2] {
                        let keep : int32[2] = [1, 2];
                        let out : int32[2] = [3, 4];
                        return out;
                    }
                    """);

            assertTrue(result.success(), () -> dump(result));

            List<String> body = instructions(result, "pick");
            assertEquals(1, count(body, "H_FREE"));
            assertAdjacent(body, "LOAD_L 0", "H_FREE");
            assertTrue(
                    body.indexOf("H_FREE") < body.lastIndexOf("RET"),
                    () -> dump(result)
            );
        }

        @Test
        void continueFreesLoopBodyArray() {
            GrrTsCompilationResult result = compile("""
                    function f(n: int32): int32 {
                        let total : int32 = 0;
                        while (n > 0) {
                            let row : int32[2] = [1, 2];
                            if (n == 2) {
                                n = n - 1;
                                continue;
                            }
                            total = total + row[0];
                            n = n - 1;
                        }
                        return total;
                    }
                    """);

            assertTrue(result.success(), () -> dump(result));

            List<String> body = instructions(result, "f");
            assertEquals(1, count(body, "H_ALLOC"));
            assertEquals(2, count(body, "H_FREE"));
        }

        @Test
        void breakFreesLoopBodyArray() {
            GrrTsCompilationResult result = compile("""
                    function f(n: int32): int32 {
                        while (n > 0) {
                            let row : int32[2] = [1, 2];
                            if (n == 2) {
                                break;
                            }
                            n = n - row[0];
                        }
                        return n;
                    }
                    """);

            assertTrue(result.success(), () -> dump(result));

            List<String> body = instructions(result, "f");
            assertEquals(1, count(body, "H_ALLOC"));
            assertEquals(2, count(body, "H_FREE"));
        }

        @Test
        void forLoopInitializerArrayIsFreedAfterLoop() {
            GrrTsCompilationResult result = compile("""
                    function f(): int32 {
                        let total : int32 = 0;
                        for (let row : int32[2] = [1, 2];
                             total < 2;
                             total = total + 1) {
                            total = total + row[0];
                        }
                        return total;
                    }
                    """);

            assertTrue(result.success(), () -> dump(result));

            List<String> body = instructions(result, "f");
            assertEquals(1, count(body, "H_ALLOC"));
            assertEquals(1, count(body, "H_FREE"));
        }

        @Test
        void callerFreesArrayReturnedFromCallee() {
            GrrTsCompilationResult result = compile("""
                    function make(): int32[2] {
                        let out : int32[2] = [5, 6];
                        return out;
                    }
                    function use(): int32 {
                        let got : int32[2] = make();
                        return got[0];
                    }
                    """);

            assertTrue(result.success(), () -> dump(result));

            assertEquals(0, count(instructions(result, "make"), "H_FREE"));
            assertEquals(1, count(instructions(result, "use"), "H_FREE"));
        }
    }

    @Nested
    class AssemblyIntegration {

        @Test
        void generatedArrayAssemblyIsAcceptedByTheAssembler(
                @TempDir Path directory
        ) throws Exception {
            String source = """
                    const table : int32[3] = [10, 20, 30];
                    const grid : int32[2][2] = [[1, 2], [3, 4]];
                    let scratch : int32[3];

                    function compute(n: int32): int32 {
                        let local : int32[2] = [1, 2];
                        const constants : int32[2] = [7, 8];
                        return local[0] + constants[1] + table[n]
                                + grid[1][0] + scratch[0];
                    }

                    let result : int32 = compute(1);
                    """;

            assertAssembles(compile(source), directory, "main");
        }

        @Test
        void staticGlobalArrayWritesAreAcceptedByTheAssembler(
                @TempDir Path directory
        ) throws Exception {
            GrrTsCompilationResult compilation = compile("""
                    let table : float[3] = [1.5, 2.5, 3.5];
                    let grid : int32[2][2] = [[1, 2], [3, 4]];

                    function update(n: int32): void {
                        table[n] = 9.5;
                        grid[1][0] = 7;
                    }

                    let copy : int32[2][2];
                    copy = grid;
                    update(1);
                    table[2] = 4.5;
                    grid[0][1] = copy[1][1];
                    """);

            assertAssembles(compilation, directory, "static-writes");
        }

        private static void assertAssembles(
                GrrTsCompilationResult compilation,
                Path directory,
                String name
        ) throws Exception {
            Path assembler = Path.of("lib", "grrasm.jar");
            Assumptions.assumeTrue(
                    Files.exists(assembler),
                    "lib/grrasm.jar is not available"
            );
            assertTrue(compilation.success(), () -> dump(compilation));

            Path assemblyFile = directory.resolve(name + ".grr");
            Path objectFile = directory.resolve(name + ".grr.o");
            Files.writeString(assemblyFile, compilation.assembly());

            Process process = new ProcessBuilder(
                    Path.of(
                            System.getProperty("java.home"),
                            "bin",
                            "java"
                    ).toString(),
                    "-jar",
                    assembler.toString(),
                    assemblyFile.toString()
            )
                    .redirectErrorStream(true)
                    .redirectOutput(objectFile.toFile())
                    .start();

            int exit = process.waitFor();

            assertEquals(
                    0,
                    exit,
                    () -> "Assembler rejected the generated array code\n"
                            + compilation.assembly() + "\n"
                            + readQuietly(objectFile)
            );
            assertTrue(Files.size(objectFile) > 0);
        }

        private static String readQuietly(Path path) {
            try {
                return Files.readString(path);
            } catch (Exception exception) {
                return "<unreadable: " + exception.getMessage() + ">";
            }
        }
    }
}
