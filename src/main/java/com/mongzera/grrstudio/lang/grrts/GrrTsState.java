package com.mongzera.grrstudio.lang.grrts;

import com.mongzera.grrstudio.lang.grrts.GrrTsModel.DiagnosticSuggestion;
import com.mongzera.grrstudio.lang.grrts.GrrTsModel.EmittedAsmLine;
import com.mongzera.grrstudio.lang.grrts.GrrTsModel.FunctionSignature;
import com.mongzera.grrstudio.lang.grrts.GrrTsModel.GlobalDataDeclaration;
import com.mongzera.grrstudio.lang.grrts.GrrTsModel.GrrTsDiagnostic;
import com.mongzera.grrstudio.lang.grrts.GrrTsModel.GrrTsOptions;
import com.mongzera.grrstudio.lang.grrts.GrrTsModel.HeapAllocationInfo;
import com.mongzera.grrstudio.lang.grrts.GrrTsModel.LocalSlotAllocation;
import com.mongzera.grrstudio.lang.grrts.GrrTsModel.LocalVariableSymbol;
import com.mongzera.grrstudio.lang.grrts.GrrTsModel.LoopContext;
import com.mongzera.grrstudio.lang.grrts.GrrTsModel.ResolvedStructDef;
import com.mongzera.grrstudio.lang.grrts.GrrTsModel.TopLevelSymbol;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Shared compiler state, diagnostics, scope helpers, and assembly emission.
 */
public class GrrTsState {

    protected final GrrTsOptions options;

    protected List<GrrTsDiagnostic> diagnostics = new ArrayList<>();
    protected Map<String, ResolvedStructDef> structs = new LinkedHashMap<>();
    protected Map<String, FunctionSignature> functions = new LinkedHashMap<>();
    protected List<LocalSlotAllocation> localAllocations = new ArrayList<>();
    protected List<HeapAllocationInfo> heapAllocations = new ArrayList<>();

    protected Map<String, String> filesMap = new LinkedHashMap<>();
    protected String currentFile = "src/main.grrts";
    protected String entryFile = "src/main.grrts";
    protected String currentSubroutine = "_global";
    protected String currentReturnType = "void";
    protected int nextLocalSlot;
    protected int nextByteOffset;
    protected List<Map<String, LocalVariableSymbol>> scopes = new ArrayList<>();
    protected List<List<LocalVariableSymbol>> heapArrayScopes = new ArrayList<>();
    protected Map<String, TopLevelSymbol> topLevelSymbols =
            new LinkedHashMap<>();
    protected List<GlobalDataDeclaration> globalDataDeclarations =
            new ArrayList<>();
    protected int labelCounter;
    protected List<LoopContext> loopStack = new ArrayList<>();

    protected Map<String, List<EmittedAsmLine>> subroutineLines =
            new LinkedHashMap<>();

    protected GrrTsState(GrrTsOptions options) {
        this.options = options == null ? GrrTsOptions.defaults() : options;
    }

    protected String getCurrentScopeLabel() {
        return currentSubroutine.equals("_global")
                ? "in top-level ::_global"
                : "in subroutine ::" + currentSubroutine;
    }

    protected void error(
            String code,
            String title,
            String message,
            String cause,
            String fixHint,
            int line,
            int column
    ) {
        error(code, title, message, cause, fixHint, line, column,
                column + 1);
    }

    protected void error(
            String code,
            String title,
            String message,
            String cause,
            String fixHint,
            int line,
            int column,
            int endColumn
    ) {
        diagnose(
                code, title, message, cause, fixHint, line, column,
                endColumn, currentFile, getCurrentScopeLabel(),
                "error", "typecheck", null
        );
    }

    protected void warning(
            String code,
            String title,
            String message,
            String cause,
            String fixHint,
            int line,
            int column
    ) {
        diagnose(
                code, title, message, cause, fixHint, line, column,
                column + 1, currentFile, getCurrentScopeLabel(),
                "warning", "typecheck", null
        );
    }

    protected void errorAt(
            String file,
            String scope,
            String phase,
            String code,
            String title,
            String message,
            String cause,
            String fixHint,
            int line,
            int column
    ) {
        diagnose(
                code, title, message, cause, fixHint, line, column,
                column + 1, file, scope, "error", phase, null
        );
    }

    protected void diagnose(
            String code,
            String title,
            String message,
            String cause,
            String fixHint,
            int line,
            int column,
            Integer endColumn,
            String file,
            String scope,
            String severity,
            String phase,
            DiagnosticSuggestion suggestion
    ) {
        String targetFile = file == null ? currentFile : file;
        String snippet = extractLineSnippet(targetFile, line);
        int safeEndColumn = endColumn == null ? column + 1 : endColumn;

        diagnostics.add(new GrrTsDiagnostic(
                code,
                severity,
                phase,
                title,
                message,
                targetFile,
                line,
                column,
                safeEndColumn,
                scope,
                snippet,
                cause,
                fixHint,
                suggestion
        ));
    }

