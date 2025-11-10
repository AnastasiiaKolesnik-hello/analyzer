package com.example.smartpromo.api;

import com.example.smartpromo.service.dto.ActionRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestInstance.Lifecycle;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@TestInstance(Lifecycle.PER_CLASS)
class ApiFlowIT {

    private static final UUID USER_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final String BASE_ACTION_TYPE = "PURCHASE";

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:14.11-alpine")
        .withDatabaseName("smartpromo")
        .withUsername("postgres")
        .withPassword("postgres");

    @DynamicPropertySource
    static void configureDatasource(DynamicPropertyRegistry registry) {
        if (!POSTGRES.isRunning()) {
            POSTGRES.start();
        }
        registry.add("spring.datasource.url", () -> POSTGRES.getJdbcUrl());
        registry.add("spring.datasource.username", () -> POSTGRES.getUsername());
        registry.add("spring.datasource.password", () -> POSTGRES.getPassword());
    }

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void setUp() {
        truncateTables();
        seedActionsForTotals();
        seedAssocStats();
        seedProductStats();
        seedUserStats();
    }

    @Test
    void endToEndFlowGeneratesNotifications() {
        Instant actionTime = Instant.parse("2025-11-07T12:30:00Z");

        ResponseEntity<String> firstResponse = restTemplate.postForEntity(
            "/actions",
            new HttpEntity<>(buildActionRequest(USER_ID, actionTime, "MOZZARELLA")),
            String.class
        );
        assertThat(firstResponse.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);

        ResponseEntity<String> secondResponse = restTemplate.postForEntity(
            "/actions",
            new HttpEntity<>(buildActionRequest(USER_ID, actionTime.plusSeconds(3600), "TOMATO")),
            String.class
        );
        assertThat(secondResponse.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);

        ResponseEntity<NotificationView[]> allNotifications = restTemplate.getForEntity(
            "/notifications?userId={userId}&onlyVisible=false",
            NotificationView[].class,
            USER_ID
        );

        assertThat(allNotifications.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(allNotifications.getBody()).isNotNull();
        assertThat(allNotifications.getBody()).hasSizeGreaterThanOrEqualTo(3);

        List<String> reasons = new ArrayList<>();
        for (NotificationView view : allNotifications.getBody()) {
            reasons.add(view.reason());
        }
        assertThat(reasons).contains(
            "BUNDLE_MISS_B",
            "DEMAND_DROP",
            "HABIT_BREAK_PRODUCT"
        );

        ResponseEntity<NotificationView[]> visibleNotifications = restTemplate.getForEntity(
            "/notifications?userId={userId}&onlyVisible=true",
            NotificationView[].class,
            USER_ID
        );

        assertThat(visibleNotifications.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(visibleNotifications.getBody()).isNotNull();
        assertThat(visibleNotifications.getBody().length).isGreaterThanOrEqualTo(2);
    }

    private ActionRequest buildActionRequest(UUID userId, Instant timestamp, String productId) {
        ActionRequest request = new ActionRequest();
        request.setUserId(userId);
        request.setActionType(BASE_ACTION_TYPE);
        request.setTimestamp(timestamp);

        ActionRequest.Item item = new ActionRequest.Item();
        item.setProductId(productId);
        item.setQty(1);
        item.setPrice(BigDecimal.TEN);

        ActionRequest.Payload payload = new ActionRequest.Payload();
        payload.setItems(List.of(item));
        request.setPayload(payload);
        return request;
    }

    private void truncateTables() {
        jdbcTemplate.update("truncate table notifications restart identity cascade");
        jdbcTemplate.update("truncate table actions restart identity cascade");
        jdbcTemplate.update("truncate table assoc_stats restart identity cascade");
        jdbcTemplate.update("truncate table product_stats restart identity cascade");
        jdbcTemplate.update("truncate table user_prod_stats restart identity cascade");
    }

    private void seedActionsForTotals() {
        Instant base = Instant.parse("2025-10-01T00:00:00Z");
        for (int i = 0; i < 100; i++) {
            jdbcTemplate.update("""
                insert into actions (id, user_id, action_type, ts, payload)
                values (?, ?, ?, ?, null)
                """,
                UUID.randomUUID(),
                UUID.randomUUID(),
                BASE_ACTION_TYPE,
                Timestamp.from(base.plusSeconds(i * 3600L))
            );
        }
    }

    private void seedAssocStats() {
        jdbcTemplate.update("""
            insert into assoc_stats (product_a, product_b, cnt_ab, cnt_a, cnt_b, lift_cached)
            values (?, ?, ?, ?, ?, ?)
            on conflict (product_a, product_b) do update set
                cnt_ab = excluded.cnt_ab,
                cnt_a = excluded.cnt_a,
                cnt_b = excluded.cnt_b,
                lift_cached = excluded.lift_cached
            """,
            "MOZZARELLA", "MOZZARELLA", 0, 70, 70, 0.0d
        );
        jdbcTemplate.update("""
            insert into assoc_stats (product_a, product_b, cnt_ab, cnt_a, cnt_b, lift_cached)
            values (?, ?, ?, ?, ?, ?)
            on conflict (product_a, product_b) do update set
                cnt_ab = excluded.cnt_ab,
                cnt_a = excluded.cnt_a,
                cnt_b = excluded.cnt_b,
                lift_cached = excluded.lift_cached
            """,
            "TOMATO", "TOMATO", 0, 40, 40, 0.0d
        );
        jdbcTemplate.update("""
            insert into assoc_stats (product_a, product_b, cnt_ab, cnt_a, cnt_b, lift_cached)
            values (?, ?, ?, ?, ?, ?)
            on conflict (product_a, product_b) do update set
                cnt_ab = excluded.cnt_ab,
                cnt_a = excluded.cnt_a,
                cnt_b = excluded.cnt_b,
                lift_cached = excluded.lift_cached
            """,
            "MOZZARELLA", "TOMATO", 60, 70, 40, 1.6d
        );
    }

    private void seedProductStats() {
        LocalDate previousDay = LocalDate.parse("2025-11-06");
        jdbcTemplate.update("""
            insert into product_stats (product_id, day_key, qty_sum, ewma, ewvar)
            values (?, ?, ?, ?, ?)
            on conflict (product_id, day_key) do update set
                qty_sum = excluded.qty_sum,
                ewma = excluded.ewma,
                ewvar = excluded.ewvar
            """,
            "TOMATO",
            java.sql.Date.valueOf(previousDay),
            15,
            10.0d,
            4.0d
        );
    }

    private void seedUserStats() {
        int[] weekdayHist = new int[7];
        int[] hourHist = new int[24];
        Instant lastPurchase = Instant.parse("2025-10-31T19:00:00Z");
        jdbcTemplate.update(connection -> {
            var ps = connection.prepareStatement("""
                insert into user_prod_stats (user_id, product_id, weekday_hist, hour_hist, last_weeks_mask, last_purchase_at)
                values (?, ?, ?, ?, ?, ?)
                on conflict (user_id, product_id) do update set
                    weekday_hist = excluded.weekday_hist,
                    hour_hist = excluded.hour_hist,
                    last_weeks_mask = excluded.last_weeks_mask,
                    last_purchase_at = excluded.last_purchase_at
                """);
            ps.setObject(1, USER_ID);
            ps.setString(2, "TOMATO");
            ps.setArray(3, connection.createArrayOf("integer", toIntegerArray(weekdayHist)));
            ps.setArray(4, connection.createArrayOf("integer", toIntegerArray(hourHist)));
            ps.setInt(5, 0b1110);
            ps.setTimestamp(6, Timestamp.from(lastPurchase));
            return ps;
        });
    }

    private Integer[] toIntegerArray(int[] values) {
        Integer[] array = new Integer[values.length];
        for (int i = 0; i < values.length; i++) {
            array[i] = values[i];
        }
        return array;
    }

    public record NotificationView(UUID id,
                                   UUID userId,
                                   String reason,
                                   String message,
                                   Instant visibleAt) {
    }
}

