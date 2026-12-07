package com.mongzera.grrstudio.lang.grrts;

import com.mongzera.grrstudio.lang.grrts.GrrTsAst.*;
import com.mongzera.grrstudio.lang.grrts.GrrTsModel.EmittedAsmLine;
import com.mongzera.grrstudio.lang.grrts.GrrTsModel.FlattenedStructLeaf;
import com.mongzera.grrstudio.lang.grrts.GrrTsModel.FunctionSignature;
import com.mongzera.grrstudio.lang.grrts.GrrTsModel.GlobalDataDeclaration;
import com.mongzera.grrstudio.lang.grrts.GrrTsModel.GrrTsOptions;
import com.mongzera.grrstudio.lang.grrts.GrrTsModel.HeapAllocationInfo;
import com.mongzera.grrstudio.lang.grrts.GrrTsModel.LocalSlotAllocation;
import com.mongzera.grrstudio.lang.grrts.GrrTsModel.LocalVariableSymbol;
import com.mongzera.grrstudio.lang.grrts.GrrTsModel.LoopContext;
import com.mongzera.grrstudio.lang.grrts.GrrTsModel.ResolvedStructDef;
import com.mongzera.grrstudio.lang.grrts.GrrTsModel.TopLevelSymbol;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Statement and declaration code generation. Expression lowering is inherited
 * from {@link GrrTsExpressionCodeGen}.
 */
public class GrrTsStatementCodeGen extends GrrTsExpressionCodeGen {

    protected GrrTsStatementCodeGen(GrrTsOptions options) {
        super(options);
    }

    protected void compileGlobal(List<Stmt> statements) {
        currentSubroutine = "_global";
        currentReturnType = "void";
        nextLocalSlot = 0;
        nextByteOffset = 0;
        labelCounter = 0;
        loopStack = new ArrayList<>();
        scopes = new ArrayList<>();
        heapArrayScopes = new ArrayList<>();
        subroutineLines.put("_global", new ArrayList<>());

        pushScope();

        for (Stmt statement : statements) {
            compileStatement(statement);
        }

        int line = statements.isEmpty()
                ? 1
                : statements.get(statements.size() - 1).line();
        popScope();
        optimizeGlobalArrayTemporaries();
        emit("HALT", line, "terminate program");
    }

    /**
     * A top-level heap array that is declared, passed to a call immediately,
     * and then freed at scope exit does not need a frame slot: the value can
     * stay on the stack. Replaces {@code STORE_L n; LOAD_L n; CALL ...} with
     * {@code DUP; CALL ...} and drops the reload before the scope-exit
     * {@code H_FREE}. Only slots with exactly one store and the two expected
     * loads are rewritten, and no control flow may sit between them.
     */
    private void optimizeGlobalArrayTemporaries() {
        List<EmittedAsmLine> lines = subroutineLines.get("_global");

        if (lines == null || lines.size() < 3) return;

        for (int i = 1; i + 2 < lines.size(); i++) {
            if (lines.get(i).isCommentOrDirective) continue;

            String store = instructionText(lines.get(i));

            if (!store.startsWith("STORE_L ")) continue;

            String slot = store.substring("STORE_L ".length()).trim();
            String load = "LOAD_L " + slot;

            if (lines.get(i + 1).isCommentOrDirective
                    || !instructionText(lines.get(i + 1)).equals(load)
                    || lines.get(i + 2).isCommentOrDirective
                    || !instructionText(lines.get(i + 2))
                    .startsWith("CALL ")) {
                continue;
            }

            if (lines.get(i - 1).isCommentOrDirective
                    && lines.get(i - 1).text.trim().startsWith(".")) {
                continue;
            }

            int loads = 0;
            int stores = 0;
            int freeLoad = -1;

            for (int j = 0; j < lines.size(); j++) {
                String op = instructionText(lines.get(j));

                if (op.equals(load)) loads++;
                else if (op.equals(store)) stores++;

                if (j != i + 1 && op.equals(load)
                        && j + 1 < lines.size()
                        && instructionText(lines.get(j + 1))
                        .startsWith("H_FREE")) {
                    freeLoad = j;
                }
            }

            if (stores != 1 || loads != 2 || freeLoad < 0) continue;
            if (hasControlFlow(lines, i + 3, freeLoad)) continue;

            lines.get(i).text = "    DUP";
            lines.get(i).isCommentOrDirective = false;
            lines.remove(freeLoad);
            lines.remove(i + 1);
        }
    }

    private static boolean hasControlFlow(
            List<EmittedAsmLine> lines,
            int from,
            int to
    ) {
        for (int i = from; i < to; i++) {
            EmittedAsmLine line = lines.get(i);

            if (line.isCommentOrDirective) {
                if (line.text.trim().startsWith(".")) return true;
                continue;
            }

            String op = instructionText(line);

            if (op.startsWith("JUMP") || op.startsWith("JZ")
                    || op.startsWith("JNZ") || op.equals("RET")
                    || op.equals("HALT")) {
                return true;
            }
        }

        return false;
    }

    private static String instructionText(EmittedAsmLine line) {
        String text = line.text;
        int comment = text.indexOf(';');

        if (comment >= 0) text = text.substring(0, comment);

        return text.trim();
    }