    protected String extractLineSnippet(String file, int line) {
        String source = filesMap.get(file);

        if (source == null) {
            return "";
        }

        String[] lines = source.split("\\R", -1);

        if (line < 1 || line > lines.length) {
            return "";
        }

        return lines[line - 1].strip();
    }

    protected void emit(
            String instruction,
            Integer sourceLine,
            String comment
    ) {
        List<EmittedAsmLine> lines = subroutineLines.computeIfAbsent(
                currentSubroutine, key -> new ArrayList<>()
        );

        String text = options.emitComments()
                && comment != null && !comment.isEmpty()
                ? "    " + padRight(instruction, 18) + " ; " + comment
                : "    " + instruction;

        EmittedAsmLine line = new EmittedAsmLine(
                0, text, currentSubroutine
        );
        line.sourceLine = sourceLine;
        line.isCommentOrDirective = false;
        lines.add(line);
    }

    protected void emit(String instruction) {
        emit(instruction, null, null);
    }

    protected void emit(
            String instruction,
            int sourceLine,
            String comment
    ) {
        emit(instruction, Integer.valueOf(sourceLine), comment);
    }

    protected void emitLabel(
            String labelName,
            Integer sourceLine,
            String comment
    ) {
        List<EmittedAsmLine> lines = subroutineLines.computeIfAbsent(
                currentSubroutine, key -> new ArrayList<>()
        );

        String text = options.emitComments()
                && comment != null && !comment.isEmpty()
                ? "    ." + labelName + ": ; " + comment
                : "    ." + labelName + ":";

        EmittedAsmLine line = new EmittedAsmLine(
                0, text, currentSubroutine
        );
        line.sourceLine = sourceLine;
        line.isCommentOrDirective = true;
        lines.add(line);
    }

    protected String newLocalLabel(String prefix) {
        return prefix + "_" + (labelCounter++);
    }

    protected void pushScope() {
        scopes.add(new LinkedHashMap<>());
        heapArrayScopes.add(new ArrayList<>());
    }

    protected void popScope() {
        if (!heapArrayScopes.isEmpty()) {
            emitHeapFrees(
                    heapArrayScopes.remove(heapArrayScopes.size() - 1),
                    null
            );
        }

        if (!scopes.isEmpty()) {
            scopes.remove(scopes.size() - 1);
        }
    }

    protected void registerHeapArray(LocalVariableSymbol symbol) {
        if (heapArrayScopes.isEmpty()) return;
        heapArrayScopes.get(heapArrayScopes.size() - 1).add(symbol);
    }

    protected void emitHeapFrees(
            List<LocalVariableSymbol> arrays,
            LocalVariableSymbol skip
    ) {
        for (int i = arrays.size() - 1; i >= 0; i--) {
            LocalVariableSymbol symbol = arrays.get(i);

            if (symbol == skip || !symbol.isHeapPointer) continue;

            emit("LOAD_L " + symbol.baseSlot, symbol.line,
                    "load heap ref " + symbol.name);
            emit("H_FREE", symbol.line,
                    "free local array " + symbol.name);
        }
    }

    /**
     * Frees every heap array still live in the current scope chain, innermost
     * scope first, except the array being returned.
     */
    protected void emitLiveHeapFrees(LocalVariableSymbol skip) {
        for (int i = heapArrayScopes.size() - 1; i >= 0; i--) {
            emitHeapFrees(heapArrayScopes.get(i), skip);
        }
    }

    /**
     * Frees heap arrays declared by scopes nested inside the loop body, used
     * when break/continue jumps past those scopes' normal exit cleanup.
     */
    protected void emitHeapFreesAboveScopeDepth(int depth) {
        for (int i = heapArrayScopes.size() - 1; i >= depth; i--) {
            emitHeapFrees(heapArrayScopes.get(i), null);
        }
    }

    protected void flushCurrentScopeHeapFrees() {
        if (heapArrayScopes.isEmpty()) return;
        emitHeapFrees(
                heapArrayScopes.get(heapArrayScopes.size() - 1),
                null
        );
        heapArrayScopes.get(heapArrayScopes.size() - 1).clear();
    }

    protected void discardCurrentScopeHeapArrays() {
        if (heapArrayScopes.isEmpty()) return;
        heapArrayScopes.get(heapArrayScopes.size() - 1).clear();
    }

    protected LocalVariableSymbol lookupVariable(String name) {
        for (int i = scopes.size() - 1; i >= 0; i--) {
            LocalVariableSymbol symbol = scopes.get(i).get(name);

            if (symbol != null) return symbol;
        }

        return null;
    }

    protected TopLevelSymbol topSymbol(String name) {
        TopLevelSymbol symbol = topLevelSymbols.get(name);

        if (symbol == null) {
            symbol = topLevelSymbols.get("_" + name);
        }

        return symbol;
    }

    private static String padRight(String text, int length) {
        if (text.length() >= length) return text;

        StringBuilder builder = new StringBuilder(text);

        while (builder.length() < length) {
            builder.append(' ');
        }

        return builder.toString();
    }
}
