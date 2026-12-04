package com.wynk.codecontext.index;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ScipJavaSymbolTest {
    @Test
    void parsesScipJavaMethodAndConstructorIdentities() {
        var method = ScipJavaSymbol.parse(
                "scip-java maven . . `org/acme`/`Money`#`convert`(`java/lang/String`).").orElseThrow();
        assertEquals("org.acme.Money#convert(java.lang.String)", method.symbolKey());
        assertEquals("METHOD", method.kind());
        assertTrue(method.methodLike());

        var ctor = ScipJavaSymbol.parse(
                "scip-java maven . . `app`/`EntryPoint`#`<init>`().").orElseThrow();
        assertEquals("app.EntryPoint#<init>()", ctor.symbolKey());
        assertEquals("CONSTRUCTOR", ctor.kind());

        var type = ScipJavaSymbol.parse("scip-java maven . . `org/acme`/`Money`").orElseThrow();
        assertEquals("org.acme.Money", type.declaringType());
        assertFalse(type.methodLike());
    }

    @Test
    void rejectsLocalAndForeignSymbols() {
        assertTrue(ScipJavaSymbol.parse("local 12").isEmpty());
        assertTrue(ScipJavaSymbol.parse("scip-typescript npm . . `x`/`y`#`z`(). ").isEmpty());
        assertTrue(ScipJavaSymbol.isDefinition(0x1));
        assertFalse(ScipJavaSymbol.isDefinition(0x8));
        assertEquals(5, ScipJavaSymbol.astLine(4));
    }
}
