package com.mongzera.grrstudio.lang.grrts;

import com.mongzera.grrstudio.lang.grrts.GrrTsAst.*;
import com.mongzera.grrstudio.lang.grrts.GrrTsModel.FlattenedStructLeaf;
import com.mongzera.grrstudio.lang.grrts.GrrTsModel.FunctionSignature;
import com.mongzera.grrstudio.lang.grrts.GrrTsModel.GrrTsOptions;
import com.mongzera.grrstudio.lang.grrts.GrrTsModel.HeapAllocationInfo;
import com.mongzera.grrstudio.lang.grrts.GrrTsModel.LocalSlotAllocation;
import com.mongzera.grrstudio.lang.grrts.GrrTsModel.LocalVariableSymbol;
import com.mongzera.grrstudio.lang.grrts.GrrTsModel.ParamInfo;
import com.mongzera.grrstudio.lang.grrts.GrrTsModel.ResolvedStructDef;
import com.mongzera.grrstudio.lang.grrts.GrrTsModel.TopLevelSymbol;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Lowers expressions, lvalues, addressing, struct literals, and calls to GRR
 * instructions.
 */
public class GrrTsExpressionCodeGen extends GrrTsMemoryLayout {

    protected record ResolvedLValue(
            int slotIndex,
            int baseSlot,
            int offset,
            String typeName,
            boolean isConst,
            String label
    ) {
    }

    private record MemberStep(String property, int line, int column) {
    }

    protected GrrTsExpressionCodeGen(GrrTsOptions options) {
        super(options);
    }

    protected void emitPushConstant(
            String typeName,
            Object value,
            int line,
            String comment
    ) {
        String primitive = GrrTsTypes.vmType(normalizePrimitive(typeName));

        if (primitive.equals("float")) {
            String formatted = value instanceof Number number
                    && number.doubleValue() == Math.rint(number.doubleValue())
                    ? ((long) number.doubleValue()) + ".0"
                    : String.valueOf(value);
            emit("PUSH_T float " + formatted, line, comment);
        } else if (options.alwaysPushTyped()) {
            emit("PUSH_T " + primitive + " " + value, line, comment);
        } else {
            emit("PUSH " + value, line, comment);
        }
    }

    protected void emitPushZero(
            String typeName,
            int line,
            String comment
    ) {
        if (typeName.equals("float") || typeName.equals("double")) {
            emitPushConstant("float", "0.0", line, comment);
        } else {
            emitPushConstant(typeName, 0, line, comment);
        }
    }

    protected void compileStructLiteralIntoTarget(
            StructLiteral literal,
            ResolvedStructDef struct,
            int baseSlot,
            String pathPrefix
    ) {
        Map<String, Expr> providedFields = new LinkedHashMap<>();

        for (StructFieldInit field : literal.fields()) {
            if (providedFields.containsKey(field.name())) {
                error(
                        "GRR-STR-315",
                        "Duplicate Field in Struct Literal",
                        "Duplicate field '" + field.name()
                                + "' in struct literal for '"
                                + struct.name + "'.",
                        "The field was specified more than once in the same "
                                + "'{ ... }' initializer.",
                        "Remove the duplicate entry.",
                        field.line(),
                        field.column()
                );
            }

            if (!struct.directFields.containsKey(field.name())) {
                String valid = String.join(
                        ", ", struct.directFields.keySet()
                );
                error(
                        "GRR-STR-316",
                        "Unknown Field '" + field.name() + "' on '"
                                + struct.name + "'",
                        "Field '" + field.name() + "' does not exist in "
                                + "struct '" + struct.name + "'.",
                        "Struct '" + struct.name + "' only defines fields: "
                                + valid + ".",
                        "Replace it with one of the declared fields ("
                                + valid + ").",
                        field.line(),
                        field.column()
                );
            }

            providedFields.put(field.name(), field.value());
        }

        for (Map.Entry<String, com.mongzera.grrstudio.lang.grrts.GrrTsModel.DirectStructField>
                entry : struct.directFields.entrySet()) {
            String fieldName = entry.getKey();
            var fieldInfo = entry.getValue();
            Expr fieldExpr = providedFields.get(fieldName);
            int fieldSlot = baseSlot + fieldInfo.slotOffset();
            String fullPath = pathPrefix + "." + fieldName;
            ResolvedStructDef nested = structs.get(fieldInfo.typeName());

            if (fieldExpr == null) {
                if (nested != null) {
                    for (FlattenedStructLeaf leaf : nested.leaves) {
                        emitPushZero(
                                leaf.primitiveType(),
                                literal.line(),
                                "default " + fullPath + "." + leaf.path()
                                        + " = 0"
                        );
                        emit(
                                "STORE_L "
                                        + (fieldSlot + leaf.slotOffset()),
                                literal.line(),
                                fullPath + "." + leaf.path()
                        );
                    }
                } else {
                    emitPushZero(
                            fieldInfo.typeName(),
                            literal.line(),
                            "default " + fullPath + " = 0"
                    );
                    emit(
                            "STORE_L " + fieldSlot,
                            literal.line(),
                            fullPath + " (base L" + baseSlot + " + offset "
                                    + fieldInfo.slotOffset() + ")"
                    );
                }
                continue;
            }

            if (nested != null) {
                if (fieldExpr instanceof StructLiteral nestedLiteral) {
                    compileStructLiteralIntoTarget(
                            nestedLiteral, nested, fieldSlot, fullPath
                    );
                } else {
                    String valueType = compileExpression(
                            fieldExpr, fieldInfo.typeName()
                    );
                    checkTypeCompatibility(
                            fieldInfo.typeName(),
                            valueType,
                            fieldExpr,
                            "Field '" + fullPath + "' expects struct '"
                                    + fieldInfo.typeName() + "', got '"
                                    + valueType + "'"
                    );

                    for (int offset = nested.totalSlots - 1;
                         offset >= 0; offset--) {
                        emit(
                                "STORE_L " + (fieldSlot + offset),
                                fieldExpr.line(),
                                fullPath
                        );
                    }
                }
            } else {
                String valueType = compileExpression(
                        fieldExpr, fieldInfo.typeName()
                );
                checkTypeCompatibility(
                        fieldInfo.typeName(),
                        valueType,
                        fieldExpr,
                        "Field '" + fullPath + "' of struct '" + struct.name
                                + "' expects '" + fieldInfo.typeName()
                                + "', got '" + valueType + "'"
                );
                validateLiteralBounds(fieldInfo.typeName(), fieldExpr);
                emit(
                        "STORE_L " + fieldSlot,
                        fieldExpr.line(),
                        fullPath + " : " + fieldInfo.typeName()
                );
            }
        }
    }

