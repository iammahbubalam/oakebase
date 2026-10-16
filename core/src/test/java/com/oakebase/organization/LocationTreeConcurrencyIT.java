package com.oakebase.organization;

import com.oakebase.support.TestIdentities;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * <strong>Test 4 for the tree.</strong> Two administrators, at the same moment, move A under B and B under A.
 * Either move alone is fine; together they are a loop, and a loop in a tree that the authorization path walks
 * on every request is an outage.
 *
 * <p>The database trigger cannot catch this: each transaction sees only the other's last <em>committed</em>
 * state, so both pass it. What makes exactly one succeed is the per-organization advisory lock the service
 * takes first - the loser waits, re-reads the winner's committed move, and is refused with
 * {@code LOCATION.PARENT_LOOP}. Repeated, because a race that passes once proves little.
 */
@DisplayName("location tree concurrency")
class LocationTreeConcurrencyIT extends AbstractLocationHttpIT {

    private static final int ROUNDS = 12;

    @Test
    @DisplayName("moving A under B while B moves under A: exactly one wins, and the tree never holds a loop")
    void concurrentMovesNeverMakeALoop() throws Exception {
        UUID organization = TestIdentities.organization(jdbc, "CC");
        String admin = admin(organization);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            for (int round = 1; round <= ROUNDS; round++) {
                UUID a = TestIdentities.location(jdbc, organization, "A", null, null, "STORE");
                UUID b = TestIdentities.location(jdbc, organization, "B", null, null, "STORE");
                var aUnderB = updateBody(a, "parentLocationId", b.toString());
                var bUnderA = updateBody(b, "parentLocationId", a.toString());
                String etagA = etag("location", a);
                String etagB = etag("location", b);

                CountDownLatch go = new CountDownLatch(1);
                List<Future<Integer>> results = new ArrayList<>();
                for (Callable<Integer> move : List.<Callable<Integer>>of(
                        () -> status(go, admin, a, etagA, aUnderB),
                        () -> status(go, admin, b, etagB, bUnderA))) {
                    results.add(pool.submit(move));
                }
                go.countDown();
                List<Integer> statuses = new ArrayList<>();
                for (Future<Integer> result : results) {
                    statuses.add(result.get());
                }

                assertThat(statuses).as("round %d", round).containsExactlyInAnyOrder(200, 409);
                UUID parentOfA = jdbc.queryForObject(
                        "SELECT parent_location_id FROM organization.location WHERE id = ?", UUID.class, a);
                UUID parentOfB = jdbc.queryForObject(
                        "SELECT parent_location_id FROM organization.location WHERE id = ?", UUID.class, b);
                assertThat(parentOfA != null && parentOfB != null)
                        .as("round %d: a loop was written (A under %s, B under %s)", round, parentOfA, parentOfB)
                        .isFalse();
            }
        } finally {
            pool.shutdownNow();
        }
    }

    private int status(CountDownLatch go, String admin, UUID location, String etag,
                       java.util.Map<String, ?> body) throws Exception {
        go.await();
        return sendJson(admin, put("/api/v1/locations/" + location), etag, body)
                .andReturn().getResponse().getStatus();
    }
}