    protected void compileFunction(FunctionDecl function) {
        if (function.isNative()) {
            // Native FFI functions are called directly via INVOKE_NATIVE.
            return;
        }

        String previousFile = currentFile;

        if (function.sourceFile() != null) {
            currentFile = function.sourceFile();
        }

        FunctionSignature signature = functions.get(function.name());
        String subroutineName = signature != null
                ? signature.asmSubroutineName
                : function.name().replace(".", "_");

        currentSubroutine = subroutineName;
        currentReturnType = function.returnType();
        nextLocalSlot = 0;
        nextByteOffset = 0;
        labelCounter = 0;
        loopStack = new ArrayList<>();
        scopes = new ArrayList<>();
        heapArrayScopes = new ArrayList<>();
        subroutineLines.put(subroutineName, new ArrayList<>());

        pushScope();

        List<LocalVariableSymbol> params = new ArrayList<>();
        List<int[]> hiddenDimensionIndices = new ArrayList<>();

        for (FunctionParam param : function.params()) {
            int brackets = getArrayDimensionsCount(param.typeName());
            int[] hidden = hiddenArrayDimensions(param);
            int[] dimensions = null;

            hiddenDimensionIndices.add(hidden);

            if (brackets > 1
                    || (param.arrayDimensions() != null
                    && !param.arrayDimensions().isEmpty())) {
                dimensions = new int[brackets];

                List<Expr> declared = param.arrayDimensions();

                if (declared != null && !declared.isEmpty()) {
                    if (declared.size() != brackets) {
                        error(
                                "GRR-HEAP-513",
                                "Incomplete Array Dimension Sizes",
                                "Parameter '" + param.name() + "' declares "
                                        + declared.size() + " dimension size(s)"
                                        + " for a " + brackets
                                        + "-dimensional type.",
                                "A partially sized array type cannot be "
                                        + "aligned with its dimensions, so the "
                                        + "missing sizes are passed from the "
                                        + "call site instead.",
                                "Declare every inner dimension, e.g. "
                                        + "'float[2][3]', or leave the type "
                                        + "unsized, e.g. 'float[][]'.",
                                param.line(),
                                param.column()
                        );
                    } else {
                        for (int d = 0; d < brackets; d++) {
                            Expr dimension = declared.get(d);

                            if (dimension instanceof IntLiteral literal) {
                                dimensions[d] = (int) Math.max(
                                        1, literal.value()
                                );
                            } else {
                                error(
                                        "GRR-HEAP-513",
                                        "Non-Constant Array Dimension Size",
                                        "Dimension " + d + " of parameter '"
                                                + param.name() + "' is not an "
                                                + "integer literal.",
                                        "Compile-time dimensions are used "
                                                + "as Horner strides directly; "
                                                + "variable sizes have to come "
                                                + "from the call site.",
                                        "Use an integer literal, or make "
                                                + "the dimension unsized so "
                                                + "it is passed at the call.",
                                        dimension.line(),
                                        dimension.column()
                                );
                            }
                        }
                    }
                }
            }

            Integer total = dimensions == null ? null : 1;

            if (dimensions != null) {
                for (int dimension : dimensions) {
                    if (dimension <= 0) {
                        total = null;
                        break;
                    }

                    total *= dimension;
                }
            }

            params.add(allocateVariable(
                    param.name(),
                    param.typeName(),
                    false,
                    true,
                    total,
                    param.line(),
                    param.column(),
                    dimensions
            ));
        }

        // Unsized dimensions arrive as hidden arguments after the declared
        // ones. Reserve one frame slot per stride and remember where it lives.
        for (int i = 0; i < params.size(); i++) {
            int[] hidden = hiddenDimensionIndices.get(i);

            if (hidden.length == 0) continue;

            LocalVariableSymbol symbol = params.get(i);
            int dimensionCount = symbol.arrayDimensions != null
                    ? symbol.arrayDimensions.length
                    : hidden[hidden.length - 1] + 1;
            int[] slots = new int[dimensionCount];

            java.util.Arrays.fill(slots, -1);

            for (int dimension : hidden) {
                slots[dimension] = nextLocalSlot++;
                nextByteOffset += 4;
            }

            symbol.arrayDimensionSlots = slots;
        }

        for (int i = params.size() - 1; i >= 0; i--) {
            LocalVariableSymbol symbol = params.get(i);

            if (symbol.arrayDimensionSlots == null) continue;

            for (int dimension = symbol.arrayDimensionSlots.length - 1;
                 dimension >= 1; dimension--) {
                int slot = symbol.arrayDimensionSlots[dimension];

                if (slot < 0) continue;

                emit(
                        "STORE_L " + slot,
                        function.line(),
                        "bind hidden dimension " + dimension
                                + " of " + symbol.name + " -> L" + slot
                );
            }
        }

        for (int i = params.size() - 1; i >= 0; i--) {
            LocalVariableSymbol symbol = params.get(i);

            for (int offset = symbol.slotCount - 1;
                 offset >= 0; offset--) {
                int targetSlot = symbol.baseSlot + offset;
                emit(
                        "STORE_L " + targetSlot,
                        function.line(),
                        symbol.slotCount > 1
                                ? "bind param " + symbol.name
                                + " (offset +" + offset + ") -> L"
                                + targetSlot
                                : "bind param " + symbol.name + " -> L"
                                + targetSlot
                );
            }
        }

        for (Stmt statement : function.body().statements()) {
            compileStatement(statement);
        }

        List<com.mongzera.grrstudio.lang.grrts.GrrTsModel.EmittedAsmLine>
                lines = subroutineLines.get(subroutineName);

        boolean endsWithReturn = false;

        if (lines != null) {
            for (int i = lines.size() - 1; i >= 0; i--) {
                var line = lines.get(i);

                if (!line.isCommentOrDirective) {
                    endsWithReturn = line.text.trim().startsWith("RET");
                    break;
                }
            }
        }

        if (!endsWithReturn) {
            flushCurrentScopeHeapFrees();

            if (!function.returnType().equals("void")) {
                error(
                        "GRR-FN-323",
                        "Missing Return Statement",
                        "Function '" + function.name() + "' declared with "
                                + "return type '" + function.returnType()
                                + "' does not return a value on all code "
                                + "paths.",
                        "Subroutine ::" + subroutineName + " reached the end "
                                + "of its body without pushing a '"
                                + function.returnType()
                                + "' return value before RET.",
                        "Add a 'return <expr>;' statement at the end of '"
                                + function.name() + "'.",
                        function.line(),
                        function.column()
                );
                emitPushZero(
                        function.returnType(),
                        function.line(),
                        "fallback return value"
                );
            }

            emit("RET", function.line(),
                    "return from " + subroutineName);
        } else {
            // The explicit return already emitted frees for live arrays.
            discardCurrentScopeHeapArrays();
        }

        popScope();
        currentFile = previousFile;
    }

    protected void compileStatement(Stmt statement) {
        String previousFile = currentFile;

        if (statement instanceof VarDecl declaration
                && declaration.sourceFile() != null) {
            currentFile = declaration.sourceFile();
        }

        if (statement instanceof NativeStmt nativeStmt) {
            emit("INVOKE_NATIVE " + nativeStmt.symbol(),
                    nativeStmt.line(),
                    "invoke host native function");
        } else if (statement instanceof VarDecl declaration) {
            compileVarDecl(declaration);
        } else if (statement instanceof AssignStmt assignment) {
            compileAssignStmt(assignment);
        } else if (statement instanceof IfStmt ifStmt) {
            compileIfStmt(ifStmt);
        } else if (statement instanceof WhileStmt whileStmt) {
            compileWhileStmt(whileStmt);
        } else if (statement instanceof DoWhileStmt doWhileStmt) {
            compileDoWhileStmt(doWhileStmt);
        } else if (statement instanceof ForStmt forStmt) {
            compileForStmt(forStmt);
        } else if (statement instanceof ReturnStmt returnStmt) {
            compileReturnStmt(returnStmt);
        } else if (statement instanceof BreakStmt breakStmt) {
            compileBreakStmt(breakStmt);
        } else if (statement instanceof ContinueStmt continueStmt) {
            compileContinueStmt(continueStmt);
        } else if (statement instanceof BlockStmt block) {
            pushScope();

            for (Stmt child : block.statements()) {
                compileStatement(child);
            }

            popScope();
        } else if (statement instanceof ExprStmt exprStmt) {
            String expressionType = compileExpression(
                    exprStmt.expression(), null
            );
            int slots = getTypeSlotCount(expressionType);

            for (int i = 0; i < slots; i++) {
                emit("POP", exprStmt.line(),
                        "discard unused expression result");
            }
        }

        currentFile = previousFile;
    }

