package com.mongzera.grrstudio.lang.grrts;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Primitive GRR datatypes and their sizes/ranges, mirroring the GRRVM ISA.
 */
public final class GrrTsTypes {

    public record TypeInfo(
            String name,
            int id,
            int byteSize,
            boolean isFloat,
            boolean isSigned,
            long min,
            long max
    ) {
    }

    private static final Map<String, TypeInfo> TYPES = new LinkedHashMap<>();

    static {
        add("uint8", 0x01, 1, false, false, 0, 255);
        add("uint16", 0x02, 2, false, false, 0, 65535);
        add("uint32", 0x03, 4, false, false, 0, 4294967295L);
        add("uint64", 0x04, 8, false, false, 0, Long.MAX_VALUE);
        add("int8", 0x05, 1, false, true, -128, 127);
        add("int16", 0x06, 2, false, true, -32768, 32767);
        add("int32", 0x07, 4, false, true, Integer.MIN_VALUE,
                Integer.MAX_VALUE);
        add("int64", 0x08, 8, false, true, Long.MIN_VALUE, Long.MAX_VALUE);
        add("float", 0x09, 4, true, true, 0, 0);
        add("double", 0x0a, 8, true, true, 0, 0);
        add("char", 0x0b, 1, false, false, 0, 255);
    }

    private GrrTsTypes() {
    }

    private static void add(
            String name,
            int id,
            int byteSize,
            boolean isFloat,
            boolean isSigned,
            long min,
            long max
    ) {
        TYPES.put(name, new TypeInfo(
                name, id, byteSize, isFloat, isSigned, min, max
        ));
    }

    public static boolean isPrimitiveTypeName(String name) {
        return TYPES.containsKey(name);
    }

    public static TypeInfo type(String name) {
        return TYPES.get(name);
    }

    public static Map<String, TypeInfo> all() {
        return Map.copyOf(TYPES);
    }

    public static boolean isIntegerType(String typeName) {
        return switch (typeName) {
            case "uint8", "int8", "uint16", "int16",
                 "uint32", "int32" -> true;
            default -> false;
        };
    }

    /**
     * The bundled grrasm only understands uint8/16/32, int8/16/32, and
     * float. GRR-TS keeps the wider source types for checking, but emitted
     * GRR code uses the closest supported storage type.
     */
    public static String vmType(String typeName) {
        return switch (typeName) {
            case "char" -> "uint8";
            case "double" -> "float";
            case "uint64" -> "uint32";
            case "int64" -> "int32";
            default -> typeName;
        };
    }
}