    protected ResolvedLValue resolveLValue(LValue target) {
        if (target instanceof Identifier identifier) {
            LocalVariableSymbol symbol = lookupVariable(identifier.name());

            if (symbol == null) {
                TopLevelSymbol top = topSymbol(identifier.name());

                if (top != null) {
                    checkPrivateAccess(top, identifier.name(), identifier);
                    return new ResolvedLValue(
                            top.slotInGlobal,
                            top.slotInGlobal,
                            0,
                            top.typeName,
                            top.isConst,
                            top.name
                    );
                }

                error(
                        "GRR-MEM-403",
                        "Undeclared Variable '" + identifier.name() + "'",
                        "Cannot find variable '" + identifier.name()
                                + "' in the current scope.",
                        "The identifier has not been declared with 'let' or "
                                + "'const' before line " + identifier.line()
                                + " (" + getCurrentScopeLabel() + ").",
                        "Declare it first (e.g. 'let " + identifier.name()
                                + " : int32 = 0;') or check for a typo.",
                        identifier.line(),
                        identifier.column()
                );
                return null;
            }

            return new ResolvedLValue(
                    symbol.baseSlot,
                    symbol.baseSlot,
                    0,
                    symbol.typeName,
                    symbol.isConst,
                    symbol.name
            );
        }

        List<MemberStep> chain = new ArrayList<>();
        Expr current = target;

        while (current instanceof MemberExpr member) {
            chain.add(0, new MemberStep(
                    member.property(), member.line(), member.column()
            ));
            current = member.object();
        }

        if (!(current instanceof Identifier rootIdentifier)) {
            MemberStep first = chain.isEmpty() ? null : chain.get(0);
            error(
                    "GRR-STR-317",
                    "Invalid Member Access Receiver",
                    "Member access must start from a struct variable or "
                            + "module namespace.",
                    "Attempted to access a field on a non-variable "
                            + "expression.",
                    "Assign the expression to a local struct variable first, "
                            + "then access its fields.",
                    target.line(),
                    target.column()
            );
            return null;
        }

        LocalVariableSymbol rootSymbol = lookupVariable(
                rootIdentifier.name()
        );
        int stepStart = 0;

        if (rootSymbol == null && !chain.isEmpty()) {
            String namespacedCandidate = rootIdentifier.name() + "."
                    + chain.get(0).property();
            LocalVariableSymbol namespaced = lookupVariable(
                    namespacedCandidate
            );

            if (namespaced != null) {
                rootSymbol = namespaced;
                stepStart = 1;
            } else {
                TopLevelSymbol top = topSymbol(namespacedCandidate);

                if (top != null) {
                    checkPrivateAccess(top, namespacedCandidate, target);
                    return new ResolvedLValue(
                            top.slotInGlobal,
                            top.slotInGlobal,
                            0,
                            top.typeName,
                            top.isConst,
                            namespacedCandidate
                    );
                }
            }
        }

        if (rootSymbol == null) {
            error(
                    "GRR-MEM-403",
                    "Undeclared Variable or Namespace '"
                            + rootIdentifier.name() + "'",
                    "Cannot resolve variable or module alias '"
                            + rootIdentifier.name() + "'.",
                    "It is neither a local variable in "
                            + getCurrentScopeLabel()
                            + " nor an imported namespace alias.",
                    "Declare it or import the module with an alias.",
                    rootIdentifier.line(),
                    rootIdentifier.column()
            );
            return null;
        }

        String currentType = rootSymbol.typeName;
        int accumulatedOffset = 0;
        String fullPath = rootSymbol.name;

        for (int i = stepStart; i < chain.size(); i++) {
            MemberStep step = chain.get(i);
            ResolvedStructDef struct = structs.get(currentType);

            if (struct == null) {
                error(
                        "GRR-STR-318",
                        "Property Access on Non-Struct '" + currentType + "'",
                        "Cannot access field '." + step.property() + "' on '"
                                + fullPath + "' of non-struct type '"
                                + currentType + "'.",
                        "The receiver is a primitive or array and does not "
                                + "have offset-addressed fields.",
                        "Remove the field access or change the variable to a "
                                + "struct type.",
                        step.line(),
                        step.column()
                );
                return null;
            }

            var field = struct.directFields.get(step.property());

            if (field == null) {
                String available = String.join(
                        ", ", struct.directFields.keySet()
                );
                error(
                        "GRR-STR-316",
                        "Unknown Struct Field '." + step.property() + "'",
                        "Field '" + step.property() + "' does not exist on "
                                + "struct '" + currentType + "'.",
                        "Struct '" + currentType + "' only defines fields: "
                                + available + ".",
                        "Use one of the defined fields: " + available + ".",
                        step.line(),
                        step.column()
                );
                return null;
            }

            accumulatedOffset += field.slotOffset();
            currentType = field.typeName();
            fullPath += "." + step.property();
        }

        return new ResolvedLValue(
                rootSymbol.baseSlot + accumulatedOffset,
                rootSymbol.baseSlot,
                accumulatedOffset,
                currentType,
                rootSymbol.isConst,
                fullPath
        );
    }

    private void checkPrivateAccess(
            TopLevelSymbol top,
            String name,
            Node node
    ) {
        if (!top.isExported && top.sourceFile != null
                && !top.sourceFile.equals(currentFile)) {
            errorAt(
                    currentFile,
                    getCurrentScopeLabel(),
                    "typecheck",
                    "GRR-VIS-602",
                    "Private Variable '" + name + "' Cannot Be Accessed",
                    "Variable '" + name + "' declared in '"
                            + top.sourceFile + "' is private and cannot be "
                            + "accessed from '" + currentFile + "'.",
                    "Variables in GRR-TS are private by default. Only "
                            + "variables declared with 'export' can be "
                            + "accessed outside their file.",
                    "Add 'export' to the declaration in '" + top.sourceFile
                            + "'.",
                    node.line(),
                    node.column()
            );
        }
    }

    protected LocalVariableSymbol resolveArraySymbol(Expr objectExpr) {
        String name = null;

        if (objectExpr instanceof Identifier identifier) {
            name = identifier.name();
        } else if (objectExpr instanceof MemberExpr member
                && member.object() instanceof Identifier identifier) {
            name = identifier.name() + "." + member.property();
        }

        if (name == null) return null;

        for (int i = scopes.size() - 1; i >= 0; i--) {
            LocalVariableSymbol symbol = scopes.get(i).get(name);

            if (symbol != null) return symbol;
        }

        TopLevelSymbol top = topSymbol(name);

        if (top != null && isArrayType(top.typeName)) {
            String lookupName = name;
            HeapAllocationInfo heap = heapAllocations.stream()
                    .filter(h -> h.variableName.equals(top.name)
                            || h.variableName.equals(lookupName))
                    .findFirst()
                    .orElse(null);

            LocalVariableSymbol symbol = new LocalVariableSymbol(
                    top.name,
                    top.typeName,
                    top.slotInGlobal,
                    1,
                    top.isConst,
                    false,
                    top.knownArrayLength != null
                            ? top.knownArrayLength
                            : (heap == null ? null : heap.staticLength),
                    top.arrayDimensions != null
                            ? top.arrayDimensions
                            : (heap == null ? null : heap.dimensions),
                    top.line
            );
            symbol.isGlobal = true;
            symbol.isHeapPointer = top.isHeapPointer;
            symbol.asmSymbolName = top.asmSymbolName;
            return symbol;
        }

        return lookupVariable(name);
    }

