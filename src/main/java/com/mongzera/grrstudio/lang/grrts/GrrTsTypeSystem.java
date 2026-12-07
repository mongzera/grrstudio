package com.mongzera.grrstudio.lang.grrts;

import com.mongzera.grrstudio.lang.grrts.GrrTsAst.*;
import com.mongzera.grrstudio.lang.grrts.GrrTsModel.DirectStructField;
import com.mongzera.grrstudio.lang.grrts.GrrTsModel.FlattenedStructLeaf;
import com.mongzera.grrstudio.lang.grrts.GrrTsModel.FunctionSignature;
import com.mongzera.grrstudio.lang.grrts.GrrTsModel.GrrTsOptions;
import com.mongzera.grrstudio.lang.grrts.GrrTsModel.ParamInfo;
import com.mongzera.grrstudio.lang.grrts.GrrTsModel.ResolvedStructDef;
import com.mongzera.grrstudio.lang.grrts.GrrTsTypes.TypeInfo;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Struct resolution, function signatures, and expression type validation.
 */
public class GrrTsTypeSystem extends GrrTsState {

    protected record FlatItem(Expr expr, int flatIndex, List<Integer> indices) {
    }

    private static final Pattern ARRAY_SUFFIX = Pattern.compile("(\\[\\])+$");

    protected GrrTsTypeSystem(GrrTsOptions options) {
        super(options);
    }

    protected boolean isArrayType(String typeName) {
        return typeName.endsWith("[]");
    }

    protected String getElementType(String typeName) {
        return isArrayType(typeName)
                ? typeName.substring(0, typeName.length() - 2)
                : typeName;
    }

    protected String getBaseElementType(String typeName) {
        return ARRAY_SUFFIX.matcher(typeName).replaceFirst("");
    }

    /**
     * Dimensions whose sizes must be passed as hidden arguments because the
     * parameter's type does not record them (dimesion 0 has no stride and is
     * never passed). Fully sized types return an empty array.
     */
    protected int[] hiddenArrayDimensions(FunctionParam param) {
        int brackets = getArrayDimensionsCount(param.typeName());

        if (brackets <= 1) {
            return new int[0];
        }

        List<Integer> hidden = new ArrayList<>();
        List<Expr> declared = param.arrayDimensions();

        if (declared == null || declared.isEmpty()
                || declared.size() != brackets) {
            for (int d = 1; d < brackets; d++) {
                hidden.add(d);
            }
        } else {
            for (int d = 1; d < brackets; d++) {
                if (!(declared.get(d) instanceof IntLiteral)) {
                    hidden.add(d);
                }
            }
        }

        int[] result = new int[hidden.size()];

        for (int i = 0; i < result.length; i++) {
            result[i] = hidden.get(i);
        }

        return result;
    }

    protected int getArrayDimensionsCount(String typeName) {
        Matcher matcher = Pattern.compile("\\[\\]").matcher(typeName);
        int count = 0;

        while (matcher.find()) {
            count++;
        }

        return count;
    }

    protected boolean isValidType(String typeName) {
        if (isArrayType(typeName)) {
            String element = getBaseElementType(typeName);
            return GrrTsTypes.isPrimitiveTypeName(element)
                    || element.equals("boolean");
        }

        if (typeName.equals("boolean")) return true;
        return GrrTsTypes.isPrimitiveTypeName(typeName)
                || structs.containsKey(typeName);
    }

    protected List<Integer> inferArrayDimensions(ArrayLiteral node) {
        List<Integer> dimensions = new ArrayList<>();
        dimensions.add(node.elements().size());

        Expr current = node.elements().isEmpty()
                ? null
                : node.elements().get(0);

        while (current instanceof ArrayLiteral literal
                && !literal.elements().isEmpty()) {
            dimensions.add(literal.elements().size());
            current = literal.elements().get(0);
        }

        return dimensions;
    }

