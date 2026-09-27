package com.oakebase.support;

import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;

import java.util.function.Supplier;

/**
 * How many JDBC statements Hibernate prepared while a call ran — for "one query, however many
 * rows" assertions (core plan 19). Counts Hibernate's statements only; a {@code JdbcTemplate} call
 * is invisible here, which is fine for the repository-backed reads this checks.
 */
public final class StatementCount {

    private StatementCount() {
    }

    public record Counted<T>(T result, long statements) {
    }

    public static <T> Counted<T> of(EntityManagerFactory entityManagerFactory, Supplier<T> call) {
        Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        statistics.setStatisticsEnabled(true);
        statistics.clear();
        T result = call.get();
        return new Counted<>(result, statistics.getPrepareStatementCount());
    }
}