    protected void emitArrayAddress(
            LocalVariableSymbol symbol,
            List<Expr> indices,
            int line
    ) {
        int declaredCount = symbol.arrayDimensions != null
                && symbol.arrayDimensions.length > 0
                ? symbol.arrayDimensions.length
                : getArrayDimensionsCount(symbol.typeName);

        if (declaredCount > 0 && indices.size() != declaredCount) {
            if (indices.size() < declaredCount) {
                error(
                        "GRR-HEAP-508",
                        "Incomplete Multi-Dimensional Array Indexing",
                        "Array '" + symbol.name + "' has " + declaredCount
                                + " dimension(s), but was indexed with only "
                                + indices.size() + ".",
                        "GRRVM heap arrays are transformed to 1D and cannot "
                                + "return pointers to intermediate "
                                + "sub-arrays.",
                        "Provide all " + declaredCount + " indices.",
                        line,
                        indices.isEmpty()
                                ? 1
                                : indices.get(indices.size() - 1).column()
                );
            } else {
                error(
                        "GRR-HEAP-509",
                        "Too Many Array Indices",
                        "Array '" + symbol.name + "' has " + declaredCount
                                + " dimension(s), but was indexed with "
                                + indices.size() + " indices.",
                        "Cannot index past the element type '"
                                + getBaseElementType(symbol.typeName) + "'.",
                        "Remove extra indices.",
                        line,
                        indices.get(indices.size() - 1).column()
                );
            }
        }

        // Inner dimensions supply the Horner strides, either as compile-time
        // constants or as hidden dimension arguments bound to frame slots.
        boolean constantStrides = true;

        if (declaredCount == indices.size()) {
            for (int d = 1; d < indices.size(); d++) {
                if (arrayDimensionSize(symbol, d) != null) continue;

                if (arrayDimensionSlot(symbol, d) >= 0) {
                    constantStrides = false;
                    continue;
                }

                error(
                        "GRR-HEAP-512",
                        "Unknown Array Dimension Size",
                        "Cannot compute the Horner offset for '"
                                + symbol.name + "': the size of dimension "
                                + d + " is unknown.",
                        "GRRVM arrays are flat heap pointers without "
                                + "runtime shape metadata, and no shape was "
                                + "passed for this argument.",
                        "Declare every inner dimension in the array type, "
                                + "e.g. 'float[2][3]', or pass a shaped "
                                + "array variable instead of an expression.",
                        indices.get(d).line(),
                        indices.get(d).column()
                );

                emitPushZero("int32", line, "invalid array index");
                return;
            }
        } else {
            constantStrides = false;
        }

        boolean allLiterals = indices.stream()
                .allMatch(index -> index instanceof IntLiteral);

        if (allLiterals && constantStrides) {
            int offset = 0;

            for (int d = 0; d < indices.size(); d++) {
                long value = ((IntLiteral) indices.get(d)).value();
                Integer limit = symbol.arrayDimensions != null
                        && d < symbol.arrayDimensions.length
                        && symbol.arrayDimensions[d] > 0
                        ? symbol.arrayDimensions[d]
                        : null;

                if (value < 0) {
                    error(
                            "GRR-HEAP-505",
                            "Negative Array Index",
                            "Array index cannot be negative (got " + value
                                    + " on dimension " + d + ").",
                            "Heap array slots are 0-indexed from the base "
                                    + "reference returned by H_ALLOC.",
                            "Use a non-negative index >= 0.",
                            indices.get(d).line(),
                            indices.get(d).column()
                    );
                } else if (limit != null && value >= limit) {
                    error(
                            "GRR-HEAP-505",
                            "Heap Array Index Out of Bounds",
                            "Index " + value + " is out of bounds for "
                                    + "dimension " + d + " of array '"
                                    + symbol.name + "' (size " + limit + ").",
                            "Dimension " + d + " has " + limit
                                    + " slots (valid indices: 0 to "
                                    + (limit - 1) + ").",
                            "Use an index between 0 and " + (limit - 1) + ".",
                            indices.get(d).line(),
                            indices.get(d).column()
                    );
                }

                if (d == 0) {
                    offset = (int) value;
                } else {
                    Integer knownSize = arrayDimensionSize(symbol, d);
                    int dimensionSize = knownSize != null ? knownSize : 1;

                    offset = offset * dimensionSize + (int) value;
                }
            }

            loadArrayBase(symbol, line);

            if (offset > 0) {
                emit("PUSH " + offset, line, "linear offset +" + offset);
                emit("ADD", line, null);
            }
            return;
        }

        for (int d = 0; d < indices.size(); d++) {
            if (d == 0) {
                String indexType = compileExpression(
                        indices.get(0), "int32"
                );

                if (!isIntegerType(indexType)) {
                    error(
                            "GRR-HEAP-506",
                            "Non-Integer Array Index",
                            "Array index must be an integer, got '"
                                    + indexType + "'.",
                            "Pointer offset arithmetic requires an integer "
                                    + "offset.",
                            "Use an integer variable or cast with 'as "
                                    + "int32'.",
                            indices.get(0).line(),
                            indices.get(0).column()
                    );
                }
            } else {
                Integer knownSize = arrayDimensionSize(symbol, d);

                int slot = arrayDimensionSlot(symbol, d);

                if (knownSize != null) {
                    emit("PUSH " + knownSize, line,
                            "dim[" + d + "] width " + knownSize);
                } else if (slot >= 0) {
                    emit("LOAD_L " + slot, line,
                            "dim[" + d + "] width from hidden argument");
                } else {
                    emit("PUSH 1", line, "fallback dim width");
                }

                emit("MUL", line, null);

                String indexType = compileExpression(
                        indices.get(d), "int32"
                );

                if (!isIntegerType(indexType)) {
                    error(
                            "GRR-HEAP-506",
                            "Non-Integer Array Index",
                            "Array index must be an integer, got '"
                                    + indexType + "'.",
                            "Pointer offset arithmetic requires an integer "
                                    + "offset.",
                            "Use an integer variable or cast with 'as "
                                    + "int32'.",
                            indices.get(d).line(),
                            indices.get(d).column()
                    );
                }

                emit("ADD", line, null);
            }
        }

        loadArrayBase(symbol, line);
        emit("ADD", line, null);
    }

    /**
     * Size of one dimension, or {@code null} when the declared array type did
     * not record it.
     */
    private int arrayDimensionSlot(
            LocalVariableSymbol symbol,
            int dimension
    ) {
        if (symbol.arrayDimensionSlots == null
                || dimension < 0
                || dimension >= symbol.arrayDimensionSlots.length) {
            return -1;
        }

        return symbol.arrayDimensionSlots[dimension];
    }