    protected void compileVarDecl(VarDecl declaration) {
        if (!isValidType(declaration.typeName())) {
            error(
                    "GRR-TYP-301",
                    "Unknown Type '" + declaration.typeName() + "'",
                    "Unknown type '" + declaration.typeName()
                            + "' in declaration of variable '"
                            + declaration.name() + "'.",
                    "The type is not a built-in GRRVM primitive or a "
                            + "declared struct.",
                    "Check the spelling, or prefix imported types with "
                            + "their module alias.",
                    declaration.line(),
                    declaration.column()
            );
            return;
        }

        String baseStructType = getElementType(declaration.typeName());
        ResolvedStructDef structCheck = structs.get(baseStructType);

        if (structCheck != null
                && !structCheck.isExported
                && structCheck.sourceFile != null
                && !structCheck.sourceFile.equals(currentFile)) {
            String pureName = structCheck.name.contains(".")
                    ? structCheck.name.substring(
                    structCheck.name.lastIndexOf('.') + 1)
                    : structCheck.name;
            errorAt(
                    currentFile,
                    getCurrentScopeLabel(),
                    "typecheck",
                    "GRR-VIS-603",
                    "Private Struct '" + declaration.typeName()
                            + "' Is Not Accessible",
                    "Struct '" + declaration.typeName() + "' declared in '"
                            + structCheck.sourceFile + "' is private and "
                            + "cannot be used in '" + currentFile + "'.",
                    "Structs in GRR-TS are private by default. Only structs "
                            + "declared with 'export' can be used outside "
                            + "their file.",
                    "Add 'export' to the struct declaration in '"
                            + structCheck.sourceFile + "'.",
                    declaration.line(),
                    declaration.column()
            );
        }

        if (declaration.isConst()
                && declaration.initializer() == null
                && declaration.arraySizeExpr() == null
                && !isArrayType(declaration.typeName())) {
            error(
                    "GRR-MEM-402",
                    "Uninitialized Constant",
                    "Constant '" + declaration.name()
                            + "' must be initialized when declared.",
                    "'const' declarations cannot be reassigned later, so "
                            + "omitting an initializer leaves them without a "
                            + "constant value.",
                    "Add an initializer or use 'let'.",
                    declaration.line(),
                    declaration.column()
            );
        }

        if (isArrayType(declaration.typeName())) {
            compileArrayVarDecl(declaration);
            return;
        }

        if (currentSubroutine.equals("_global")
                && !structs.containsKey(declaration.typeName())) {
            boolean isModule = declaration.name().contains(".")
                    || (declaration.sourceFile() != null
                    && !declaration.sourceFile().equals(currentFile));
            String module = declaration.name().contains(".")
                    ? declaration.name().split("\\.")[0]
                    : (declaration.sourceFile() != null
                    ? GrrTsImportResolver.deriveAliasFromPath(
                    declaration.sourceFile())
                    : "");
            String varName = declaration.name().contains(".")
                    ? declaration.name().substring(
                    declaration.name().indexOf('.') + 1)
                    : declaration.name();
            String sectionName = isModule
                    ? (declaration.isConst()
                    ? ":=_const_" + module
                    : ":=_" + module)
                    : (declaration.isConst() ? ":=_const_data" : ":=_data");
            String dataSubName = sectionName.replaceFirst("^:=", "");
            String asmSymbolName = dataSubName + "." + varName;

            String valueString = "0";
            Object literalValue = null;

            if (declaration.initializer() instanceof IntLiteral value) {
                valueString = Long.toString(value.value());
                literalValue = value.value();
            } else if (declaration.initializer()
                    instanceof FloatLiteral value) {
                valueString = value.raw();
                literalValue = value.raw();
            } else if (declaration.initializer()
                    instanceof CharLiteral value) {
                valueString = Integer.toString(value.ascii());
                literalValue = value.ascii();
            } else if (declaration.initializer()
                    instanceof BoolLiteral value) {
                valueString = value.value() ? "1" : "0";
                literalValue = value.value();
            } else if (declaration.initializer() instanceof UnaryExpr unary
                    && (unary.operator().equals("-")
                    || unary.operator().equals("+"))
                    && unary.operand() instanceof IntLiteral value) {
                valueString = (unary.operator().equals("-") ? "-" : "")
                        + value.value();
                literalValue = unary.operator().equals("-")
                        ? -value.value()
                        : value.value();
            } else if (declaration.initializer() instanceof UnaryExpr unary
                    && (unary.operator().equals("-")
                    || unary.operator().equals("+"))
                    && unary.operand() instanceof FloatLiteral value) {
                valueString = (unary.operator().equals("-") ? "-" : "")
                        + value.raw();
                literalValue = unary.operator().equals("-")
                        ? -value.value()
                        : value.value();
            }

            boolean isLiteral = declaration.initializer() == null
                    || literalValue != null;

            globalDataDeclarations.add(new GlobalDataDeclaration(
                    sectionName,
                    varName,
                    asmSymbolName,
                    GrrTsTypes.vmType(declaration.typeName()),
                    declaration.isConst(),
                    valueString,
                    declaration.line()
            ));

            TopLevelSymbol symbol = new TopLevelSymbol();
            symbol.name = declaration.name();
            symbol.asmSymbolName = asmSymbolName;
            symbol.sectionName = sectionName;
            symbol.typeName = declaration.typeName();
            symbol.isConst = declaration.isConst();
            symbol.isExported = declaration.isExported();
            symbol.literalValue = literalValue;
            symbol.slotInGlobal = -1;
            symbol.line = declaration.line();
            symbol.sourceFile = declaration.sourceFile();

            topLevelSymbols.put(declaration.name(), symbol);
            topLevelSymbols.put(asmSymbolName, symbol);

            if (!varName.equals(declaration.name())) {
                topLevelSymbols.put(varName, symbol);
            }

            if (declaration.initializer() != null) {
                validateLiteralBounds(
                        declaration.typeName(),
                        declaration.initializer()
                );
            }

            if (declaration.initializer() != null && !isLiteral) {
                String expressionType = compileExpression(
                        declaration.initializer(),
                        declaration.typeName()
                );
                checkTypeCompatibility(
                        declaration.typeName(),
                        expressionType,
                        declaration.initializer(),
                        "Type mismatch: cannot assign '" + expressionType
                                + "' to '" + declaration.name() + " : "
                                + declaration.typeName() + "'"
                );
                emit("STORE " + asmSymbolName, declaration.line(),
                        "initialize global " + asmSymbolName);
            }

            return;
        }

        LocalVariableSymbol symbol = allocateVariable(
                declaration.name(),
                declaration.typeName(),
                declaration.isConst(),
                false,
                null,
                declaration.line(),
                declaration.column(),
                null
        );

        if (currentSubroutine.equals("_global")) {
            Object literalValue = null;

            if (declaration.initializer() instanceof IntLiteral value) {
                literalValue = value.value();
            } else if (declaration.initializer()
                    instanceof FloatLiteral value) {
                literalValue = value.raw();
            } else if (declaration.initializer()
                    instanceof CharLiteral value) {
                literalValue = value.ascii();
            } else if (declaration.initializer()
                    instanceof BoolLiteral value) {
                literalValue = value.value();
            }

            String asmSymbolName = "_data." + declaration.name();
            TopLevelSymbol info = new TopLevelSymbol();
            info.name = declaration.name();
            info.asmSymbolName = asmSymbolName;
            info.sectionName = ":=_data";
            info.typeName = declaration.typeName();
            info.isConst = declaration.isConst();
            info.isExported = declaration.isExported();
            info.literalValue = literalValue;
            info.slotInGlobal = symbol.baseSlot;
            info.line = declaration.line();
            info.sourceFile = declaration.sourceFile();

            topLevelSymbols.put(declaration.name(), info);
            topLevelSymbols.put(asmSymbolName, info);
        }

        ResolvedStructDef struct = structs.get(declaration.typeName());

        if (struct != null) {
            if (declaration.initializer() == null) {
                for (FlattenedStructLeaf leaf : struct.leaves) {
                    int targetSlot = symbol.baseSlot + leaf.slotOffset();
                    emitPushZero(
                            leaf.primitiveType(),
                            declaration.line(),
                            "default init " + declaration.name() + "."
                                    + leaf.path() + " = 0"
                    );
                    emit(
                            "STORE_L " + targetSlot,
                            declaration.line(),
                            declaration.name() + "." + leaf.path()
                    );
                }
            } else if (declaration.initializer()
                    instanceof StructLiteral literal) {
                compileStructLiteralIntoTarget(
                        literal,
                        struct,
                        symbol.baseSlot,
                        declaration.name()
                );
            } else {
                String initType = compileExpression(
                        declaration.initializer(),
                        declaration.typeName()
                );
                checkTypeCompatibility(
                        declaration.typeName(),
                        initType,
                        declaration.initializer(),
                        "Cannot initialize struct '" + declaration.name()
                                + "' with value of type '" + initType + "'"
                );

                for (int offset = struct.totalSlots - 1;
                     offset >= 0; offset--) {
                    emit(
                            "STORE_L " + (symbol.baseSlot + offset),
                            declaration.line(),
                            declaration.name()
                    );
                }
            }

            return;
        }

        if (declaration.initializer() == null) {
            emitPushZero(
                    declaration.typeName(),
                    declaration.line(),
                    "default " + declaration.name() + " : "
                            + declaration.typeName() + " = 0"
            );
            emit("STORE_L " + symbol.baseSlot, declaration.line(),
                    declaration.name() + " -> L" + symbol.baseSlot);
        } else {
            String expressionType = compileExpression(
                    declaration.initializer(),
                    declaration.typeName()
            );
            checkTypeCompatibility(
                    declaration.typeName(),
                    expressionType,
                    declaration.initializer(),
                    "Type mismatch: cannot assign '" + expressionType
                            + "' to '" + declaration.name() + " : "
                            + declaration.typeName() + "'"
            );
            validateLiteralBounds(
                    declaration.typeName(),
                    declaration.initializer()
            );
            emit("STORE_L " + symbol.baseSlot, declaration.line(),
                    declaration.name() + " : " + declaration.typeName()
                            + " -> L" + symbol.baseSlot);
        }
    }