    protected List<FlatItem> flattenArrayLiteral(
            ArrayLiteral node,
            List<Integer> dimensions,
            List<Integer> currentIndices
    ) {
        int currentDimIndex = currentIndices.size();
        List<FlatItem> results = new ArrayList<>();

        if (dimensions.isEmpty()
                || currentDimIndex >= dimensions.size() - 1) {
            for (int i = 0; i < node.elements().size(); i++) {
                List<Integer> leafIndices = new ArrayList<>(currentIndices);
                leafIndices.add(i);
                results.add(new FlatItem(
                        node.elements().get(i),
                        flatIndex(leafIndices, dimensions),
                        leafIndices
                ));
            }
            return results;
        }

        for (int i = 0; i < node.elements().size(); i++) {
            Expr child = node.elements().get(i);

            if (child instanceof ArrayLiteral literal) {
                List<Integer> indices = new ArrayList<>(currentIndices);
                indices.add(i);
                results.addAll(flattenArrayLiteral(
                        literal, dimensions, indices
                ));
            } else {
                List<Integer> leafIndices = new ArrayList<>(currentIndices);
                leafIndices.add(i);
                results.add(new FlatItem(
                        child,
                        flatIndex(leafIndices, dimensions),
                        leafIndices
                ));
            }
        }

        return results;
    }

    private int flatIndex(List<Integer> indices, List<Integer> dimensions) {
        int flat = 0;

        for (int d = 0; d < indices.size(); d++) {
            int size = d < dimensions.size() ? dimensions.get(d) : 1;
            flat = d == 0 ? indices.get(d) : flat * size + indices.get(d);
        }

        return flat;
    }

    protected String formatGlobalArrayInitializer(
            Expr initializer,
            String baseElementType,
            List<Integer> dimensions,
            int totalSlots
    ) {
        int slots = Math.max(1, totalSlots);

        if (initializer == null) {
            return String.join(", ", java.util.Collections.nCopies(slots, "0"));
        }

        if (initializer instanceof StringLiteral literal) {
            return "\"" + literal.value() + "\", 0";
        }

        if (initializer instanceof ArrayLiteral literal) {
            List<String> items = new ArrayList<>();

            for (FlatItem item : flattenArrayLiteral(
                    literal, dimensions, List.of())) {
                Expr expr = item.expr();

                if (expr instanceof IntLiteral value) {
                    items.add(Long.toString(value.value()));
                } else if (expr instanceof FloatLiteral value) {
                    items.add(value.raw());
                } else if (expr instanceof CharLiteral value) {
                    items.add(Integer.toString(value.ascii()));
                } else if (expr instanceof BoolLiteral value) {
                    items.add(value.value() ? "1" : "0");
                } else if (expr instanceof StringLiteral value) {
                    items.add("\"" + value.value() + "\", 0");
                } else if (expr instanceof UnaryExpr unary
                        && (unary.operator().equals("-")
                        || unary.operator().equals("+"))
                        && unary.operand() instanceof IntLiteral value) {
                    items.add((unary.operator().equals("-") ? "-" : "")
                            + value.value());
                } else if (expr instanceof UnaryExpr unary
                        && (unary.operator().equals("-")
                        || unary.operator().equals("+"))
                        && unary.operand() instanceof FloatLiteral value) {
                    items.add((unary.operator().equals("-") ? "-" : "")
                            + value.raw());
                } else {
                    items.add("0");
                }
            }

            while (items.size() < slots) {
                items.add("0");
            }

            return String.join(", ", items);
        }

        return "0";
    }

    protected record UnpackedIndex(Expr rootExpr, List<Expr> indices) {
    }

    protected UnpackedIndex unpackIndexExpr(Expr expr) {
        List<Expr> indices = new ArrayList<>();
        Expr current = expr;

        while (current instanceof IndexExpr index) {
            indices.add(0, index.index());
            current = index.object();
        }

        return new UnpackedIndex(current, indices);
    }

    protected String normalizePrimitive(String typeName) {
        if (isArrayType(typeName)) return "int32";
        if (typeName.equals("boolean")) return "uint8";
        if (GrrTsTypes.isPrimitiveTypeName(typeName)) return typeName;
        return "int32";
    }

    protected int getTypeSlotCount(String typeName) {
        if (typeName.equals("void")) return 0;
        if (isArrayType(typeName)) return 1;
        if (typeName.equals("boolean")
                || GrrTsTypes.isPrimitiveTypeName(typeName)) {
            return 1;
        }

        ResolvedStructDef struct = structs.get(typeName);
        return struct == null ? 1 : struct.totalSlots;
    }

