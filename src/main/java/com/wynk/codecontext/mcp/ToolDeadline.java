package com.wynk.codecontext.mcp;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.util.Objects;
import java.util.function.Supplier;

/** Runs bounded JDBC retrieval work with a transaction-local PostgreSQL timeout. */
public final class ToolDeadline {
    private ToolDeadline() {}

    public static <T> T withStatementTimeout(JdbcTemplate jdbc, Duration timeout, Supplier<T> work) {
        Objects.requireNonNull(jdbc, "jdbc");
        Objects.requireNonNull(timeout, "timeout");
        Objects.requireNonNull(work, "work");
        var dataSource = Objects.requireNonNull(jdbc.getDataSource(), "jdbc data source");
        var transaction = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
        return transaction.execute(status -> {
            jdbc.execute("SET LOCAL statement_timeout = " + Math.max(1, timeout.toMillis()));
            return work.get();
        });
    }
}
