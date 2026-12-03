package com.wynk.codecontext.query;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class MixedGraphTraversalTest {
    @Test
    void defaultsBlankDirectionToOutbound() {
        assertEquals(MixedGraphTraversal.Direction.OUTBOUND, MixedGraphTraversal.parseDirection(null));
        assertEquals(MixedGraphTraversal.Direction.OUTBOUND, MixedGraphTraversal.parseDirection(" "));
    }

    @Test
    void parsesDirectionCaseInsensitively() {
        assertEquals(MixedGraphTraversal.Direction.INBOUND, MixedGraphTraversal.parseDirection("inbound"));
        assertEquals(MixedGraphTraversal.Direction.BOTH, MixedGraphTraversal.parseDirection("BOTH"));
    }

    @Test
    void rejectsUnknownDirection() {
        assertThrows(IllegalArgumentException.class, () -> MixedGraphTraversal.parseDirection("sideways"));
    }
}