    private Integer arrayDimensionSize(
            LocalVariableSymbol symbol,
            int dimension
    ) {
        if (symbol.arrayDimensions == null
                || dimension < 0
                || dimension >= symbol.arrayDimensions.length) {
            return null;
        }

        int size = symbol.arrayDimensions[dimension];
        return size > 0 ? size : null;
    }

    private void loadArrayBase(LocalVariableSymbol symbol, int line) {
        if (symbol.isGlobal && symbol.asmSymbolName != null) {
            if (symbol.isHeapPointer) {
                emit("LOAD " + symbol.asmSymbolName, line,
                        "load global heap ref " + symbol.name);
            } else {
                emit("PUSH_ADDR " + symbol.asmSymbolName, line,
                        "push global array addr " + symbol.name);
            }
        } else {
            emit("LOAD_L " + symbol.baseSlot, line,
                    "load array ref " + symbol.name);
        }
    }

    private void emitGlobalArrayBase(TopLevelSymbol top, int line) {
        if (top.isHeapPointer) {
            emit("LOAD " + top.asmSymbolName, line,
                    "load global heap ref " + top.asmSymbolName);
        } else {
            emit("PUSH_ADDR " + top.asmSymbolName, line,
                    "push global array addr " + top.asmSymbolName);
        }
    }

    protected void compileArrayElementAssign(
            IndexExpr target,
            String operator,
            Expr value,
            int line
    ) {
        UnpackedIndex unpacked = unpackIndexExpr(target);
        LocalVariableSymbol symbol = resolveArraySymbol(unpacked.rootExpr());

        if (symbol == null) {
            error(
                    "GRR-MEM-403",
                    "Undeclared Array Variable",
                    "Cannot resolve array variable in indexed assignment.",
                    "The indexed identifier has not been declared in this "
                            + "scope.",
                    "Declare the heap array first, e.g. 'let arr : int32[5];'.",
                    target.line(),
                    target.column()
            );
            return;
        }

        if (!isArrayType(symbol.typeName)) {
            error(
                    "GRR-HEAP-504",
                    "Indexing Non-Array Variable",
                    "Cannot index into non-array variable '" + symbol.name
                            + "' of type '" + symbol.typeName + "'.",
                    "The variable is stored directly in a local slot and is "
                            + "not a heap array reference.",
                    "Declare it as an array type to use '[index]'.",
                    target.line(),
                    target.column()
            );
            return;
        }

        String elementType = getBaseElementType(symbol.typeName);

        if (operator.equals("=")) {
            String valueType = compileExpression(value, elementType);
            checkTypeCompatibility(
                    elementType,
                    valueType,
                    value,
                    "Type mismatch: cannot store '" + valueType
                            + "' into '" + symbol.name
                            + "' of element type '" + elementType + "'"
            );
            validateLiteralBounds(elementType, value);
            emitArrayAddress(symbol, unpacked.indices(), line);
            emit("H_STORE", line, "store to " + symbol.name + "[]");
        } else {
            compileIndexExpr(target);
            String valueType = compileExpression(value, elementType);
            checkTypeCompatibility(
                    elementType,
                    valueType,
                    value,
                    "Type mismatch in '" + operator + "' on '"
                            + symbol.name + "[]'"
            );

            String mnemonic = switch (operator) {
                case "+=" -> "ADD";
                case "-=" -> "SUB";
                case "*=" -> "MUL";
                case "/=" -> "DIV";
                case "%=" -> "MOD";
                default -> "ADD";
            };
            emit(mnemonic, line, null);

            emitArrayAddress(symbol, unpacked.indices(), line);
            emit("H_STORE", line, null);
        }
    }

    protected String compileIndexExpr(IndexExpr expr) {
        UnpackedIndex unpacked = unpackIndexExpr(expr);
        LocalVariableSymbol symbol = resolveArraySymbol(unpacked.rootExpr());

        if (symbol == null) {
            error(
                    "GRR-MEM-403",
                    "Undeclared Array Variable",
                    "Cannot find the indexed array variable in the current "
                            + "scope.",
                    "The array identifier before '[...]' has not been "
                            + "declared.",
                    "Declare the array variable first.",
                    expr.line(),
                    expr.column()
            );
            emit("PUSH 0", expr.line(), null);
            return "int32";
        }

        if (!isArrayType(symbol.typeName)) {
            error(
                    "GRR-HEAP-504",
                    "Indexing Non-Array Variable",
                    "Cannot index into non-array variable '" + symbol.name
                            + "' of type '" + symbol.typeName + "'.",
                    "H_LOAD requires a heap reference allocated via H_ALLOC.",
                    "Change the variable to an array type or remove '[...]'.",
                    expr.line(),
                    expr.column()
            );
            emit("PUSH 0", expr.line(), null);
            return "int32";
        }

        String elementType = getBaseElementType(symbol.typeName);
        emitArrayAddress(symbol, unpacked.indices(), expr.line());
        emit("H_LOAD", expr.line(), "load " + symbol.name
                + "[] from heap");
        return elementType;
    }

    protected String compileNewArrayExpr(NewArrayExpr expr) {
        if (!GrrTsTypes.isPrimitiveTypeName(expr.elementType())
                && !expr.elementType().equals("boolean")) {
            error(
                    "GRR-HEAP-507",
                    "Invalid Heap Array Element Type '"
                            + expr.elementType() + "'",
                    "Heap arrays only support primitive GRR types, got '"
                            + expr.elementType() + "'.",
                    "H_ALLOC / H_SET_TYPE manage primitive slots on the GRRVM "
                            + "heap.",
                    "Use a primitive element type such as 'new int32[5]' or "
                            + "'new float[4]'.",
                    expr.line(),
                    expr.column()
            );
        }

        String sizeType = compileExpression(expr.size(), "int32");

        if (!isIntegerType(sizeType)) {
            error(
                    "GRR-HEAP-501",
                    "Non-Integer Heap Allocation Size",
                    "Heap array size in 'new " + expr.elementType()
                            + "[...]' must be an integer, got '" + sizeType
                            + "'.",
                    "H_ALLOC pops the integer slot count off the operand "
                            + "stack.",
                    "Pass an integer count inside '[...]'.",
                    expr.line(),
                    expr.column()
            );
        }

        emit("H_ALLOC", expr.line(), "allocate " + expr.elementType()
                + "[] on heap");

        if (options.emitHeapSetType()) {
            emit("DUP", expr.line(), null);
            emit("H_SET_TYPE " + GrrTsTypes.vmType(
                            normalizePrimitive(expr.elementType())),
                    expr.line(), null);
        }

        return expr.elementType() + "[]";
    }