    protected void compileArrayVarDecl(VarDecl declaration) {
        String baseElementType = getBaseElementType(
                declaration.typeName()
        );
        List<Integer> dimensions = new ArrayList<>();

        if (declaration.arrayDimensions() != null
                && !declaration.arrayDimensions().isEmpty()) {
            for (int d = 0; d < declaration.arrayDimensions().size(); d++) {
                Expr dimension = declaration.arrayDimensions().get(d);

                if (dimension instanceof IntLiteral literal) {
                    if (literal.value() <= 0) {
                        error(
                                "GRR-HEAP-501",
                                "Invalid Heap Array Dimension",
                                "Dimension " + d + " size for '"
                                        + declaration.name()
                                        + "' must be a positive integer (got "
                                        + literal.value() + ").",
                                "H_ALLOC requires at least one heap slot per "
                                        + "dimension.",
                                "Change the dimension size to a positive "
                                        + "integer >= 1.",
                                dimension.line(),
                                dimension.column()
                        );
                    }

                    dimensions.add((int) Math.max(1, literal.value()));
                } else {
                    dimensions.add(1);
                }
            }
        } else if (declaration.arraySizeExpr()
                instanceof IntLiteral literal) {
            dimensions.add((int) Math.max(1, literal.value()));
        } else if (declaration.initializer()
                instanceof ArrayLiteral literal) {
            dimensions.addAll(inferArrayDimensions(literal));
        } else if (declaration.initializer()
                instanceof NewArrayExpr newArray
                && newArray.size() instanceof IntLiteral literal) {
            dimensions.add((int) literal.value());
        }

        if (dimensions.isEmpty()) {
            dimensions.add(1);
        }

        int totalSlots = dimensions.stream()
                .reduce(1, (a, b) -> a * b);

        if (declaration.initializer() instanceof ArrayLiteral literal) {
            validateArrayLiteralDimensions(
                    declaration, literal, dimensions, 0
            );
        }

        if (declaration.isConst()) {
            compileConstArrayDecl(
                    declaration, baseElementType, dimensions, totalSlots
            );
            return;
        }

        if (currentSubroutine.equals("_global")
                && isStaticArrayInitializer(
                        declaration.initializer())) {
            compileGlobalStaticArrayDecl(
                    declaration, baseElementType, dimensions, totalSlots
            );
            return;
        }

        compileLocalHeapArrayDecl(
                declaration, baseElementType, dimensions, totalSlots
        );
    }

    /**
     * Checks that nested array literals fit the declared shape. A literal may
     * be shorter than a dimension (the remaining slots are zero-filled), but a
     * row wider than its dimension would be reinterpreted by Horner indexing
     * as elements from later rows.
     */
    private void validateArrayLiteralDimensions(
            VarDecl declaration,
            Expr expr,
            List<Integer> dimensions,
            int depth
    ) {
        if (depth >= dimensions.size()) return;
        if (!(expr instanceof ArrayLiteral literal)) return;

        int expected = dimensions.get(depth);

        if (literal.elements().size() > expected) {
            error(
                    "GRR-HEAP-515",
                    "Array Literal Exceeds Declared Dimension",
                    "Row at depth " + depth + " has "
                            + literal.elements().size()
                            + " element(s), but '" + declaration.name()
                            + "' declares a size of " + expected
                            + " for that dimension.",
                    "The literal would be flattened and indexed with "
                            + "strides from the declared dimensions, so "
                            + "elements would move to the wrong row.",
                    "Declare '" + declaration.name() + "' with the shape "
                            + "of its literal, or resize the literal. Current "
                            + "dimensions: " + joinDimensions(dimensions)
                            + ".",
                    literal.line(),
                    literal.column()
            );
            return;
        }

        if (depth + 1 < dimensions.size()) {
            for (Expr element : literal.elements()) {
                validateArrayLiteralDimensions(
                        declaration, element, dimensions, depth + 1
                );
            }
        }
    }

    /**
     * Constant arrays are compile-time data. They are emitted into the module's
     * :=_const_&lt;module&gt; data section (globally, or hoisted there for locals so
     * the local slot only holds the static address). Contents are flattened
     * with Horner's method, matching the heap index computation.
     */
    private void compileConstArrayDecl(
            VarDecl declaration,
            String baseElementType,
            List<Integer> dimensions,
            int totalSlots
    ) {
        if (!isStaticArrayInitializer(declaration.initializer())) {
            error(
                    "GRR-HEAP-511",
                    "Constant Array Requires Literal Data",
                    "Constant array '" + declaration.name()
                            + "' must be initialized with an array literal "
                            + "of literal values.",
                    "Constant arrays are emitted into the "
                            + ":=_const_<module> data section at compile "
                            + "time, so their contents must be known "
                            + "statically.",
                    "Use literal elements such as '[1, 2, 3]', or declare "
                            + "the array with 'let' to allocate it on the "
                            + "heap.",
                    declaration.line(),
                    declaration.column()
            );
            return;
        }

        if (declaration.initializer() == null
                && declaration.arraySizeExpr() == null
                && (declaration.arrayDimensions() == null
                || declaration.arrayDimensions().isEmpty())) {
            error(
                    "GRR-HEAP-503",
                    "Missing Array Size or Initializer",
                    "Array declaration 'const " + declaration.name()
                            + " : " + declaration.typeName()
                            + "' requires either a slot count or an "
                            + "initializer.",
                    "Without a slot count or initializer, the compiler "
                            + "cannot know how many slots the constant data "
                            + "section holds.",
                    "Specify a fixed length or provide an array literal.",
                    declaration.line(),
                    declaration.column()
            );
            return;
        }

        validateStaticArrayLiteral(
                declaration, baseElementType, dimensions, totalSlots
        );

        String sectionName = arraySectionName(declaration, true);
        String dataSubName = sectionName.replaceFirst("^:=", "");
        boolean isGlobal = currentSubroutine.equals("_global");
        String varName = isGlobal
                ? arrayDataVarName(declaration)
                : uniqueConstArrayVarName(
                        sectionName,
                        currentSubroutine + "_" + declaration.name()
                );
        String asmSymbolName = dataSubName + "." + varName;

        globalDataDeclarations.add(new GlobalDataDeclaration(
                sectionName,
                varName,
                asmSymbolName,
                GrrTsTypes.vmType(baseElementType),
                true,
                formatGlobalArrayInitializer(
                        declaration.initializer(),
                        baseElementType,
                        dimensions,
                        totalSlots
                ),
                declaration.line()
        ));

        if (isGlobal) {
            TopLevelSymbol info = new TopLevelSymbol();
            info.name = declaration.name();
            info.asmSymbolName = asmSymbolName;
            info.sectionName = sectionName;
            info.typeName = declaration.typeName();
            info.isConst = true;
            info.isExported = declaration.isExported();
            info.slotInGlobal = -1;
            info.isArray = true;
            info.isHeapPointer = false;
            info.arrayDimensions = dimensions.stream()
                    .mapToInt(Integer::intValue)
                    .toArray();
            info.knownArrayLength = totalSlots;
            info.line = declaration.line();
            info.sourceFile = declaration.sourceFile();

            topLevelSymbols.put(declaration.name(), info);
            topLevelSymbols.put(asmSymbolName, info);

            if (!varName.equals(declaration.name())) {
                topLevelSymbols.put(varName, info);
            }
            return;
        }

        LocalVariableSymbol symbol = allocateVariable(
                declaration.name(),
                declaration.typeName(),
                true,
                false,
                totalSlots,
                declaration.line(),
                declaration.column(),
                dimensions.stream().mapToInt(Integer::intValue).toArray()
        );
        symbol.isHeapPointer = false;

        emit("PUSH_ADDR " + asmSymbolName, declaration.line(),
                "push const array data " + asmSymbolName);
        emit("STORE_L " + symbol.baseSlot, declaration.line(),
                "bind const array " + declaration.name() + " -> L"
                        + symbol.baseSlot);
    }