    protected void resolveStructs(List<StructDecl> declarations) {
        Map<String, StructDecl> declarationMap = new LinkedHashMap<>();

        for (StructDecl declaration : declarations) {
            if (GrrTsTypes.isPrimitiveTypeName(declaration.name())
                    || declaration.name().equals("void")
                    || declaration.name().equals("boolean")) {
                error(
                        "GRR-STR-310",
                        "Reserved Struct Name",
                        "Struct name '" + declaration.name() + "' conflicts "
                                + "with a built-in GRRVM primitive type.",
                        "'" + declaration.name() + "' is a reserved primitive "
                                + "datatype keyword in GRRVM.",
                        "Rename the struct to an uppercase identifier.",
                        declaration.line(),
                        declaration.column()
                );
                continue;
            }

            if (declarationMap.containsKey(declaration.name())) {
                error(
                        "GRR-STR-311",
                        "Duplicate Struct Declaration",
                        "Struct '" + declaration.name()
                                + "' is declared more than once.",
                        "Another struct with this name was already "
                                + "registered in this compilation unit.",
                        "Rename one of the structs or import the module "
                                + "with an alias.",
                        declaration.line(),
                        declaration.column()
                );
                continue;
            }

            declarationMap.put(declaration.name(), declaration);
        }

        Set<String> visiting = new HashSet<>();

        for (StructDecl declaration : declarations) {
            resolveOne(declaration.name(), declarationMap, visiting);
        }
    }

    private ResolvedStructDef resolveOne(
            String name,
            Map<String, StructDecl> declarationMap,
            Set<String> visiting
    ) {
        if (structs.containsKey(name)) {
            return structs.get(name);
        }

        StructDecl declaration = declarationMap.get(name);

        if (declaration == null) return null;

        if (visiting.contains(name)) {
            error(
                    "GRR-STR-312",
                    "Cyclic Struct Layout",
                    "Cyclic struct definition detected involving '" + name
                            + "'.",
                    "Structs in GRRVM are flattened into contiguous local "
                            + "memory slots and cannot contain themselves "
                            + "recursively.",
                    "Break the cycle by using primitive fields or a heap "
                            + "array reference.",
                    declaration.line(),
                    declaration.column()
            );
            return null;
        }

        visiting.add(name);

        ResolvedStructDef resolved = new ResolvedStructDef();
        resolved.name = name;
        resolved.line = declaration.line();
        resolved.sourceFile = declaration.sourceFile();
        resolved.isExported = declaration.isExported();

        Map<String, DirectStructField> directFields =
                new LinkedHashMap<>();
        List<FlattenedStructLeaf> leaves = new ArrayList<>();
        int slotCursor = 0;
        int byteCursor = 0;

        if (declaration.fields().isEmpty()) {
            error(
                    "GRR-STR-313",
                    "Empty Struct Declaration",
                    "Struct '" + name + "' must declare at least one field.",
                    "An empty struct occupies 0 local memory slots and "
                            + "cannot be offset-addressed.",
                    "Add at least one typed field inside 'struct " + name
                            + " { ... }'.",
                    declaration.line(),
                    declaration.column()
            );
        }

        for (StructFieldDecl field : declaration.fields()) {
            if (directFields.containsKey(field.name())) {
                error(
                        "GRR-STR-314",
                        "Duplicate Struct Field",
                        "Duplicate field '" + field.name() + "' in struct '"
                                + name + "'.",
                        "The field is already defined at slot offset +"
                                + directFields.get(field.name()).slotOffset()
                                + ".",
                        "Remove or rename the duplicate field.",
                        field.line(),
                        field.column()
                );
                continue;
            }

            if (GrrTsTypes.isPrimitiveTypeName(field.typeName())
                    || field.typeName().equals("boolean")) {
                String primitive = normalizePrimitive(field.typeName());
                int byteSize = GrrTsTypes.type(primitive).byteSize();

                directFields.put(field.name(), new DirectStructField(
                        field.name(),
                        field.typeName(),
                        slotCursor,
                        1,
                        byteCursor,
                        byteSize
                ));
                leaves.add(new FlattenedStructLeaf(
                        field.name(),
                        primitive,
                        slotCursor,
                        byteCursor,
                        byteSize
                ));
                slotCursor++;
                byteCursor += byteSize;
            } else if (declarationMap.containsKey(field.typeName())) {
                ResolvedStructDef nested = resolveOne(
                        field.typeName(), declarationMap, visiting
                );

                if (nested != null) {
                    directFields.put(field.name(), new DirectStructField(
                            field.name(),
                            field.typeName(),
                            slotCursor,
                            nested.totalSlots,
                            byteCursor,
                            nested.totalBytes
                    ));

                    for (FlattenedStructLeaf leaf : nested.leaves) {
                        leaves.add(new FlattenedStructLeaf(
                                field.name() + "." + leaf.path(),
                                leaf.primitiveType(),
                                slotCursor + leaf.slotOffset(),
                                byteCursor + leaf.byteOffset(),
                                leaf.byteSize()
                        ));
                    }

                    slotCursor += nested.totalSlots;
                    byteCursor += nested.totalBytes;
                }
            } else {
                error(
                        "GRR-TYP-301",
                        "Unknown Struct Field Type",
                        "Unknown type '" + field.typeName() + "' for field '"
                                + field.name() + "' in struct '" + name
                                + "'.",
                        "'" + field.typeName() + "' is neither a GRRVM "
                                + "primitive type nor a declared struct.",
                        "Use a valid primitive type or declare the struct "
                                + "before using it.",
                        field.line(),
                        field.column()
                );
            }
        }

        visiting.remove(name);
        resolved.directFields = directFields;
        resolved.leaves = leaves;
        resolved.totalSlots = slotCursor;
        resolved.totalBytes = byteCursor;
        structs.put(name, resolved);
        return resolved;
    }

