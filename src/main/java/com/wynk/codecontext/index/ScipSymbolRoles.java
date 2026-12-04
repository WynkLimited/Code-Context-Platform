package com.wynk.codecontext.index;

import java.util.ArrayList;
import java.util.List;

/** Decodes SCIP SymbolRole bitmasks into stable role names for MCP/query surfaces. */
public final class ScipSymbolRoles {
    private ScipSymbolRoles() {}

    public static List<String> decodeRoles(int roles) {
        return decode(roles);
    }

    public static List<String> decode(int roles) {
        var names = new ArrayList<String>();
        if ((roles & 0x1) != 0) names.add("Definition");
        if ((roles & 0x2) != 0) names.add("Import");
        if ((roles & 0x4) != 0) names.add("WriteAccess");
        if ((roles & 0x8) != 0) names.add("ReadAccess");
        if ((roles & 0x10) != 0) names.add("Generated");
        if ((roles & 0x20) != 0) names.add("Test");
        if ((roles & 0x40) != 0) names.add("ForwardDefinition");
        if (names.isEmpty() && roles == 0) names.add("Unspecified");
        return List.copyOf(names);
    }

    public static boolean isDefinition(int roles) {
        return (roles & 0x1) != 0;
    }

    public static boolean isReference(int roles) {
        return !isDefinition(roles) || (roles & ~0x1) != 0;
    }
}