    protected String compileExpression(
            Expr expr,
            String expectedTypeHint
    ) {
        if (expr instanceof IntLiteral literal) {
            String targetType = expectedTypeHint != null
                    && GrrTsTypes.isPrimitiveTypeName(expectedTypeHint)
                    && !expectedTypeHint.equals("float")
                    ? expectedTypeHint
                    : "int32";
            emitPushConstant(
                    targetType, literal.value(), literal.line(), null
            );
            return targetType;
        }

        if (expr instanceof FloatLiteral literal) {
            emitPushConstant("float", literal.raw(), literal.line(), null);
            return "float";
        }

        if (expr instanceof CharLiteral literal) {
            emitPushConstant(
                    "char",
                    literal.ascii(),
                    literal.line(),
                    "'" + literal.character() + "' (ASCII "
                            + literal.ascii() + ")"
            );
            return "char";
        }

        if (expr instanceof BoolLiteral literal) {
            emitPushConstant(
                    "boolean",
                    literal.value() ? 1 : 0,
                    literal.line(),
                    literal.value() ? "true" : "false"
            );
            return "boolean";
        }

        if (expr instanceof Identifier identifier) {
            LocalVariableSymbol symbol = lookupVariable(identifier.name());

            if (symbol != null) {
                ResolvedStructDef struct = !isArrayType(symbol.typeName)
                        ? structs.get(symbol.typeName)
                        : null;

                if (struct != null) {
                    for (FlattenedStructLeaf leaf : struct.leaves) {
                        emit(
                                "LOAD_L " + (symbol.baseSlot
                                        + leaf.slotOffset()),
                                identifier.line(),
                                "load " + symbol.name + "." + leaf.path()
                        );
                    }
                } else {
                    emit(
                            "LOAD_L " + symbol.baseSlot,
                            identifier.line(),
                            "load " + symbol.name
                    );
                }

                return symbol.typeName;
            }

            TopLevelSymbol top = topSymbol(identifier.name());

            if (top != null) {
                checkPrivateAccess(top, identifier.name(), identifier);

                if (isArrayType(top.typeName)) {
                    emitGlobalArrayBase(top, identifier.line());
                } else {
                    emit(
                            "LOAD " + top.asmSymbolName,
                            identifier.line(),
                            "load global " + top.asmSymbolName
                    );
                }

                return top.typeName;
            }

            error(
                    "GRR-MEM-403",
                    "Undeclared Variable '" + identifier.name() + "'",
                    "Identifier '" + identifier.name()
                            + "' is not declared in "
                            + getCurrentScopeLabel() + ".",
                    "No local variable or parameter with that name exists in "
                            + "the active scope chain.",
                    "Declare it before using it or check module imports.",
                    identifier.line(),
                    identifier.column()
            );
            emit("PUSH 0", identifier.line(),
                    "error fallback for " + identifier.name());
            return "int32";
        }

        if (expr instanceof MemberExpr member) {
            if (member.object() instanceof Identifier objectIdentifier) {
                String candidate = objectIdentifier.name() + "."
                        + member.property();
                TopLevelSymbol top = topSymbol(candidate);

                if (top != null) {
                    checkPrivateAccess(top, candidate, member);

                    if (isArrayType(top.typeName)) {
                        emitGlobalArrayBase(top, member.line());
                    } else {
                        emit(
                                "LOAD " + top.asmSymbolName,
                                member.line(),
                                "load global " + top.asmSymbolName
                        );
                    }

                    return top.typeName;
                }
            }

            ResolvedLValue resolved = resolveLValue(member);

            if (resolved == null) {
                emit("PUSH 0", member.line(), null);
                return "int32";
            }

            ResolvedStructDef struct = structs.get(resolved.typeName());

            if (struct != null) {
                for (FlattenedStructLeaf leaf : struct.leaves) {
                    emit(
                            "LOAD_L " + (resolved.slotIndex()
                                    + leaf.slotOffset()),
                            member.line(),
                            "load " + resolved.label() + "." + leaf.path()
                    );
                }
            } else {
                emit(
                        "LOAD_L " + resolved.slotIndex(),
                        member.line(),
                        "load " + resolved.label()
                );
            }

            return resolved.typeName();
        }

        if (expr instanceof IndexExpr index) {
            return compileIndexExpr(index);
        }

        if (expr instanceof NewArrayExpr newArray) {
            return compileNewArrayExpr(newArray);
        }

        if (expr instanceof ArrayLiteral literal) {
            return compileArrayLiteral(literal, expectedTypeHint);
        }

        if (expr instanceof StructLiteral literal) {
            return compileStructLiteralValue(literal, expectedTypeHint);
        }

        if (expr instanceof CastExpr cast) {
            return compileCastExpr(cast);
        }

        if (expr instanceof UnaryExpr unary) {
            return compileUnaryExpr(unary, expectedTypeHint);
        }

        if (expr instanceof UpdateExpr update) {
            return compileUpdateExpr(update);
        }

        if (expr instanceof BinaryExpr binary) {
            return compileBinaryExpr(binary, expectedTypeHint);
        }

        if (expr instanceof CallExpr call) {
            return compileCallExpr(call, expectedTypeHint);
        }

        return "void";
    }

    private String compileArrayLiteral(
            ArrayLiteral literal,
            String expectedTypeHint
    ) {
        String targetType = expectedTypeHint != null
                && isArrayType(expectedTypeHint)
                ? expectedTypeHint
                : "int32[]";
        String baseElementType = getBaseElementType(targetType);
        List<Integer> dimensions = inferArrayDimensions(literal);
        int totalSlots = Math.max(1, dimensions.stream()
                .reduce(1, (a, b) -> a * b));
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
                baseElementType + dimensions.stream()
                        .map(d -> "[" + d + "]")
                        .reduce("", String::concat),
                false,
                false,
                literal.line()
        );
        allocation.isHeapRef = true;
        allocation.heapLength = totalSlots;
        localAllocations.add(allocation);

        emit("PUSH " + totalSlots, literal.line(),
                "nslots for inline array literal");
        emit("H_ALLOC", literal.line(),
                "allocate anonymous heap array");

        if (options.emitHeapSetType()) {
            emit("DUP", literal.line(), null);
            emit("H_SET_TYPE " + GrrTsTypes.vmType(
                            normalizePrimitive(baseElementType)),
                    literal.line(), null);
        }

        emit("STORE_L " + tempSlot, literal.line(),
                "store anonymous heap ref -> L" + tempSlot);

        for (GrrTsTypeSystem.FlatItem item : flattenArrayLiteral(
                literal, dimensions, List.of())) {
            String elementType = compileExpression(
                    item.expr(), baseElementType
            );
            checkTypeCompatibility(
                    baseElementType,
                    elementType,
                    item.expr(),
                    "Element of inline array literal expects '"
                            + baseElementType + "', got '" + elementType
                            + "'"
            );
            validateLiteralBounds(baseElementType, item.expr());
            emit("LOAD_L " + tempSlot, item.expr().line(), null);

            if (item.flatIndex() > 0) {
                emit("PUSH " + item.flatIndex(), item.expr().line(), null);
                emit("ADD", item.expr().line(), null);
            }

            emit("H_STORE", item.expr().line(), null);
        }