    /**
     * Top-level mutable arrays with a compile-time literal (or no initializer)
     * are static data in the module's :=&lt;module&gt; section. The symbol is the
     * array's base address (PUSH_ADDR), like a constant array, but the section
     * stays writable so elements can still be assigned later.
     */
    private void compileGlobalStaticArrayDecl(
            VarDecl declaration,
            String baseElementType,
            List<Integer> dimensions,
            int totalSlots
    ) {
        if (declaration.initializer() == null
                && declaration.arraySizeExpr() == null
                && (declaration.arrayDimensions() == null
                || declaration.arrayDimensions().isEmpty())) {
            error(
                    "GRR-HEAP-503",
                    "Missing Array Size or Initializer",
                    "Array declaration 'let " + declaration.name()
                            + " : " + declaration.typeName()
                            + "' requires either a slot count or an "
                            + "initializer.",
                    "Without a slot count or initializer, the compiler "
                            + "cannot know how many slots the data section "
                            + "holds.",
                    "Specify a fixed length or provide an array literal.",
                    declaration.line(),
                    declaration.column()
            );
        }

        String sectionName = arraySectionName(declaration, false);
        String dataSubName = sectionName.replaceFirst("^:=", "");
        String varName = arrayDataVarName(declaration);
        String asmSymbolName = dataSubName + "." + varName;

        TopLevelSymbol info = new TopLevelSymbol();
        info.name = declaration.name();
        info.asmSymbolName = asmSymbolName;
        info.sectionName = sectionName;
        info.typeName = declaration.typeName();
        info.isConst = false;
        info.isExported = declaration.isExported();
        info.slotInGlobal = -1;
        info.isArray = true;
        info.isHeapPointer = false;
        info.arrayDimensions = dimensions.stream()
                .mapToInt(Integer::intValue)
                .toArray();
        info.knownArrayLength = totalSlots;
        info.line = declaration.line();
        info.sourceFile = declaration.sourceFile();

        topLevelSymbols.put(declaration.name(), info);
        topLevelSymbols.put(asmSymbolName, info);

        if (!varName.equals(declaration.name())) {
            topLevelSymbols.put(varName, info);
        }

        validateStaticArrayLiteral(
                declaration, baseElementType, dimensions, totalSlots
        );

        globalDataDeclarations.add(new GlobalDataDeclaration(
                sectionName,
                varName,
                asmSymbolName,
                GrrTsTypes.vmType(baseElementType),
                false,
                formatGlobalArrayInitializer(
                        declaration.initializer(),
                        baseElementType,
                        dimensions,
                        totalSlots
                ),
                declaration.line()
        ));
    }

    private void compileLocalHeapArrayDecl(
            VarDecl declaration,
            String baseElementType,
            List<Integer> dimensions,
            int totalSlots
    ) {
        int knownLength = totalSlots;

        LocalVariableSymbol symbol = allocateVariable(
                declaration.name(),
                declaration.typeName(),
                declaration.isConst(),
                false,
                knownLength,
                declaration.line(),
                declaration.column(),
                dimensions.stream().mapToInt(Integer::intValue).toArray()
        );
        symbol.isHeapPointer = true;
        registerHeapArray(symbol);

        HeapAllocationInfo heap = new HeapAllocationInfo();
        heap.subroutine = currentSubroutine;
        heap.variableName = declaration.name();
        heap.localRefSlot = symbol.baseSlot;
        heap.elementType = baseElementType;
        heap.staticLength = knownLength;
        heap.dimensions = dimensions.stream()
                .mapToInt(Integer::intValue)
                .toArray();
        heap.line = declaration.line();
        heapAllocations.add(heap);

        if (declaration.initializer() instanceof ArrayLiteral literal) {
            List<GrrTsTypeSystem.FlatItem> flattened =
                    flattenArrayLiteral(literal, dimensions, List.of());

            if (flattened.size() > knownLength) {
                error(
                        "GRR-HEAP-502",
                        "Array Literal Exceeds Capacity",
                        "Array literal has " + flattened.size()
                                + " elements, exceeding declared capacity "
                                + knownLength + " of '" + declaration.name()
                                + "'.",
                        "The declaration allocates " + knownLength
                                + " heap slots via H_ALLOC.",
                        "Increase the array capacity or remove extra "
                                + "elements.",
                        declaration.line(),
                        declaration.column()
                );
            }

            emit("PUSH " + Math.max(1, knownLength), declaration.line(),
                    "nslots for " + declaration.name() + " ("
                            + joinDimensions(dimensions) + " 1D flat)");
            emit("H_ALLOC", declaration.line(),
                    "allocate heap array " + declaration.name());

            if (options.emitHeapSetType()) {
                emit("DUP", declaration.line(), null);
                emit("H_SET_TYPE " + GrrTsTypes.vmType(
                                normalizePrimitive(baseElementType)),
                        declaration.line(), null);
            }

            emit("STORE_L " + symbol.baseSlot, declaration.line(),
                    "store heap reference " + declaration.name() + " -> L"
                            + symbol.baseSlot);

            for (GrrTsTypeSystem.FlatItem item : flattened) {
                String elementType = compileExpression(
                        item.expr(), baseElementType
                );
                checkTypeCompatibility(
                        baseElementType,
                        elementType,
                        item.expr(),
                        "Element of array '" + declaration.name()
                                + "' expects '" + baseElementType
                                + "', got '" + elementType + "'"
                );
                validateLiteralBounds(baseElementType, item.expr());
                emit("LOAD_L " + symbol.baseSlot, item.expr().line(),
                        "load reference " + declaration.name());

                if (item.flatIndex() > 0) {
                    emit("PUSH " + item.flatIndex(), item.expr().line(),
                            "offset +" + item.flatIndex());
                    emit("ADD", item.expr().line(), null);
                }

                emit("H_STORE", item.expr().line(),
                        declaration.name() + "[]");
            }
            return;
        }

        if (declaration.initializer() == null) {
            emit("PUSH " + Math.max(1, knownLength), declaration.line(),
                    "nslots for " + declaration.name() + " ("
                            + joinDimensions(dimensions) + " 1D flat)");
            emit("H_ALLOC", declaration.line(),
                    "allocate heap array " + declaration.name());

            if (options.emitHeapSetType()) {
                emit("DUP", declaration.line(), null);
                emit("H_SET_TYPE " + GrrTsTypes.vmType(
                                normalizePrimitive(baseElementType)),
                        declaration.line(), null);
            }

            emit("STORE_L " + symbol.baseSlot, declaration.line(),
                    "store heap reference " + declaration.name() + " -> L"
                            + symbol.baseSlot);
            return;
        }

        String initType = compileExpression(
                declaration.initializer(), declaration.typeName()
        );
        checkTypeCompatibility(
                declaration.typeName(),
                initType,
                declaration.initializer(),
                "Type mismatch: cannot initialize '" + declaration.name()
                        + " : " + declaration.typeName() + "' with '"
                        + initType + "'"
        );
        emit("STORE_L " + symbol.baseSlot, declaration.line(),
                "store heap reference " + declaration.name() + " -> L"
                        + symbol.baseSlot);
    }

    /**
     * Top-level arrays with a compile-time literal (or no initializer) are
     * emitted as static data in the module data section. A dynamic initializer
     * such as a call, {@code new}, or another variable is an address owned by
     * the calling scope, so it is kept in a {@code _global} frame slot and
     * freed with that scope instead of being written into static data.
     */
    private static boolean isStaticArrayInitializer(Expr expr) {
        if (expr == null) return true;

        if (expr instanceof ArrayLiteral literal) {
            for (Expr element : literal.elements()) {
                if (!isStaticArrayInitializer(element)) return false;
            }

            return true;
        }

        return expr instanceof IntLiteral
                || expr instanceof FloatLiteral
                || expr instanceof CharLiteral
                || expr instanceof BoolLiteral
                || expr instanceof StringLiteral
                || (expr instanceof UnaryExpr unary
                && (unary.operator().equals("-")
                || unary.operator().equals("+"))
                && (unary.operand() instanceof IntLiteral
                || unary.operand() instanceof FloatLiteral));
    }

