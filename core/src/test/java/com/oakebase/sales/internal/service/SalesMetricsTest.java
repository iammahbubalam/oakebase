package com.oakebase.sales.internal.service;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("sales metrics")
class SalesMetricsTest {

    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private final SalesMetrics metrics = new SalesMetrics(registry);

    @AfterEach
    void clearSynchronization() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    private double posted(String type) {
        var counter = registry.find("sales.document.posted").tag("type", type).counter();
        return counter == null ? 0 : counter.count();
    }

    @Test
    @DisplayName("inside a transaction, a document counts only once the transaction commits")
    void countsOnCommitOnly() {
        TransactionSynchronizationManager.initSynchronization();
        metrics.documentPosted("delivery");
        assertThat(posted("delivery")).isZero();

        TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);
        assertThat(posted("delivery")).isEqualTo(1);
    }

    @Test
    @DisplayName("a rolled-back transaction counts nothing")
    void rollbackCountsNothing() {
        TransactionSynchronizationManager.initSynchronization();
        metrics.documentPosted("sales_order");
        TransactionSynchronizationManager.getSynchronizations()
                .forEach(s -> s.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK));
        assertThat(posted("sales_order")).isZero();
    }

    @Test
    @DisplayName("with no transaction, it counts immediately")
    void noTransactionCountsImmediately() {
        metrics.documentPosted("quick_sale");
        assertThat(posted("quick_sale")).isEqualTo(1);
    }
}
