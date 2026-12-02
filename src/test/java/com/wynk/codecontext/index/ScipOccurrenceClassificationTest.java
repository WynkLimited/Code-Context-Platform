package com.wynk.codecontext.index;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Compact golden cases for SCIP identity parsing and occurrence-role classification.
 * Expected facts are specified independently of extractor output so reference→call
 * inflation and overload/constructor identity drift are detectable.
 */
class ScipOccurrenceClassificationTest {

    private enum ExpectedKind { CALL, DEFINITION_ONLY, NON_METHOD, UNRESOLVED }

    private record GoldenFact(String scipSymbol, int roles, ExpectedKind expected, String canonicalKey) {}

    @Test
    void goldenDatasetMeasuresIdentityAndCallClassification() {
        List<GoldenFact> golden = List.of(
                new GoldenFact("scip-java maven . . `org/acme`/`Money`#`convert`(`java/lang/String`).",
                        0x8, ExpectedKind.CALL, "org.acme.Money#convert(java.lang.String)"),
                new GoldenFact("scip-java maven . . `org/acme`/`Money`#`convert`(`java/lang/Integer`).",
                        0x8, ExpectedKind.CALL, "org.acme.Money#convert(java.lang.Integer)"),
                new GoldenFact("scip-java maven . . `app`/`EntryPoint`#`<init>`().",
                        0x8, ExpectedKind.CALL, "app.EntryPoint#<init>()"),
                new GoldenFact("scip-java maven . . `org/acme`/`Money`#`convert`(`java/lang/String`).",
                        0x1, ExpectedKind.DEFINITION_ONLY, "org.acme.Money#convert(java.lang.String)"),
                new GoldenFact("scip-java maven . . `org/acme`/`Money`",
                        0x8, ExpectedKind.NON_METHOD, "org.acme.Money"),
                new GoldenFact("local 3", 0x8, ExpectedKind.UNRESOLVED, null),
                new GoldenFact("scip-typescript npm . . `x`/`y`#`z`().", 0x8, ExpectedKind.UNRESOLVED, null),
                // Definition + read remains reference-like for reconciler call enrichment.
                new GoldenFact("scip-java maven . . `org/acme`/`Money`#`convert`(`java/lang/String`).",
                        0x9, ExpectedKind.CALL, "org.acme.Money#convert(java.lang.String)"),
                // Interface / inheritance-shaped identities must stay method-like and distinct.
                new GoldenFact("scip-java maven . . `org/acme`/`Payable`#`settle`().",
                        0x8, ExpectedKind.CALL, "org.acme.Payable#settle()"),
                new GoldenFact("scip-java maven . . `org/acme`/`RefundableMoney`#`convert`(`java/lang/String`).",
                        0x8, ExpectedKind.CALL, "org.acme.RefundableMoney#convert(java.lang.String)")
        );

        int tp = 0, fp = 0, fn = 0;
        Set<String> expectedCalls = new LinkedHashSet<>();
        Set<String> predictedCalls = new LinkedHashSet<>();
        Map<String, String> identity = new LinkedHashMap<>();

        for (GoldenFact fact : golden) {
            var parsed = ScipJavaSymbol.parse(fact.scipSymbol());
            boolean pureDefinition = ScipJavaSymbol.isDefinition(fact.roles()) && (fact.roles() & ~0x1) == 0;
            boolean methodLike = parsed.map(ScipJavaSymbol.Canonical::methodLike).orElse(false);
            boolean predictsCall = parsed.isPresent() && methodLike && !pureDefinition;

            String key = parsed.map(p -> p.methodLike() ? p.symbolKey() : p.declaringType()).orElse(null);
            if (fact.canonicalKey() != null) {
                identity.put(fact.scipSymbol() + "#" + fact.roles(), key);
                assertEquals(fact.canonicalKey(), key, fact.scipSymbol());
            } else {
                assertTrue(parsed.isEmpty(), fact.scipSymbol());
            }

            String callId = fact.canonicalKey() == null ? fact.scipSymbol() : fact.canonicalKey() + "@" + fact.roles();
            if (fact.expected() == ExpectedKind.CALL) expectedCalls.add(callId);
            if (predictsCall) predictedCalls.add(callId);

            switch (fact.expected()) {
                case CALL -> {
                    assertTrue(predictsCall, "expected call for " + fact.scipSymbol());
                    assertTrue(ScipJavaSymbol.isReference(fact.roles()));
                }
                case DEFINITION_ONLY -> {
                    assertFalse(predictsCall, "pure definition must not create a call edge");
                    assertTrue(methodLike);
                    assertTrue(pureDefinition);
                }
                case NON_METHOD -> {
                    assertFalse(predictsCall);
                    assertFalse(methodLike);
                }
                case UNRESOLVED -> assertFalse(predictsCall);
            }
        }

        for (String call : expectedCalls) {
            if (predictedCalls.contains(call)) tp++;
            else fn++;
        }
        for (String call : predictedCalls) {
            if (!expectedCalls.contains(call)) fp++;
        }

        double precision = tp + fp == 0 ? 1.0 : (double) tp / (tp + fp);
        double recall = tp + fn == 0 ? 1.0 : (double) tp / (tp + fn);
        assertEquals(0, fp, "false-positive call classifications: " + predictedCalls);
        assertEquals(0, fn, "false-negative call classifications: " + expectedCalls);
        assertEquals(1.0, precision, 1e-9);
        assertEquals(1.0, recall, 1e-9);
        assertEquals(6, tp);
        assertEquals(8, identity.size());
        assertEquals(6, ScipJavaSymbol.astLine(5));
    }

    @Test
    void overloadsRemainDistinctCanonicalIdentities() {
        var stringOverload = ScipJavaSymbol.parse(
                "scip-java maven . . `org/acme`/`Money`#`convert`(`java/lang/String`).").orElseThrow();
        var intOverload = ScipJavaSymbol.parse(
                "scip-java maven . . `org/acme`/`Money`#`convert`(`java/lang/Integer`).").orElseThrow();
        assertEquals("METHOD", stringOverload.kind());
        assertEquals("METHOD", intOverload.kind());
        assertFalse(stringOverload.symbolKey().equals(intOverload.symbolKey()));
        List<String> keys = new ArrayList<>();
        keys.add(stringOverload.symbolKey());
        keys.add(intOverload.symbolKey());
        assertEquals(2, Set.copyOf(keys).size());
    }
}
