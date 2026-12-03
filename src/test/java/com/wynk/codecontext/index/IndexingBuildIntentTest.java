package com.wynk.codecontext.index;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class IndexingBuildIntentTest {
    @Test
    void coalescingIntentUsesActualBuildPurposeNotConstantDefault() {
        assertEquals("index", IndexingService.buildIntent(null));
        assertEquals("index", IndexingService.buildIntent("webhook:abc"));
        assertEquals("index", IndexingService.buildIntent("scheduled-head:uuid"));
        assertEquals("rebuild", IndexingService.buildIntent("force:rebuild:gen:1.9.0"));
        assertEquals("scip-late", IndexingService.buildIntent("scip-late:repo:commit"));
        assertEquals("configuration", IndexingService.buildIntent("configuration:repo:3"));
        assertEquals("manual", IndexingService.buildIntent("manual-reindex"));
    }
}
