package com.wynk.codecontext.repo;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Verifies TEXT is independent of full publication and retained generations stay addressable. */
class RepositoryStoreResolveGenerationTest {
    private static final UUID REPOSITORY = UUID.fromString("aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee");

    @Test
    void defaultTextLookupUsesTextReadyNotPublishedOnly() {
        var jdbc = mock(JdbcTemplate.class);
        when(jdbc.query(anyString(), any(RowMapper.class), any(), any())).thenReturn(List.of());
        new RepositoryStore(jdbc).resolveGeneration("team", REPOSITORY, null, RepositoryStore.Capability.TEXT);
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbc).query(sql.capture(), any(RowMapper.class), any(), any());
        String query = sql.getValue();
        assertTrue(query.contains("g.text_ready"), query);
        assertTrue(query.contains("NOT g.isolated_snapshot"), query);
        assertTrue(!query.contains("g.published"), query);
    }

    @Test
    void defaultCompleteLookupStillRequiresPublished() {
        var jdbc = mock(JdbcTemplate.class);
        when(jdbc.query(anyString(), any(RowMapper.class), any(), any())).thenReturn(List.of());
        new RepositoryStore(jdbc).resolveGeneration("team", REPOSITORY, null, RepositoryStore.Capability.COMPLETE);
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbc).query(sql.capture(), any(RowMapper.class), any(), any());
        String query = sql.getValue();
        assertTrue(query.contains("g.published"), query);
        assertTrue(!query.contains("g.text_ready"), query);
    }

    @Test
    void exactCommitTextAcceptsAnyTextReadyGeneration() {
        var jdbc = mock(JdbcTemplate.class);
        when(jdbc.query(anyString(), any(RowMapper.class), any(), any(), any())).thenReturn(List.of());
        String commit = "0123456789012345678901234567890123456789";
        new RepositoryStore(jdbc).resolveGeneration("team", REPOSITORY, commit, RepositoryStore.Capability.TEXT);
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbc).query(sql.capture(), any(RowMapper.class), any(), any(), any());
        assertTrue(sql.getValue().contains("g.text_ready"), sql.getValue());
        assertTrue(sql.getValue().contains("g.commit_sha=?"), sql.getValue());
        assertTrue(!sql.getValue().contains("g.isolated_snapshot AND g.text_ready"), sql.getValue());
    }

    @Test
    void exactCommitCompleteAcceptsRetainedFormerDefaultGenerations() {
        var jdbc = mock(JdbcTemplate.class);
        when(jdbc.query(anyString(), any(RowMapper.class), any(), any(), any())).thenReturn(List.of());
        String commit = "0123456789012345678901234567890123456789";
        new RepositoryStore(jdbc).resolveGeneration("team", REPOSITORY, commit, RepositoryStore.Capability.COMPLETE);
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbc).query(sql.capture(), any(RowMapper.class), any(), any(), any());
        assertTrue(sql.getValue().contains("g.contracts_ready"), sql.getValue());
        assertTrue(sql.getValue().contains("NOT g.isolated_snapshot"), sql.getValue());
    }
}