        emit("LOAD_L " + tempSlot, literal.line(),
                "load anonymous heap ref");
        return baseElementType + "[]".repeat(dimensions.size());
    }

    private String compileStructLiteralValue(
            StructLiteral literal,
            String expectedTypeHint
    ) {
        if (expectedTypeHint == null
                || !structs.containsKey(expectedTypeHint)) {
            error(
                    "GRR-STR-319",
                    "Unresolved Struct Literal Type",
                    "Struct literal '{ ... }' requires an explicit struct "
                            + "target type.",
                    "The compiler needs the target struct declaration to "
                            + "resolve field slot offsets.",
                    "Use the struct literal in a typed variable declaration.",
                    literal.line(),
                    literal.column()
            );
            return "int32";
        }

        ResolvedStructDef struct = structs.get(expectedTypeHint);
        Map<String, Expr> fields = new LinkedHashMap<>();

        for (StructFieldInit field : literal.fields()) {
            fields.put(field.name(), field.value());
        }

        for (Map.Entry<String, com.mongzera.grrstudio.lang.grrts.GrrTsModel.DirectStructField>
                entry : struct.directFields.entrySet()) {
            Expr value = fields.get(entry.getKey());

            if (value != null) {
                String valueType = compileExpression(
                        value, entry.getValue().typeName()
                );
                checkTypeCompatibility(
                        entry.getValue().typeName(),
                        valueType,
                        value,
                        "Field '" + entry.getKey() + "' of '" + struct.name
                                + "' expects '" + entry.getValue().typeName()
                                + "', got '" + valueType + "'"
                );
            } else {
                int slots = getTypeSlotCount(entry.getValue().typeName());

                for (int i = 0; i < slots; i++) {
                    emitPushZero(
                            entry.getValue().typeName(),
                            literal.line(),
                            "default " + struct.name + "."
                                    + entry.getKey()
                    );
                }
            }
        }

        return expectedTypeHint;
    }

    private String compileCastExpr(CastExpr cast) {
        String sourceType = compileExpression(cast.expression(), null);

        if (!isValidType(cast.targetType())
                || structs.containsKey(cast.targetType())) {
            error(
                    "GRR-TYP-307",
                    "Invalid Type Cast 'as " + cast.targetType() + "'",
                    "Cannot cast to '" + cast.targetType()
                            + "' (target must be a primitive GRR datatype).",
                    "'" + cast.targetType() + "' is not a primitive scalar "
                            + "type.",
                    "Cast to a primitive type such as 'as int32', 'as "
                            + "uint8', or 'as float'.",
                    cast.line(),
                    cast.column()
            );
            return sourceType;
        }

        if (structs.containsKey(sourceType)) {
            error(
                    "GRR-TYP-307",
                    "Cannot Cast Struct to Primitive",
                    "Cannot cast struct '" + sourceType + "' to primitive '"
                            + cast.targetType() + "'.",
                    "Structs span multiple local slots and cannot be cast as "
                            + "a single value.",
                    "Access a specific primitive field instead.",
                    cast.line(),
                    cast.column()
            );
        }

        return cast.targetType();
    }

    protected String compileUnaryExpr(
            UnaryExpr expr,
            String expectedTypeHint
    ) {
        String operandType = compileExpression(
                expr.operand(), expectedTypeHint
        );

        if (structs.containsKey(operandType)
                || isArrayType(operandType)) {
            error(
                    "GRR-TYP-304",
                    "Invalid Unary Operator '" + expr.operator() + "'",
                    "Unary operator '" + expr.operator()
                            + "' cannot be applied to '" + operandType
                            + "'.",
                    "Unary stack instructions require a single primitive "
                            + "operand.",
                    "Apply the operator to a primitive variable, struct "
                            + "field, or array element.",
                    expr.line(),
                    expr.column()
            );
            return operandType;
        }

        switch (expr.operator()) {
            case "+":
                return operandType;
            case "-":
                emitPushZero(operandType, expr.line(), null);
                emit("SWAP", expr.line(), null);
                emit("SUB", expr.line(), "unary negate");
                return operandType;
            case "~":
                if (operandType.equals("float")) {
                    error(
                            "GRR-TYP-305",
                            "Bitwise NOT '~' on Float",
                            "Bitwise NOT '~' cannot be applied to a 'float' "
                                    + "operand.",
                            "GRRVM's NOT instruction performs bitwise "
                                    + "inversion on integer words only.",
                            "Use an integer type for bitwise operations.",
                            expr.line(),
                            expr.column()
                    );
                }
                emit("NOT", expr.line(), "bitwise NOT (~)");
                return operandType;
            case "!":
                emitPushZero(operandType, expr.line(), null);
                emit("CMPEQ", expr.line(), "logical NOT (!)");
                return "boolean";
            default:
                return operandType;
        }
    }

    protected String compileUpdateExpr(UpdateExpr expr) {
        if (expr.target() instanceof IndexExpr target) {
            UnpackedIndex unpacked = unpackIndexExpr(target);
            LocalVariableSymbol symbol = resolveArraySymbol(
                    unpacked.rootExpr()
            );

            if (symbol == null) {
                emit("PUSH 0", expr.line(), null);
                return "int32";
            }

            String elementType = getBaseElementType(symbol.typeName);
            emitArrayAddress(symbol, unpacked.indices(), expr.line());
            emit("H_LOAD", expr.line(), null);

            String mnemonic = expr.operator().equals("++") ? "INC" : "DEC";

            if (expr.prefix()) {
                emit(mnemonic + " 1", expr.line(), null);
                emit("DUP", expr.line(), null);
            } else {
                emit("DUP", expr.line(), null);
                emit(mnemonic + " 1", expr.line(), null);
            }

            emitArrayAddress(symbol, unpacked.indices(), expr.line());
            emit("H_STORE", expr.line(), null);
            return elementType;
        }

        ResolvedLValue resolved = resolveLValue(expr.target());

        if (resolved == null) {
            emit("PUSH 0", expr.line(), null);
            return "int32";
        }

        if (resolved.isConst()) {
            error(
                    "GRR-MEM-404",
                    "Cannot Mutate Constant '" + resolved.label() + "'",
                    "Cannot apply '" + expr.operator() + "' to constant '"
                            + resolved.label() + "'.",
                    "The variable was declared with 'const' and cannot be "
                            + "incremented or decremented.",
                    "Declare it with 'let' instead of 'const'.",
                    expr.line(),
                    expr.column()
            );
        }

        if (structs.containsKey(resolved.typeName())
                || isArrayType(resolved.typeName())) {
            error(
                    "GRR-TYP-304",
                    "Invalid '" + expr.operator() + "' on '"
                            + resolved.typeName() + "'",
                    "Cannot apply '" + expr.operator()
                            + "' to non-primitive type '"
                            + resolved.typeName() + "'.",
                    "INC / DEC instructions operate on scalar numeric "
                            + "values.",
                    "Target a specific numeric field or element instead.",
                    expr.line(),
                    expr.column()
            );
        }

        String mnemonic = expr.operator().equals("++") ? "INC" : "DEC";
        TopLevelSymbol top = topSymbol(resolved.label());

        if (top != null) {
            String symbol = top.asmSymbolName;

            if (expr.prefix()) {
                emit("LOAD " + symbol, expr.line(), "load " + symbol);
                emit(mnemonic + " 1", expr.line(),
                        expr.operator() + symbol);
                emit("DUP", expr.line(), null);
                emit("STORE " + symbol, expr.line(), "update " + symbol);
            } else {
                emit("LOAD " + symbol, expr.line(), "load " + symbol);
                emit("DUP", expr.line(), null);
                emit(mnemonic + " 1", expr.line(),
                        symbol + expr.operator());
                emit("STORE " + symbol, expr.line(), "update " + symbol);
            }

            return resolved.typeName();
        }

        if (expr.prefix()) {
            emit("LOAD_L " + resolved.slotIndex(), expr.line(),
                    "load " + resolved.label());
            emit(mnemonic + " 1", expr.line(),
                    expr.operator() + resolved.label());
            emit("DUP", expr.line(), null);
            emit("STORE_L " + resolved.slotIndex(), expr.line(),
                    "update " + resolved.label());
        } else {
            emit("LOAD_L " + resolved.slotIndex(), expr.line(),
                    "load " + resolved.label());
            emit("DUP", expr.line(), null);
            emit(mnemonic + " 1", expr.line(),
                    resolved.label() + expr.operator());
            emit("STORE_L " + resolved.slotIndex(), expr.line(),
                    "update " + resolved.label());
        }

        return resolved.typeName();
    }

    protected String compileBinaryExpr(
            BinaryExpr expr,
            String expectedTypeHint
    ) {
        String leftType = compileExpression(expr.left(), expectedTypeHint);
        String rightType = compileExpression(expr.right(), leftType);

        if (structs.containsKey(leftType)
                || structs.containsKey(rightType)
                || isArrayType(leftType)
                || isArrayType(rightType)) {
            error(
                    "GRR-TYP-304",
                    "Invalid Binary Operator '" + expr.operator() + "'",
                    "Binary operator '" + expr.operator()
                            + "' cannot be applied to '" + leftType
                            + "' and '" + rightType + "'.",
                    "GRRVM binary opcodes operate on primitive values on top "
                            + "of the stack, not whole structs or heap array "
                            + "references.",
                    "Access a primitive struct field or array element on "
                            + "both sides of the operator.",
                    expr.line(),
                    expr.column()
            );
            return leftType;
        }

        checkBinaryOperandTypes(
                expr.operator(), leftType, rightType, expr
        );

        String mnemonic = switch (expr.operator()) {
            case "+" -> "ADD";
            case "-" -> "SUB";
            case "*" -> "MUL";
            case "/" -> "DIV";
            case "%" -> "MOD";
            case "==" -> "CMPEQ";
            case "!=" -> "CMPNEQ";
            case "<" -> "CMPLT";
            case "<=" -> "CMPLTE";
            case ">" -> "CMPGT";
            case ">=" -> "CMPGTE";
            case "&" -> "AND";
            case "|" -> "OR";
            case "^" -> "XOR";
            case "<<" -> "LSHIFT";
            case ">>" -> "RSHIFT";
            case "&&" -> "AND";
            case "||" -> "OR";
            default -> null;
        };

        if (mnemonic != null) {
            emit(mnemonic, expr.line(), null);
        }

        if (List.of("==", "!=", "<", "<=", ">", ">=", "&&", "||")
                .contains(expr.operator())) {
            return "boolean";
        }

        return leftType.equals("float") || rightType.equals("float")
                ? "float"
                : leftType;
    }

    protected String compileCallExpr(
            CallExpr expr,
            String expectedTypeHint
    ) {
        if ((expr.callee().equals("free")
                || expr.callee().equals("h_free"))
                && expr.args().size() == 1) {
            String argType = compileExpression(expr.args().get(0), null);

            if (!isArrayType(argType)) {
                error(
                        "GRR-HEAP-509",
                        "Invalid Argument to free()",
                        "'" + expr.callee() + "()' expects a heap array "
                                + "reference (T[]), got '" + argType + "'.",
                        "H_FREE pops a heap reference integer off the stack "
                                + "and frees its heap slots.",
                        "Pass an array variable allocated on the heap.",
                        expr.line(),
                        expr.column()
                );
            }

            emit("H_FREE", expr.line(),
                    "deallocate heap array reference");
            return "void";
        }

        if (expr.callee().equals("dup") && expr.args().size() == 1) {
            String type = compileExpression(expr.args().get(0), null);
            emit("DUP", expr.line(), null);
            return type;
        }

        if (expr.callee().equals("swap") && expr.args().isEmpty()) {
            emit("SWAP", expr.line(), null);
            return "void";
        }

        if (expr.callee().equals("rot") && expr.args().isEmpty()) {
            emit("ROT", expr.line(), null);
            return "void";
        }

        FunctionSignature function = functions.get(expr.callee());

        if (function == null) {
            String available = String.join(
                    ", ", functions.keySet().stream().limit(6).toList()
            );
            error(
                    "GRR-FN-327",
                    "Undeclared Subroutine '" + expr.callee() + "()'",
                    "Call to undeclared function '" + expr.callee() + "'.",
                    "No function with that name is declared in this file or "
                            + "imported modules.",
                    available.isEmpty()
                            ? "Declare the function or import the file that "
                            + "defines it."
                            : "Check the name or import its module. "
                            + "Available functions: " + available + ".",
                    expr.line(),
                    expr.column()
            );
            return "int32";
        }

        if (!function.isExported && function.sourceFile != null
                && !function.sourceFile.equals(currentFile)) {
            String pureName = function.name.contains(".")
                    ? function.name.substring(
                    function.name.lastIndexOf('.') + 1)
                    : function.name;
            errorAt(
                    currentFile,
                    getCurrentScopeLabel(),
                    "typecheck",
                    "GRR-VIS-601",
                    "Private Function '" + expr.callee()
                            + "()' Is Not Accessible",
                    "Function '" + expr.callee() + "()' declared in '"
                            + function.sourceFile + "' is private and cannot "
                            + "be called from '" + currentFile + "'.",
                    "Functions in GRR-TS are private by default. Only "
                            + "functions declared with 'export' can be called "
                            + "outside their file.",
                    "Add 'export' to the declaration in '"
                            + function.sourceFile + "'.",
                    expr.line(),
                    expr.column()
            );
        }

        if (expr.args().size() != function.params.size()) {
            String signature = function.params.stream()
                    .map(p -> p.name() + ": " + p.typeName())
                    .reduce((a, b) -> a + ", " + b)
                    .orElse("");

            error(
                    "GRR-FN-328",
                    "Function Argument Count Mismatch",
                    "Function '" + function.name + "(" + signature
                            + ")' expects " + function.params.size()
                            + " argument(s), but got " + expr.args().size()
                            + ".",
                    "The subroutine pops its parameters into local slots on "
                            + "entry; passing the wrong count corrupts the "
                            + "operand stack.",
                    "Pass exactly " + function.params.size()
                            + " argument(s).",
                    expr.line(),
                    expr.column()
            );
        }

        int count = Math.min(expr.args().size(), function.params.size());

        if (function.isNative) {
            String nativeSymbol = function.nativeSymbol != null
                    ? function.nativeSymbol
                    : function.asmSubroutineName;

            for (int i = 0; i < count; i++) {
                var param = function.params.get(i);
                Expr argument = expr.args().get(i);

                if (argument instanceof IntLiteral literal) {
                    if (param.typeName().equals("float")
                            || param.typeName().equals("double")) {
                        emit(
                                "PUSH_T " + GrrTsTypes.vmType(
                                        param.typeName()) + " "
                                        + literal.value() + ".0",
                                argument.line(),
                                "arg " + param.name()
                        );
                    } else {
                        validateLiteralBounds(
                                param.typeName(), argument
                        );
                        emit(
                                "PUSH_T " + GrrTsTypes.vmType(
                                        param.typeName()) + " "
                                        + literal.value(),
                                argument.line(),
                                "arg " + param.name()
                        );
                    }
                } else if (argument instanceof FloatLiteral literal) {
                    String targetType = "float";
                    String formatted = literal.value()
                            == Math.rint(literal.value())
                            ? (long) literal.value() + ".0"
                            : literal.raw();
                    emit(
                            "PUSH_T " + targetType + " " + formatted,
                            argument.line(),
                            "arg " + param.name()
                    );
                } else if (argument instanceof BoolLiteral literal) {
                    emit(
                            "PUSH_T uint8 " + (literal.value() ? 1 : 0),
                            argument.line(),
                            "arg " + param.name()
                    );
                } else if (argument instanceof CharLiteral literal) {
                    emit(
                            "PUSH_T uint8 " + literal.ascii(),
                            argument.line(),
                            "arg " + param.name()
                    );
                } else {
                    String argType = compileExpression(
                            argument, param.typeName()
                    );
                    checkTypeCompatibility(
                            param.typeName(),
                            argType,
                            argument,
                            "Argument " + (i + 1) + " ('" + param.name()
                                    + "') of native function '"
                                    + function.name + "' expects type '"
                                    + param.typeName() + "', got '"
                                    + argType + "'"
                    );
                }
            }

            emit("INVOKE_NATIVE " + nativeSymbol, expr.line(),
                    "invoke native host function " + nativeSymbol);

            return !function.hasExplicitReturnType
                    && expectedTypeHint != null
                    && !expectedTypeHint.equals("void")
                    ? expectedTypeHint
                    : function.returnType;
        }

        for (int i = 0; i < count; i++) {
            var param = function.params.get(i);
            Expr argument = expr.args().get(i);
            String argType = compileExpression(
                    argument, param.typeName()
            );
            checkTypeCompatibility(
                    param.typeName(),
                    argType,
                    argument,
                    "Argument " + (i + 1) + " ('" + param.name()
                            + "') of '" + function.name + "' expects type '"
                            + param.typeName() + "', got '" + argType
                            + "'."
            );
            validateLiteralBounds(param.typeName(), argument);
        }

        // Unsized inner dimensions are passed after the declared arguments, in
        // the order the callee binds them (dimension ascending, parameter
        // order).
        for (int i = 0; i < count; i++) {
            ParamInfo param = function.params.get(i);

            if (param.hiddenDimensionCount() == 0) continue;

            emitHiddenDimensionArguments(expr.args().get(i), param);
        }

        emit("CALL " + function.asmSubroutineName, expr.line(),
                "invoke subroutine ::" + function.asmSubroutineName);
        return function.returnType;
    }

    /**
     * Pushes the runtime size of every unsized dimension of an array
     * argument. The callee stores them in hidden frame slots and uses them as
     * Horner strides.
     */
    private void emitHiddenDimensionArguments(
            Expr argument,
            ParamInfo param
    ) {
        LocalVariableSymbol symbol = null;
        int[] literalDimensions = null;

        if (argument instanceof Identifier identifier) {
            symbol = resolveArraySymbol(identifier);
        } else if (argument instanceof ArrayLiteral literal) {
            literalDimensions = inferArrayDimensions(literal).stream()
                    .mapToInt(Integer::intValue)
                    .toArray();
        }

        if (symbol == null && literalDimensions == null) {
            error(
                    "GRR-HEAP-514",
                    "Array Argument Has No Known Shape",
                    "Cannot pass an unsized array argument to '"
                            + param.name() + "' because its dimensions are "
                            + "not known at the call site.",
                    "The callee needs the inner dimension sizes to compute "
                            + "Horner offsets, and this expression is not a "
                            + "shaped array variable or literal.",
                    "Pass a variable declared with a literal shape (for "
                            + "example 'let g: float[][] = [[...]]') or an "
                            + "array literal.",
                    argument.line(),
                    argument.column()
            );

            for (int i = 0; i < param.hiddenDimensionCount(); i++) {
                emitPushZero("int32", argument.line(), null);
            }

            return;
        }

        for (int dimension : param.hiddenDimensions()) {
            Integer size = symbol == null
                    ? null
                    : arrayDimensionSize(symbol, dimension);
            int slot = symbol == null
                    ? -1
                    : arrayDimensionSlot(symbol, dimension);

            if (size == null && slot < 0 && literalDimensions != null
                    && dimension < literalDimensions.length
                    && literalDimensions[dimension] > 0) {
                size = literalDimensions[dimension];
            }

            if (size != null) {
                emit("PUSH " + size, argument.line(),
                        "pass dimension " + dimension + " size " + size);
            } else if (slot >= 0) {
                emit("LOAD_L " + slot, argument.line(),
                        "pass dimension " + dimension
                                + " size from hidden argument");
            } else {
                error(
                        "GRR-HEAP-512",
                        "Unknown Array Dimension Size",
                        "Cannot pass dimension " + dimension + " of '"
                                + param.name() + "': its size is unknown at "
                                + "the call site.",
                        "The callee uses that size as a Horner stride, but "
                                + "the argument's declared type does not "
                                + "record it.",
                        "Declare the argument with a literal initializer or "
                                + "with inner dimension sizes.",
                        argument.line(),
                        argument.column()
                );
                emitPushZero("int32", argument.line(), null);
            }
        }
    }
}
