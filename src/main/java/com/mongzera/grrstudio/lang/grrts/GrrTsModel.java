package com.mongzera.grrstudio.lang.grrts;

import com.mongzera.grrstudio.lang.grrts.GrrTsAst.Program;

import java.util.List;

/**
 * Shared result, diagnostic, symbol, and code-generation model types for the
 * GRR-TS compiler.
 */
public final class GrrTsModel {

    private GrrTsModel() {
    }

    public record GrrTsOptions(
            boolean emitComments,
            boolean alwaysPushTyped,
            boolean emitHeapSetType
    ) {
        public static GrrTsOptions defaults() {
            return new GrrTsOptions(false, false, false);
        }
    }

    public record DiagnosticSuggestion(
            String label,
            String targetFile,
            int line,
            String importPath,
            String suggestedAlias
    ) {
    }

    public record GrrTsDiagnostic(
            String code,
            String severity,
            String phase,
            String title,
            String message,
            String file,
            int line,
            int column,
            int endColumn,
            String scope,
            String sourceSnippet,
            String cause,
            String fixHint,
            DiagnosticSuggestion suggestion
    ) {
        public String format() {
            return file + ":" + line + ":" + column + ": " + message;
        }
    }

    public static final class TopLevelSymbol {
        public String name;
        public String asmSymbolName;
        public String sectionName;
        public String typeName;
        public boolean isConst;
        public boolean isExported;
        public Object literalValue;
        public int slotInGlobal;
        public boolean isArray;
        public int[] arrayDimensions;
        public Integer knownArrayLength;
        public int line;
        public String sourceFile;
    }

    public static final class LocalVariableSymbol {
        public String name;
        public String typeName;
        public int baseSlot;
        public int slotCount;
        public boolean isConst;
        public boolean isParameter;
        public Integer knownArrayLength;
        public int[] arrayDimensions;
        public int line;
        public boolean isGlobal;
        public String asmSymbolName;

        public LocalVariableSymbol(
                String name,
                String typeName,
                int baseSlot,
                int slotCount,
                boolean isConst,
                boolean isParameter,
                Integer knownArrayLength,
                int[] arrayDimensions,
                int line
        ) {
            this.name = name;
            this.typeName = typeName;
            this.baseSlot = baseSlot;
            this.slotCount = slotCount;
            this.isConst = isConst;
            this.isParameter = isParameter;
            this.knownArrayLength = knownArrayLength;
            this.arrayDimensions = arrayDimensions;
            this.line = line;
        }
    }

    public record DirectStructField(
            String name,
            String typeName,
            int slotOffset,
            int slotCount,
            int byteOffset,
            int byteSize
    ) {
    }

    public record FlattenedStructLeaf(
            String path,
            String primitiveType,
            int slotOffset,
            int byteOffset,
            int byteSize
    ) {
    }

    public static final class ResolvedStructDef {
        public String name;
        public java.util.Map<String, DirectStructField> directFields =
                new java.util.LinkedHashMap<>();
        public List<FlattenedStructLeaf> leaves = new java.util.ArrayList<>();
        public int totalSlots;
        public int totalBytes;
        public int line;
        public String sourceFile;
        public boolean isExported;
    }

    public record ParamInfo(String name, String typeName, int slotCount) {
    }

    public static final class FunctionSignature {
        public String name;
        public String asmSubroutineName;
        public List<ParamInfo> params;
        public String returnType;
        public int returnSlotCount;
        public int line;
        public String sourceFile;
        public boolean isExported;
        public boolean isNative;
        public String nativeSymbol;
        public boolean hasExplicitReturnType;
    }

    public static final class GlobalDataDeclaration {
        public String sectionName;
        public String varName;
        public String fullName;
        public String typeName;
        public boolean isConst;
        public String valueStr;
        public int line;

        public GlobalDataDeclaration(
                String sectionName,
                String varName,
                String fullName,
                String typeName,
                boolean isConst,
                String valueStr,
                int line
        ) {
            this.sectionName = sectionName;
            this.varName = varName;
            this.fullName = fullName;
            this.typeName = typeName;
            this.isConst = isConst;
            this.valueStr = valueStr;
            this.line = line;
        }
    }

    public static final class LocalSlotAllocation {
        public int slotIndex;
        public String subroutine;
        public String variableName;
        public String fieldPath;
        public int baseSlot;
        public int fieldOffset;
        public int byteOffset;
        public String primitiveType;
        public String declaredType;
        public boolean isConst;
        public boolean isParameter;
        public boolean isHeapRef;
        public Integer heapLength;
        public int line;

        public LocalSlotAllocation(
                int slotIndex,
                String subroutine,
                String variableName,
                String fieldPath,
                int baseSlot,
                int fieldOffset,
                int byteOffset,
                String primitiveType,
                String declaredType,
                boolean isConst,
                boolean isParameter,
                int line
        ) {
            this.slotIndex = slotIndex;
            this.subroutine = subroutine;
            this.variableName = variableName;
            this.fieldPath = fieldPath;
            this.baseSlot = baseSlot;
            this.fieldOffset = fieldOffset;
            this.byteOffset = byteOffset;
            this.primitiveType = primitiveType;
            this.declaredType = declaredType;
            this.isConst = isConst;
            this.isParameter = isParameter;
            this.line = line;
        }
    }

    public static final class HeapAllocationInfo {
        public String subroutine;
        public String variableName;
        public int localRefSlot;
        public String elementType;
        public Integer staticLength;
        public int[] dimensions;
        public int line;
    }

    public static final class EmittedAsmLine {
        public int asmLineNumber;
        public String text;
        public Integer sourceLine;
        public String sourceFile;
        public String subroutine;
        public boolean isCommentOrDirective;

        public EmittedAsmLine(int asmLineNumber, String text, String subroutine) {
            this.asmLineNumber = asmLineNumber;
            this.text = text;
            this.subroutine = subroutine;
        }
    }

    public record LoopContext(String breakLabel, String continueLabel) {
    }

    public record GrrTsCompilationResult(
            boolean success,
            String assembly,
            List<EmittedAsmLine> asmLines,
            List<GrrTsDiagnostic> diagnostics,
            List<ResolvedStructDef> structs,
            List<LocalSlotAllocation> localAllocations,
            List<HeapAllocationInfo> heapAllocations,
            List<GlobalDataDeclaration> globalDataDeclarations,
            List<FunctionSignature> functions,
            Program ast
    ) {
    }
}