    private void validateStaticArrayLiteral(
            VarDecl declaration,
            String baseElementType,
            List<Integer> dimensions,
            int totalSlots
    ) {
        if (!(declaration.initializer() instanceof ArrayLiteral literal)) {
            return;
        }

        List<GrrTsTypeSystem.FlatItem> flattened =
                flattenArrayLiteral(literal, dimensions, List.of());

        if (flattened.size() > totalSlots) {
            error(
                    "GRR-HEAP-502",
                    "Array Literal Exceeds Capacity",
                    "Array literal has " + flattened.size()
                            + " elements, exceeding declared capacity "
                            + totalSlots + " of '" + declaration.name()
                            + "'.",
                    "The constant data section holds " + totalSlots
                            + " slots for this array.",
                    "Increase the array capacity or remove extra "
                            + "elements.",
                    declaration.line(),
                    declaration.column()
            );
        }

        for (GrrTsTypeSystem.FlatItem item : flattened) {
            if (item.expr() instanceof StringLiteral
                    && !baseElementType.equals("char")) {
                checkTypeCompatibility(
                        baseElementType,
                        "string",
                        item.expr(),
                        "Array element expects '" + baseElementType
                                + "', got 'string'"
                );
            } else if (item.expr() instanceof FloatLiteral
                    && isIntegerType(baseElementType)) {
                checkTypeCompatibility(
                        baseElementType,
                        "float",
                        item.expr(),
                        "Array element expects '" + baseElementType
                                + "', got 'float'"
                );
            }

            validateLiteralBounds(baseElementType, item.expr());
        }
    }

    private String arraySectionName(VarDecl declaration, boolean constant) {
        String module = arrayModule(declaration);

        if (module.isEmpty()) {
            return constant ? ":=_const_data" : ":=_data";
        }

        return (constant ? ":=_const_" : ":=") + module;
    }

    private String arrayModule(VarDecl declaration) {
        if (declaration.name().contains(".")) {
            return declaration.name().split("\\.")[0];
        }

        String file = declaration.sourceFile() != null
                ? declaration.sourceFile()
                : currentFile;

        if (file == null || file.equals(entryFile)) {
            return "";
        }

        String alias = GrrTsImportResolver.deriveAliasFromPath(file);
        return alias == null ? "" : alias;
    }

    private static String arrayDataVarName(VarDecl declaration) {
        return declaration.name().contains(".")
                ? declaration.name().substring(
                declaration.name().indexOf('.') + 1)
                : declaration.name();
    }

    private String uniqueConstArrayVarName(
            String sectionName,
            String preferred
    ) {
        String candidate = preferred;
        int suffix = 2;

        while (hasDataDeclaration(sectionName, candidate)) {
            candidate = preferred + "_" + suffix++;
        }

        return candidate;
    }

    private boolean hasDataDeclaration(String sectionName, String varName) {
        for (GlobalDataDeclaration declaration : globalDataDeclarations) {
            if (declaration.sectionName.equals(sectionName)
                    && declaration.varName.equals(varName)) {
                return true;
            }
        }

        return false;
    }

    private static String joinDimensions(List<Integer> dimensions) {
        StringBuilder builder = new StringBuilder();

        for (int i = 0; i < dimensions.size(); i++) {
            if (i > 0) builder.append('x');
            builder.append(dimensions.get(i));
        }

        return builder.toString();
    }

    protected void compileAssignStmt(AssignStmt statement) {
        if (statement.target() instanceof IndexExpr index) {
            compileArrayElementAssign(
                    index,
                    statement.operator(),
                    statement.value(),
                    statement.line()
            );
            return;
        }

        ResolvedLValue resolved = resolveLValue(statement.target());

        if (resolved == null) return;

        if (resolved.isConst()) {
            error(
                    "GRR-MEM-404",
                    "Assignment to Constant Variable",
                    "Cannot reassign to constant '" + resolved.label() + "'.",
                    "The variable was declared with 'const', making its "
                            + "local memory slot read-only.",
                    "Change the declaration from 'const' to 'let'.",
                    statement.line(),
                    statement.column()
            );
        }

        ResolvedStructDef targetStruct = structs.get(resolved.typeName());

        if (targetStruct != null) {
            if (!statement.operator().equals("=")) {
                error(
                        "GRR-TYP-304",
                        "Invalid Operator on Struct",
                        "Compound assignment '" + statement.operator()
                                + "' cannot be applied to struct '"
                                + resolved.typeName() + "'.",
                        "GRRVM arithmetic instructions operate on single "
                                + "primitive stack slots, not multi-slot "
                                + "structs.",
                        "Update individual struct fields directly.",
                        statement.line(),
                        statement.column()
                );
                return;
            }

            if (statement.value() instanceof StructLiteral literal) {
                compileStructLiteralIntoTarget(
                        literal,
                        targetStruct,
                        resolved.slotIndex(),
                        resolved.label()
                );
            } else {
                String valueType = compileExpression(
                        statement.value(), resolved.typeName()
                );
                checkTypeCompatibility(
                        resolved.typeName(),
                        valueType,
                        statement.value(),
                        "Cannot assign '" + valueType + "' to '"
                                + resolved.label() + "' of struct type '"
                                + resolved.typeName() + "'"
                );

                for (int offset = targetStruct.totalSlots - 1;
                     offset >= 0; offset--) {
                    emit(
                            "STORE_L " + (resolved.slotIndex() + offset),
                            statement.line(),
                            resolved.label()
                    );
                }
            }
            return;
        }

        if (isArrayType(resolved.typeName())) {
            if (!statement.operator().equals("=")) {
                error(
                        "GRR-HEAP-510",
                        "Invalid Compound Assignment on Array",
                        "Compound operator '" + statement.operator()
                                + "' cannot be applied to array variable '"
                                + resolved.label() + "'.",
                        "Array references cannot be combined directly with "
                                + "arithmetic operators.",
                        "Assign individual elements instead.",
                        statement.line(),
                        statement.column()
                );
                return;
            }

            if (statement.value() instanceof ArrayLiteral literal) {
                LocalVariableSymbol symbol = resolveArraySymbol(
                        new Identifier(
                                resolved.label(),
                                statement.line(),
                                statement.column()
                        )
                );
                List<Integer> dimensions = symbol != null
                        && symbol.arrayDimensions != null
                        && symbol.arrayDimensions.length > 0
                        ? java.util.Arrays.stream(symbol.arrayDimensions)
                        .boxed().toList()
                        : inferArrayDimensions(literal);
                List<GrrTsTypeSystem.FlatItem> flattened =
                        flattenArrayLiteral(literal, dimensions, List.of());
                String baseElementType = getBaseElementType(
                        resolved.typeName()
                );
                int knownLength = symbol != null
                        && symbol.knownArrayLength != null
                        ? symbol.knownArrayLength
                        : dimensions.stream().reduce(1, (a, b) -> a * b);

                if (flattened.size() > knownLength) {
                    error(
                            "GRR-HEAP-502",
                            "Array Literal Exceeds Capacity",
                            "Array literal has " + flattened.size()
                                    + " elements, exceeding declared capacity "
                                    + knownLength + " of '"
                                    + resolved.label() + "'.",
                            "The declaration allocates " + knownLength
                                    + " heap slots.",
                            "Increase the capacity or remove extra elements.",
                            statement.line(),
                            statement.column()
                    );
                }

                for (GrrTsTypeSystem.FlatItem item : flattened) {
                    String elementType = compileExpression(
                            item.expr(), baseElementType
                    );
                    checkTypeCompatibility(
                            baseElementType,
                            elementType,
                            item.expr(),
                            "Element of array '" + resolved.label()
                                    + "' expects '" + baseElementType
                                    + "', got '" + elementType + "'"
                    );
                    validateLiteralBounds(baseElementType, item.expr());

                    if (symbol != null && symbol.isGlobal
                            && symbol.asmSymbolName != null) {
                        if (symbol.isHeapPointer) {
                            emit("LOAD " + symbol.asmSymbolName,
                                    item.expr().line(),
                                    "load global heap ref "
                                            + resolved.label());
                        } else {
                            emit("PUSH_ADDR " + symbol.asmSymbolName,
                                    item.expr().line(),
                                    "push global array addr "
                                            + resolved.label());
                        }
                    } else {
                        emit("LOAD_L " + resolved.slotIndex(),
                                item.expr().line(),
                                "load reference " + resolved.label());
                    }

                    if (item.flatIndex() > 0) {
                        emit("PUSH " + item.flatIndex(),
                                item.expr().line(), null);
                        emit("ADD", item.expr().line(), null);
                    }

                    emit("H_STORE", item.expr().line(),
                            resolved.label() + "[]");
                }
                return;
            }

            LocalVariableSymbol target = resolveArraySymbol(
                    new Identifier(
                            resolved.label(),
                            statement.line(),
                            statement.column()
                    )
            );

            if (target != null && target.isGlobal
                    && target.asmSymbolName != null
                    && !target.isHeapPointer) {
                compileStaticArrayCopy(statement, resolved, target);
                return;
            }
        }

        TopLevelSymbol top = topSymbol(resolved.label());

        if (top != null) {
            if (!top.isExported && top.sourceFile != null
                    && !top.sourceFile.equals(currentFile)) {
                errorAt(
                        currentFile,
                        getCurrentScopeLabel(),
                        "typecheck",
                        "GRR-VIS-602",
                        "Private Variable '" + resolved.label()
                                + "' Cannot Be Assigned",
                        "Variable '" + resolved.label() + "' declared in '"
                                + top.sourceFile + "' is private and cannot "
                                + "be mutated from '" + currentFile + "'.",
                        "Variables in GRR-TS are private by default. Only "
                                + "exported variables can be accessed outside "
                                + "their file.",
                        "Add 'export' to the declaration in '"
                                + top.sourceFile + "'.",
                        statement.line(),
                        statement.column()
                );
            }

            String target = top.asmSymbolName;

            if (statement.operator().equals("=")) {
                String valueType = compileExpression(
                        statement.value(), resolved.typeName()
                );
                checkTypeCompatibility(
                        resolved.typeName(),
                        valueType,
                        statement.value(),
                        "Type mismatch: cannot assign '" + valueType
                                + "' to '" + resolved.label() + " : "
                                + resolved.typeName() + "'"
                );
                validateLiteralBounds(
                        resolved.typeName(), statement.value()
                );
                emit("STORE " + target, statement.line(),
                        "store global " + target);
            } else {
                emit("LOAD " + target, statement.line(),
                        "load global " + target);
                String valueType = compileExpression(
                        statement.value(), resolved.typeName()
                );
                checkTypeCompatibility(
                        resolved.typeName(),
                        valueType,
                        statement.value(),
                        "Type mismatch in '" + statement.operator()
                                + "': cannot combine '"
                                + resolved.typeName() + "' with '"
                                + valueType + "'"
                );
                emit(compoundMnemonic(statement.operator()),
                        statement.line(), null);
                emit("STORE " + target, statement.line(),
                        "store global " + target);
            }
            return;
        }

        if (statement.operator().equals("=")) {
            String valueType = compileExpression(
                    statement.value(), resolved.typeName()
            );
            checkTypeCompatibility(
                    resolved.typeName(),
                    valueType,
                    statement.value(),
                    "Type mismatch: cannot assign '" + valueType + "' to '"
                            + resolved.label() + " : " + resolved.typeName()
                            + "'"
            );
            validateLiteralBounds(resolved.typeName(), statement.value());
            emit("STORE_L " + resolved.slotIndex(), statement.line(),
                    "store " + resolved.label());
        } else {
            emit("LOAD_L " + resolved.slotIndex(), statement.line(),
                    "load " + resolved.label());
            String valueType = compileExpression(
                    statement.value(), resolved.typeName()
            );
            checkTypeCompatibility(
                    resolved.typeName(),
                    valueType,
                    statement.value(),
                    "Type mismatch in '" + statement.operator()
                            + "': cannot combine '" + resolved.typeName()
                            + "' with '" + valueType + "'"
            );

            if (statement.operator().equals("%=")
                    && resolved.typeName().equals("float")) {
                error(
                        "GRR-TYP-305",
                        "Invalid Modulo on Float",
                        "Modulo operator '%=' cannot be used on 'float' "
                                + "variable '" + resolved.label() + "'.",
                        "GRRVM's MOD opcode operates on integer operands "
                                + "only.",
                        "Use integer types for modulo arithmetic.",
                        statement.line(),
                        statement.column()
                );
            }

            emit(compoundMnemonic(statement.operator()),
                    statement.line(),
                    resolved.label() + " " + statement.operator());
            emit("STORE_L " + resolved.slotIndex(), statement.line(),
                    "store " + resolved.label());
        }
    }