    protected void registerFunctions(List<FunctionDecl> declarations) {
        for (FunctionDecl function : declarations) {
            if (function.name().equals("_global")
                    || function.name().equals("_data")
                    || function.name().equals("_const_data")) {
                error(
                        "GRR-FN-320",
                        "Reserved Subroutine Name",
                        "Function name '" + function.name()
                                + "' is reserved by GRRVM.",
                        "::" + function.name() + " is a system-reserved "
                                + "section in the GRR ByteCode specification.",
                        "Choose a different function name.",
                        function.line(),
                        function.column()
                );
                continue;
            }

            if (functions.containsKey(function.name())) {
                error(
                        "GRR-FN-321",
                        "Duplicate Function Declaration",
                        "Function '" + function.name()
                                + "' is declared more than once.",
                        "Another subroutine with this name already exists in "
                                + "the current compilation scope.",
                        "Rename one of the functions or isolate imported "
                                + "modules with an alias.",
                        function.line(),
                        function.column()
                );
                continue;
            }

            List<ParamInfo> params = new ArrayList<>();
            Set<String> seenParams = new HashSet<>();

            for (FunctionParam param : function.params()) {
                if (!seenParams.add(param.name())) {
                    error(
                            "GRR-FN-322",
                            "Duplicate Parameter Name",
                            "Duplicate parameter '" + param.name()
                                    + "' in function '" + function.name()
                                    + "'.",
                            "Parameter names must be unique within a "
                                    + "function signature.",
                            "Give each parameter a unique identifier.",
                            param.line(),
                            param.column()
                    );
                }

                if (!isValidType(param.typeName())) {
                    error(
                            "GRR-TYP-301",
                            "Unknown Parameter Type",
                            "Unknown parameter type '" + param.typeName()
                                    + "' for '" + param.name()
                                    + "' in function '" + function.name()
                                    + "'.",
                            "The type is not a valid GRRVM primitive, heap "
                                    + "array type, or declared struct.",
                            "Use a valid type such as 'int32', 'float', "
                                    + "'int32[]', or a declared struct.",
                            param.line(),
                            param.column()
                    );
                }

                params.add(new ParamInfo(
                        param.name(),
                        param.typeName(),
                        getTypeSlotCount(param.typeName()),
                        hiddenArrayDimensions(param)
                ));
            }

            if (!function.returnType().equals("void")
                    && !isValidType(function.returnType())) {
                error(
                        "GRR-TYP-301",
                        "Unknown Return Type",
                        "Unknown return type '" + function.returnType()
                                + "' for function '" + function.name()
                                + "'.",
                        "The return type is not recognized by the compiler.",
                        "Specify 'void', a GRR primitive, an array type, or "
                                + "a declared struct.",
                        function.line(),
                        function.column()
                );
            }

            FunctionSignature signature = new FunctionSignature();
            signature.name = function.name();
            signature.asmSubroutineName = function.name().replace(".", "_");
            signature.params = params;
            signature.returnType = function.returnType();
            signature.returnSlotCount = getTypeSlotCount(
                    function.returnType()
            );
            signature.line = function.line();
            signature.sourceFile = function.sourceFile();
            signature.isExported = function.isExported();
            signature.isNative = function.isNative();
            signature.nativeSymbol = function.nativeSymbol();
            signature.hasExplicitReturnType =
                    function.hasExplicitReturnType();

            functions.put(function.name(), signature);
        }
    }

    protected boolean isIntegerType(String typeName) {
        return GrrTsTypes.isIntegerType(typeName);
    }

