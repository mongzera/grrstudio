package com.mongzera.grrstudio.lang.grrts;

import com.mongzera.grrstudio.lang.grrts.GrrTsModel.FlattenedStructLeaf;
import com.mongzera.grrstudio.lang.grrts.GrrTsModel.GrrTsOptions;
import com.mongzera.grrstudio.lang.grrts.GrrTsModel.LocalSlotAllocation;
import com.mongzera.grrstudio.lang.grrts.GrrTsModel.LocalVariableSymbol;
import com.mongzera.grrstudio.lang.grrts.GrrTsModel.ResolvedStructDef;
import com.mongzera.grrstudio.lang.grrts.GrrTsTypes.TypeInfo;

import java.util.Map;

/**
 * Allocates frame slots for variables and parameters, flattening struct fields
 * and recording allocation metadata.
 */
public class GrrTsMemoryLayout extends GrrTsTypeSystem {

    protected GrrTsMemoryLayout(GrrTsOptions options) {
        super(options);
    }

    protected LocalVariableSymbol allocateVariable(
            String name,
            String typeName,
            boolean isConst,
            boolean isParameter,
            Integer knownArrayLength,
            int line,
            int column,
            int[] arrayDimensions
    ) {
        Map<String, LocalVariableSymbol> currentScope =
                scopes.get(scopes.size() - 1);

        if (currentScope.containsKey(name)) {
            LocalVariableSymbol existing = currentScope.get(name);

            error(
                    "GRR-MEM-401",
                    "Duplicate Variable Declaration",
                    "Variable '" + name + "' is already declared in this "
                            + "scope (at line " + existing.line + ").",
                    "Local frame slot L" + existing.baseSlot
                            + " is already bound to '" + name
                            + "' in the same lexical block.",
                    "Rename '" + name + "' or assign to the existing "
                            + "variable without 'let'.",
                    line,
                    column
            );
        }

        int baseSlot = nextLocalSlot;
        int baseByte = nextByteOffset;
        int slotCount = getTypeSlotCount(typeName);
        boolean isArray = isArrayType(typeName);
        ResolvedStructDef struct = isArray ? null : structs.get(typeName);

        if (struct != null) {
            for (FlattenedStructLeaf leaf : struct.leaves) {
                localAllocations.add(new LocalSlotAllocation(
                        baseSlot + leaf.slotOffset(),
                        currentSubroutine,
                        name,
                        name + "." + leaf.path(),
                        baseSlot,
                        leaf.slotOffset(),
                        baseByte + leaf.byteOffset(),
                        leaf.primitiveType(),
                        typeName,
                        isConst,
                        isParameter,
                        line
                ));
            }

            nextLocalSlot += struct.totalSlots;
            nextByteOffset += struct.totalBytes;
        } else {
            String primitive = normalizePrimitive(typeName);
            TypeInfo type = GrrTsTypes.type(primitive);
            int byteSize = isArray ? 4 : type.byteSize();
            String declaredType;

            if (arrayDimensions != null && arrayDimensions.length > 0) {
                StringBuilder builder = new StringBuilder(
                        getBaseElementType(typeName)
                );

                for (int dimension : arrayDimensions) {
                    builder.append('[').append(dimension).append(']');
                }

                declaredType = builder.toString();
            } else if (knownArrayLength != null) {
                declaredType = getElementType(typeName)
                        + "[" + knownArrayLength + "]";
            } else {
                declaredType = typeName;
            }

            LocalSlotAllocation allocation = new LocalSlotAllocation(
                    baseSlot,
                    currentSubroutine,
                    name,
                    isArray ? name + " (heap ref)" : name,
                    baseSlot,
                    0,
                    baseByte,
                    primitive,
                    declaredType,
                    isConst,
                    isParameter,
                    line
            );
            allocation.isHeapRef = isArray;
            allocation.heapLength = knownArrayLength;
            localAllocations.add(allocation);

            nextLocalSlot += 1;
            nextByteOffset += byteSize;
        }

        LocalVariableSymbol symbol = new LocalVariableSymbol(
                name,
                typeName,
                baseSlot,
                slotCount,
                isConst,
                isParameter,
                knownArrayLength,
                arrayDimensions,
                line
        );
        currentScope.put(name, symbol);
        return symbol;
    }
}
