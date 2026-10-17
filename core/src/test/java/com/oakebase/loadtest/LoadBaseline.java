package com.oakebase.loadtest;

import com.oakebase.platform.api.security.PasswordHasher;
import com.oakebase.platform.api.security.PrincipalType;
import com.oakebase.platform.api.security.TokenIssuer;
import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.TestIdentities;
import com.oakebase.support.UniqueCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A repeatable throughput and latency baseline of the real HTTP endpoints against real PostgreSQL (core plan 34 D).
 *
 * <p><strong>Not part of {@code make verify}</strong>: the class name has no {@code IT} suffix, so the build never runs it.
 * Run it with {@code make load}. It starts its own application on a random port and its own PostgreSQL container
 * (Testcontainers), so it never touches a running backend or the developer's database.
 *
 * <p>What it measures: four paths, each at 1, 8 and 32 concurrent callers for a fixed time - a login (BCrypt, by design
 * CPU-heavy), a list page of 50 invoices, a stock availability read, and a quick sale (the heaviest write: stock lock,
 * fiscal-period lock, the entry-number sequence, order + delivery + invoice + receipt + two journal entries in one
 * transaction). Sales are spread over 20 products so the figure is throughput, not one hot row; the hot-row case is the
 * concurrency tests' job. The client, the application and the database share one machine, so the numbers are an order
 * of magnitude for this hardware, not a promise.
 *
 * <p>Result: printed, and written to {@code target/load-baseline.md} for copying into {@code docs/core/PERFORMANCE.md}.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DisplayName("load baseline")
class LoadBaseline extends AbstractIntegrationTest {

    private static final int[] CALLERS = {1, 8, 32};
    private static final Duration PER_CELL = Duration.ofSeconds(Long.getLong("load.seconds", 10));
    private static final int PRODUCTS = 20;

    @LocalServerPort
    private int port;
    @Autowired
    private TokenIssuer tokens;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private ObjectMapper json;
    @Autowired
    private PasswordHasher hasher;

    private final HttpClient client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
            .executor(Executors.newVirtualThreadPerTaskExecutor()).build();

    private volatile String lastFailure = "";
    private String bearer;
    private UUID org;
    private UUID store;
    private UUID uom;
    private UUID customer;
    private final List<UUID> products = new ArrayList<>();
    private String loginName;
    private static final String LOGIN_PASSWORD = "a-long-load-test-password";

    private record Result(String scenario, int callers, long requests, String errors, double perSecond,
                          double p50, double p95, double p99, double max) {
    }

    @Test
    @DisplayName("measure")
    void measure() throws Exception {
        seed();
        warmUp();

        List<Result> results = new ArrayList<>();
        for (int callers : CALLERS) {
            results.add(run("login", callers, () -> post("/api/v1/auth/login",
                    "{\"username\":\"%s\",\"password\":\"%s\"}".formatted(loginName, LOGIN_PASSWORD), null, 200)));
        }
        for (int callers : CALLERS) {
            results.add(run("list 50 invoices", callers, () -> get("/api/v1/sales-invoices?organizationId=" + org + "&limit=50")));
        }
        for (int callers : CALLERS) {
            results.add(run("stock availability", callers, () -> get("/api/v1/inventory/availability?organizationId=" + org
                    + "&productId=" + products.get(ThreadLocalRandom.current().nextInt(PRODUCTS)))));
        }
        for (int callers : CALLERS) {
            results.add(run("quick sale", callers, () -> quickSale()));
        }

        String report = report(results);
        System.out.println(report);
        System.out.println("LAST FAILURE: " + lastFailure);
        Files.writeString(Path.of("target", "load-baseline.md"), report);
        assertThat(results).allSatisfy(r -> assertThat(r.errors()).as(r.scenario() + " x" + r.callers() + " errors").isEqualTo("0"));
    }

    // ---------------------------------------------------------------- scenarios

    private int get(String path) throws Exception {
        HttpResponse<String> response = client.send(HttpRequest.newBuilder(URI.create(base() + path))
                .header("Authorization", bearer).GET().build(), HttpResponse.BodyHandlers.ofString());
        return response.statusCode() == 200 ? 0 : response.statusCode();
    }