    protected void checkTypeCompatibility(
            String expected,
            String actual,
            Expr node,
            String errorMessage
    ) {
        if (expected.equals(actual)) return;

        if (isIntegerType(expected) && node instanceof IntLiteral) {
            return;
        }

        if (isIntegerType(expected) && isIntegerType(actual)
                && (node instanceof BinaryExpr
                || node instanceof UnaryExpr)) {
            return;
        }

        if (expected.equals("boolean")
                && (actual.equals("boolean") || isIntegerType(actual))) {
            return;
        }

        if (isIntegerType(expected) && actual.equals("boolean")) {
            return;
        }

        String fixHint = GrrTsTypes.isPrimitiveTypeName(expected)
                && GrrTsTypes.isPrimitiveTypeName(actual)
                ? "Change the target type annotation to '" + actual
                + "', or explicitly cast the value using 'as " + expected
                + "'."
                : "Provide an expression of type '" + expected + "'.";

        error(
                "GRR-TYP-302",
                "Type Mismatch: Expected '" + expected + "', Got '"
                        + actual + "'",
                errorMessage,
                "The expression evaluates to '" + actual + "', which is not "
                        + "implicitly convertible to target type '"
                        + expected + "' in GRR-TS.",
                fixHint,
                node.line(),
                node.column()
        );
    }

    protected void checkBinaryOperandTypes(
            String operator,
            String leftType,
            String rightType,
            BinaryExpr expr
    ) {
        boolean bitwise = List.of("&", "|", "^", "<<", ">>", "%")
                .contains(operator);

        if (bitwise && (leftType.equals("float")
                || rightType.equals("float"))) {
            error(
                    "GRR-TYP-305",
                    "Invalid Operator '" + operator + "' on Float",
                    "Operator '" + operator + "' cannot be applied to "
                            + "'float' operands ('" + leftType + "' and '"
                            + rightType + "').",
                    "Bitwise and modulo opcodes in GRRVM require integer "
                            + "operands.",
                    "Convert operands to 'int32' or use standard float "
                            + "arithmetic (+, -, *, /).",
                    expr.line(),
                    expr.column()
            );
            return;
        }

        if ((leftType.equals("float") && !rightType.equals("float"))
                || (!leftType.equals("float")
                && rightType.equals("float"))) {
            error(
                    "GRR-TYP-302",
                    "Mixed Float and Integer Operands in '" + operator + "'",
                    "Cannot mix '" + leftType + "' and '" + rightType
                            + "' in '" + operator
                            + "' without an explicit cast.",
                    "GRRVM uses IEEE-754 float representations that cannot "
                            + "be directly combined with raw integer stack "
                            + "slots.",
                    "Use a float literal (e.g. '2.0') or cast the integer "
                            + "operand with 'as float'.",
                    expr.line(),
                    expr.column()
            );
            return;
        }

        if ((leftType.equals("char") && !rightType.equals("char"))
                || (!leftType.equals("char")
                && rightType.equals("char"))) {
            error(
                    "GRR-TYP-302",
                    "Mixed Char and Numeric Operands in '" + operator + "'",
                    "Cannot mix '" + leftType + "' and '" + rightType
                            + "' in '" + operator
                            + "' without an explicit cast.",
                    "'char' is distinct from numeric types unless "
                            + "explicitly cast.",
                    "Cast the char operand with 'as uint8' or 'as int32'.",
                    expr.line(),
                    expr.column()
            );
        }
    }

    protected void validateLiteralBounds(String targetType, Expr expr) {
        if (!(expr instanceof IntLiteral literal)) return;
        if (!GrrTsTypes.isPrimitiveTypeName(targetType)
                || targetType.equals("float")) {
            return;
        }

        TypeInfo type = GrrTsTypes.type(targetType);

        if (literal.value() < type.min() || literal.value() > type.max()) {
            error(
                    "GRR-TYP-303",
                    "Integer Literal Out of Bounds for '" + targetType + "'",
                    "Literal value " + literal.value() + " overflows '"
                            + targetType + "' (valid range: " + type.min()
                            + " to " + type.max() + ").",
                    "Type '" + targetType + "' is an "
                            + (type.byteSize() * 8) + "-bit "
                            + (type.isSigned() ? "signed" : "unsigned")
                            + " integer and cannot represent "
                            + literal.value() + " without truncation.",
                    "Use a value within [" + type.min() + ", "
                            + type.max() + "] or widen the variable type.",
                    literal.line(),
                    literal.column()
            );
        }
    }
}