    /**
     * A top-level array with static storage cannot be rebound to another heap
     * pointer, so a whole-array assignment copies the source elements into the
     * destination slots instead of storing a pointer over the first element.
     */
    private void compileStaticArrayCopy(
            AssignStmt statement,
            ResolvedLValue resolved,
            LocalVariableSymbol target
    ) {
        String valueType = compileExpression(
                statement.value(), resolved.typeName()
        );
        checkTypeCompatibility(
                resolved.typeName(),
                valueType,
                statement.value(),
                "Type mismatch: cannot assign '" + valueType
                        + "' to '" + resolved.label() + " : "
                        + resolved.typeName() + "'"
        );

        int length = target.knownArrayLength != null
                ? target.knownArrayLength
                : 1;
        int tempSlot = allocateAnonymousArraySlot(statement.line());

        emit("STORE_L " + tempSlot, statement.line(),
                "save array source for " + resolved.label());

        for (int index = 0; index < length; index++) {
            emit("LOAD_L " + tempSlot, statement.line(),
                    "load array source for " + resolved.label());

            if (index > 0) {
                emit("PUSH " + index, statement.line(), null);
                emit("ADD", statement.line(), null);
            }

            emit("H_LOAD", statement.line(),
                    resolved.label() + " source element " + index);

            emit("PUSH_ADDR " + target.asmSymbolName, statement.line(),
                    "push destination array addr " + resolved.label());

            if (index > 0) {
                emit("PUSH " + index, statement.line(), null);
                emit("ADD", statement.line(), null);
            }

            emit("H_STORE", statement.line(),
                    resolved.label() + "[]");
        }

        if (statement.value() instanceof CallExpr
                || statement.value() instanceof NewArrayExpr) {
            emit("LOAD_L " + tempSlot, statement.line(),
                    "load copied array source for release");
            emit("H_FREE", statement.line(),
                    "free array source of copied assignment");
        }
    }

    private int allocateAnonymousArraySlot(int line) {
        int tempSlot = nextLocalSlot++;
        nextByteOffset += 4;

        LocalSlotAllocation allocation = new LocalSlotAllocation(
                tempSlot,
                currentSubroutine,
                "__arr_tmp_" + tempSlot,
                "__arr_tmp_" + tempSlot + " (heap ref)",
                tempSlot,
                0,
                nextByteOffset - 4,
                "int32",
                "int32[]",
                false,
                false,
                line
        );
        allocation.isHeapRef = true;
        localAllocations.add(allocation);

        return tempSlot;
    }

    private static String compoundMnemonic(String operator) {
        return switch (operator) {
            case "+=" -> "ADD";
            case "-=" -> "SUB";
            case "*=" -> "MUL";
            case "/=" -> "DIV";
            case "%=" -> "MOD";
            default -> "ADD";
        };
    }

    protected void compileIfStmt(IfStmt statement) {
        String conditionType = compileExpression(
                statement.condition(), null
        );

        if (structs.containsKey(conditionType)
                || conditionType.equals("void")) {
            error(
                    "GRR-TYP-306",
                    "Invalid Condition Expression",
                    "If condition must evaluate to a scalar or boolean "
                            + "value, got '" + conditionType + "'.",
                    "The JZ instruction pops a single scalar value to test "
                            + "against 0.",
                    "Compare a primitive field or scalar expression.",
                    statement.condition().line(),
                    statement.condition().column()
            );
        }

        if (statement.elseBranch() != null) {
            String elseLabel = newLocalLabel("else");
            String endLabel = newLocalLabel("endif");

            emit("JZ ." + elseLabel, statement.line(),
                    "branch to else if false (0)");
            compileStatement(statement.thenBranch());
            emit("JUMP ." + endLabel, statement.line(),
                    "skip else branch");
            emitLabel(elseLabel, statement.elseBranch().line(),
                    "else branch");
            compileStatement(statement.elseBranch());
            emitLabel(endLabel, statement.line(), "end if");
        } else {
            String endLabel = newLocalLabel("endif");
            emit("JZ ." + endLabel, statement.line(),
                    "skip then branch if false (0)");
            compileStatement(statement.thenBranch());
            emitLabel(endLabel, statement.line(), "end if");
        }
    }