    private int post(String path, String body, String idempotencyKey, int expected) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(base() + path))
                .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body));
        if (path.endsWith("/auth/login")) {
            request.header("X-Device-Id", UUID.randomUUID().toString()); // a new session per login, as a real sign-in is
        }
        if (idempotencyKey != null) {
            request.header("Authorization", bearer).header("Idempotency-Key", idempotencyKey);
        }
        HttpResponse<String> response = client.send(request.build(), HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != expected) {
            lastFailure = response.statusCode() + " " + response.body();
        }
        return response.statusCode() == expected ? 0 : response.statusCode();
    }

    private int quickSale() throws Exception {
        UUID product = products.get(ThreadLocalRandom.current().nextInt(PRODUCTS));
        return post("/api/v1/sales-orders/quick-sale", """
                {"organizationId":"%s","locationId":"%s","customerId":"%s","occurredAt":"%s",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":1,"unitPrice":10.0000}],
                 "amountPaidNow":10.0000,"paymentMethod":"CASH"}"""
                .formatted(org, store, customer, Instant.now().minusSeconds(5), product, uom),
                UUID.randomUUID().toString(), 201);
    }

    private String base() {
        return "http://localhost:" + port;
    }

    // ---------------------------------------------------------------- measurement

    /** Runs {@code call} on {@code callers} virtual threads for the cell's duration; 0 = success, otherwise the status. */
    private Result run(String scenario, int callers, ThrowingCall call) throws Exception {
        long deadline = System.nanoTime() + PER_CELL.toNanos();
        AtomicLong errors = new AtomicLong();
        java.util.concurrent.atomic.AtomicInteger firstError = new java.util.concurrent.atomic.AtomicInteger();
        List<long[]> perThread = new ArrayList<>();
        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<long[]>> futures = new ArrayList<>();
            for (int c = 0; c < callers; c++) {
                Callable<long[]> worker = () -> {
                    long[] samples = new long[1 << 16];
                    int n = 0;
                    while (System.nanoTime() < deadline && n < samples.length) {
                        long start = System.nanoTime();
                        int status;
                        try {
                            status = call.call();
                        } catch (Exception e) {
                            status = -1;
                        }
                        samples[n++] = System.nanoTime() - start;
                        if (status != 0) {
                            errors.incrementAndGet();
                            firstError.compareAndSet(0, status);
                        }
                    }
                    return Arrays.copyOf(samples, n);
                };
                futures.add(pool.submit(worker));
            }
            for (Future<long[]> future : futures) {
                perThread.add(future.get());
            }
        }
        long[] all = perThread.stream().flatMapToLong(Arrays::stream).sorted().toArray();
        double seconds = PER_CELL.toMillis() / 1000.0;
        return new Result(scenario, callers, all.length, errors.get() == 0 ? "0" : errors.get() + " (HTTP " + firstError.get() + ")", all.length / seconds,
                ms(all, 0.50), ms(all, 0.95), ms(all, 0.99), all.length == 0 ? 0 : all[all.length - 1] / 1e6);
    }

    private interface ThrowingCall {
        int call() throws Exception;
    }

    private static double ms(long[] sorted, double quantile) {
        if (sorted.length == 0) {
            return 0;
        }
        return sorted[(int) Math.min(sorted.length - 1, Math.ceil(quantile * sorted.length) - 1)] / 1e6;
    }

    private String report(List<Result> results) {
        StringBuilder out = new StringBuilder();
        out.append("# Load baseline\n\n");
        out.append("- when: ").append(Instant.now()).append('\n');
        out.append("- machine: ").append(Runtime.getRuntime().availableProcessors()).append(" logical CPUs, ")
                .append(System.getProperty("os.name")).append(", Java ").append(System.getProperty("java.version")).append('\n');
        out.append("- shape: client, application and PostgreSQL 18 (container) on one machine; ")
                .append(PER_CELL.toSeconds()).append(" s per cell; HikariCP default pool; ").append(PRODUCTS)
                .append(" products, one location\n\n");
        out.append("| path | callers | requests | errors | req/s | p50 ms | p95 ms | p99 ms | max ms |\n");
        out.append("|---|---:|---:|---:|---:|---:|---:|---:|---:|\n");
        for (Result r : results) {
            out.append("| %s | %d | %d | %s | %.1f | %.1f | %.1f | %.1f | %.1f |%n".formatted(r.scenario(), r.callers(),
                    r.requests(), r.errors(), r.perSecond(), r.p50(), r.p95(), r.p99(), r.max()));
        }
        return out.toString();
    }

    // ---------------------------------------------------------------- data

    private void seed() throws Exception {
        UUID admin = TestIdentities.superAdmin(jdbc);
        bearer = "Bearer " + tokens.issue(PrincipalType.STAFF, admin);
        HttpResponse<String> created = client.send(HttpRequest.newBuilder(URI.create(base() + "/api/v1/organizations"))
                .header("Authorization", bearer).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"code\":\"%s\",\"name\":\"Load Co\"}"
                        .formatted(UniqueCode.of("LOAD")))).build(), HttpResponse.BodyHandlers.ofString());
        assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
        JsonNode body = json.readTree(created.body());
        org = UUID.fromString(body.get("id").stringValue());
        store = TestIdentities.locationOf(jdbc, "STORE", org, "HQ", "HQ", null, false);
        uom = jdbc.queryForObject("INSERT INTO catalog.uom (code, name) VALUES (?, 'Piece') RETURNING id", UUID.class,
                UniqueCode.of("PCS"));
        for (int i = 0; i < PRODUCTS; i++) {
            UUID product = jdbc.queryForObject("""
                    INSERT INTO catalog.product (organization_id, code, name, base_uom_id) VALUES (?, ?, ?, ?) RETURNING id
                    """, UUID.class, org, "P" + i, "Product " + i, uom);
            jdbc.update("INSERT INTO inventory.stock_balance (location_id, product_id, quantity_on_hand, avg_unit_cost) "
                    + "VALUES (?, ?, 100000000, 5)", store, product);
            products.add(product);
        }
        customer = jdbc.queryForObject("INSERT INTO customer.customer (organization_id, code, name) VALUES (?, 'CUS', 'Load Customer') RETURNING id",
                UUID.class, org);
        loginName = UniqueCode.username("loader");
        jdbc.update("INSERT INTO identity.account (organization_id, username, password_hash, display_name) VALUES (?, ?, ?, 'Loader')",
                TestIdentities.MAIN_ORGANIZATION, loginName, hasher.hash(LOGIN_PASSWORD));
    }

    /** Enough invoices for a realistic list page, and a warm JIT and connection pool, before anything is timed. */
    private void warmUp() throws Exception {
        for (int i = 0; i < 120; i++) {
            assertThat(quickSale()).as("warm-up sale").isZero();
        }
    }
}