    protected void compileWhileStmt(WhileStmt statement) {
        String startLabel = newLocalLabel("while_cond");
        String endLabel = newLocalLabel("while_end");

        emitLabel(startLabel, statement.line(), "while loop condition");

        String conditionType = compileExpression(
                statement.condition(), null
        );

        if (structs.containsKey(conditionType)
                || conditionType.equals("void")) {
            error(
                    "GRR-TYP-306",
                    "Invalid While Condition",
                    "While condition must be a scalar or boolean, got '"
                            + conditionType + "'.",
                    "JZ requires a single primitive value on top of the "
                            + "stack.",
                    "Provide a boolean or numeric comparison.",
                    statement.condition().line(),
                    statement.condition().column()
            );
        }

        emit("JZ ." + endLabel, statement.line(),
                "exit while loop if 0");

        loopStack.add(new LoopContext(
                endLabel, startLabel, heapArrayScopes.size()
        ));
        compileStatement(statement.body());
        loopStack.remove(loopStack.size() - 1);

        emit("JUMP ." + startLabel, statement.line(),
                "repeat while loop");
        emitLabel(endLabel, statement.line(), "end while");
    }

    protected void compileDoWhileStmt(DoWhileStmt statement) {
        String bodyLabel = newLocalLabel("do_body");
        String conditionLabel = newLocalLabel("do_cond");
        String endLabel = newLocalLabel("do_end");

        emitLabel(bodyLabel, statement.line(), "do-while body");
        loopStack.add(new LoopContext(
                endLabel, conditionLabel, heapArrayScopes.size()
        ));
        compileStatement(statement.body());
        loopStack.remove(loopStack.size() - 1);

        emitLabel(conditionLabel, statement.condition().line(),
                "do-while condition");

        String conditionType = compileExpression(
                statement.condition(), null
        );

        if (structs.containsKey(conditionType)
                || conditionType.equals("void")) {
            error(
                    "GRR-TYP-306",
                    "Invalid Do-While Condition",
                    "Do-while condition must be a scalar or boolean, got '"
                            + conditionType + "'.",
                    "JNZ requires a single scalar value on top of the stack.",
                    "Use a boolean or scalar comparison expression.",
                    statement.condition().line(),
                    statement.condition().column()
            );
        }

        emit("JNZ ." + bodyLabel, statement.condition().line(),
                "repeat do-while if non-zero");
        emitLabel(endLabel, statement.line(), "end do-while");
    }

    protected void compileForStmt(ForStmt statement) {
        pushScope();

        if (statement.init() != null) {
            compileStatement(statement.init());
        }

        String conditionLabel = newLocalLabel("for_cond");
        String stepLabel = newLocalLabel("for_step");
        String endLabel = newLocalLabel("for_end");

        emitLabel(conditionLabel, statement.line(), "for loop condition");

        if (statement.condition() != null) {
            String conditionType = compileExpression(
                    statement.condition(), null
            );

            if (structs.containsKey(conditionType)
                    || conditionType.equals("void")) {
                error(
                        "GRR-TYP-306",
                        "Invalid For-Loop Condition",
                        "For-loop condition must be a scalar or boolean, "
                                + "got '" + conditionType + "'.",
                        "JZ requires a single scalar value on top of the "
                                + "stack.",
                        "Use a comparison expression such as 'i < 10'.",
                        statement.condition().line(),
                        statement.condition().column()
                );
            }

            emit("JZ ." + endLabel, statement.line(),
                    "exit for loop if 0");
        }

        loopStack.add(new LoopContext(
                endLabel, stepLabel, heapArrayScopes.size()
        ));
        compileStatement(statement.body());
        loopStack.remove(loopStack.size() - 1);

        emitLabel(stepLabel, statement.line(), "for loop step");

        if (statement.update() instanceof AssignStmt assignment) {
            compileAssignStmt(assignment);
        } else if (statement.update() instanceof Expr update) {
            String updateType = compileExpression(update, null);
            int slots = getTypeSlotCount(updateType);

            for (int i = 0; i < slots; i++) {
                emit("POP", statement.line(),
                        "discard for-step expression value");
            }
        }

        emit("JUMP ." + conditionLabel, statement.line(),
                "next iteration");
        emitLabel(endLabel, statement.line(), "end for loop");
        popScope();
    }

    protected void compileReturnStmt(ReturnStmt statement) {
        if (currentSubroutine.equals("_global")) {
            if (statement.value() != null) {
                error(
                        "GRR-FN-324",
                        "Cannot Return Value from ::_global",
                        "Top-level ::_global scope terminates with HALT and "
                                + "cannot return a value.",
                        "A 'return <expr>;' statement was used outside of a "
                                + "function declaration.",
                        "Wrap the logic in a function or use 'return;'.",
                        statement.line(),
                        statement.column()
                );
            }

            emit("HALT", statement.line(), "early exit from _global");
            return;
        }

        if (currentReturnType.equals("void")) {
            if (statement.value() != null) {
                error(
                        "GRR-FN-325",
                        "Unexpected Return Value in Void Function",
                        "Function '" + currentSubroutine + "' has return "
                                + "type 'void' and cannot return a value.",
                        "The function signature specifies ': void', so "
                                + "callers do not pop a return value.",
                        "Change the return type or use 'return;'.",
                        statement.line(),
                        statement.column()
                );
            }

            emitLiveHeapFrees(null);
            emit("RET", statement.line(),
                    "return from " + currentSubroutine);
        } else {
            if (statement.value() == null) {
                error(
                        "GRR-FN-326",
                        "Empty Return in Non-Void Function",
                        "Function '" + currentSubroutine
                                + "' must return a value of type '"
                                + currentReturnType + "'.",
                        "An empty 'return;' leaves the operand stack without "
                                + "the expected result before RET.",
                        "Return a '" + currentReturnType
                                + "' expression, e.g. 'return 0;'.",
                        statement.line(),
                        statement.column()
                );
                emitPushZero(currentReturnType, statement.line(), null);
            } else {
                String valueType = compileExpression(
                        statement.value(), currentReturnType
                );
                checkTypeCompatibility(
                        currentReturnType,
                        valueType,
                        statement.value(),
                        "Return type mismatch in '" + currentSubroutine
                                + "': expected '" + currentReturnType
                                + "', got '" + valueType + "'"
                );
            }

            emitLiveHeapFrees(returnedArraySymbol(statement.value()));
            emit("RET", statement.line(),
                    "return " + currentReturnType + " from "
                            + currentSubroutine);
        }
    }

    private LocalVariableSymbol returnedArraySymbol(Expr expr) {
        Expr current = expr;

        while (current instanceof CastExpr cast) {
            current = cast.expression();
        }

        if (!(current instanceof Identifier identifier)) return null;

        LocalVariableSymbol symbol = lookupVariable(identifier.name());
        return symbol != null && symbol.isHeapPointer ? symbol : null;
    }

    protected void compileBreakStmt(BreakStmt statement) {
        if (loopStack.isEmpty()) {
            error(
                    "GRR-SYN-105",
                    "'break' Outside of Loop",
                    "'break' statement can only be used inside a while, "
                            + "do-while, or for loop.",
                    "No enclosing loop target label exists at this line.",
                    "Remove 'break;' or place it inside a loop body.",
                    statement.line(),
                    statement.column()
            );
            return;
        }

        LoopContext loop = loopStack.get(loopStack.size() - 1);
        emitHeapFreesAboveScopeDepth(loop.heapScopeDepth());
        emit("JUMP ." + loop.breakLabel(), statement.line(),
                "break out of loop");
    }

    protected void compileContinueStmt(ContinueStmt statement) {
        if (loopStack.isEmpty()) {
            error(
                    "GRR-SYN-106",
                    "'continue' Outside of Loop",
                    "'continue' statement can only be used inside a while, "
                            + "do-while, or for loop.",
                    "No enclosing loop condition or step label exists at "
                            + "this line.",
                    "Remove 'continue;' or place it inside a loop body.",
                    statement.line(),
                    statement.column()
            );
            return;
        }

        LoopContext loop = loopStack.get(loopStack.size() - 1);
        emitHeapFreesAboveScopeDepth(loop.heapScopeDepth());
        emit("JUMP ." + loop.continueLabel(), statement.line(),
                "continue to next loop iteration");
    }
}
