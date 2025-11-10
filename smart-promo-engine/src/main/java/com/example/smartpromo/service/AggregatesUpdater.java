package com.example.smartpromo.service;

import com.example.smartpromo.config.RulesProperties;
import com.example.smartpromo.domain.Action;
import com.example.smartpromo.service.dto.PurchaseItem;
import com.example.smartpromo.util.TimeUtil;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Component;

import java.sql.Array;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Component
public class AggregatesUpdater {

    private static final RowMapper<ProductStatsRow> PRODUCT_STATS_ROW_MAPPER = (rs, rowNum) -> new ProductStatsRow(
        rs.getString("product_id"),
        rs.getDate("day_key").toLocalDate(),
        rs.getInt("qty_sum"),
        rs.getObject("ewma") == null ? null : rs.getDouble("ewma"),
        rs.getObject("ewvar") == null ? null : rs.getDouble("ewvar")
    );

    private final JdbcTemplate jdbcTemplate;
    private final RulesProperties rulesProperties;

    public AggregatesUpdater(JdbcTemplate jdbcTemplate, RulesProperties rulesProperties) {
        this.jdbcTemplate = jdbcTemplate;
        this.rulesProperties = rulesProperties;
    }

    public AggregationContext apply(Action action, List<PurchaseItem> items) {
        if (items == null || items.isEmpty()) {
            return AggregationContext.empty();
        }

        AggregationContext context = new AggregationContext();

        Map<String, Integer> quantityPerProduct = aggregateQuantities(items);
        Instant timestamp = action.getTimestamp();
        UUID userId = action.getUserId();

        updateProductStats(quantityPerProduct, timestamp, context);
        updateUserProductStats(quantityPerProduct, userId, timestamp, context);
        updateAssociationStats(new ArrayList<>(quantityPerProduct.keySet()));

        enrichLiftContext(context, quantityPerProduct.keySet());

        return context;
    }

    private Map<String, Integer> aggregateQuantities(List<PurchaseItem> items) {
        Map<String, Integer> map = new LinkedHashMap<>();
        for (PurchaseItem item : items) {
            map.merge(item.getProductId(), item.getQuantity(), Integer::sum);
        }
        return map;
    }

    private void updateProductStats(Map<String, Integer> quantityPerProduct,
                                    Instant timestamp,
                                    AggregationContext context) {
        LocalDate dayKey = TimeUtil.toUtcDate(timestamp);
        double alpha = rulesProperties.getEwmaAlpha();

        for (Map.Entry<String, Integer> entry : quantityPerProduct.entrySet()) {
            String productId = entry.getKey();
            int delta = entry.getValue();

            ProductStatsRow latest = jdbcTemplate.query("""
                select product_id, day_key, qty_sum, ewma, ewvar
                from product_stats
                where product_id = ?
                order by day_key desc
                limit 1
                """, PRODUCT_STATS_ROW_MAPPER, productId).stream().findFirst().orElse(null);

            double ewmaBefore = latest != null && latest.ewma() != null ? latest.ewma() : delta;
            double ewvarBefore = latest != null && latest.ewvar() != null ? latest.ewvar() : 0.0d;

            if (latest != null && latest.dayKey().equals(dayKey)) {
                int newQtySum = latest.qtySum() + delta;
                double ewmaNew = exponentialMovingAverage(alpha, ewmaBefore, newQtySum);
                double ewvarNew = exponentialMovingVariance(alpha, ewmaNew, ewvarBefore, newQtySum);

                jdbcTemplate.update("""
                    update product_stats
                    set qty_sum = ?, ewma = ?, ewvar = ?
                    where product_id = ? and day_key = ?
                    """,
                    newQtySum,
                    ewmaNew,
                    ewvarNew,
                    productId,
                    java.sql.Date.valueOf(dayKey)
                );

                context.putProductStat(productId, new ProductStatSnapshot(dayKey, newQtySum, ewmaBefore, ewvarBefore));
            } else {
                double baseEwma = ewmaBefore;
                double baseEwvar = ewvarBefore;
                double ewmaNew = exponentialMovingAverage(alpha, baseEwma, delta);
                double ewvarNew = exponentialMovingVariance(alpha, ewmaNew, baseEwvar, delta);

                jdbcTemplate.update("""
                    insert into product_stats (product_id, day_key, qty_sum, ewma, ewvar)
                    values (?, ?, ?, ?, ?)
                    """,
                    productId,
                    java.sql.Date.valueOf(dayKey),
                    delta,
                    ewmaNew,
                    ewvarNew
                );

                context.putProductStat(productId, new ProductStatSnapshot(dayKey, delta, ewmaBefore, ewvarBefore));
            }
        }
    }

    private double exponentialMovingAverage(double alpha, double previous, double observation) {
        return alpha * observation + (1.0d - alpha) * previous;
    }

    private double exponentialMovingVariance(double alpha, double ewmaNew, double previousVariance, double observation) {
        double diff = observation - ewmaNew;
        return alpha * diff * diff + (1.0d - alpha) * previousVariance;
    }

    private void updateUserProductStats(Map<String, Integer> products,
                                        UUID userId,
                                        Instant timestamp,
                                        AggregationContext context) {
        for (Map.Entry<String, Integer> entry : products.entrySet()) {
            String productId = entry.getKey();
            int quantity = entry.getValue();
            UserProductRow existing = fetchUserProductRow(userId, productId);

            int[] weekdayHistBefore = existing != null ? existing.weekdayHist().clone() : new int[7];
            int[] hourHistBefore = existing != null ? existing.hourHist().clone() : new int[24];
            int maskBefore = existing != null ? existing.lastWeeksMask() : 0;
            Instant lastPurchaseBefore = existing != null ? existing.lastPurchaseAt() : null;

            context.putUserProductStat(productId, new UserProductStatSnapshot(
                weekdayHistBefore,
                hourHistBefore,
                maskBefore,
                lastPurchaseBefore
            ));

            int[] weekdayHist = weekdayHistBefore.clone();
            int[] hourHist = hourHistBefore.clone();

            int weekdayIndex = timestamp.atZone(ZoneOffset.UTC).getDayOfWeek().getValue() - 1;
            int hour = timestamp.atZone(ZoneOffset.UTC).getHour();

            weekdayHist[weekdayIndex] = weekdayHist[weekdayIndex] + quantity;
            hourHist[hour] = hourHist[hour] + quantity;

            int updatedMask = updateWeekMask(maskBefore, lastPurchaseBefore, timestamp);
            if (isWithinHabitWindow(timestamp)) {
                updatedMask = updatedMask | 0x1;
            }

            final int finalMask = updatedMask & 0xF;
            jdbcTemplate.update(connection -> {
                var ps = connection.prepareStatement("""
                    insert into user_prod_stats (user_id, product_id, weekday_hist, hour_hist, last_weeks_mask, last_purchase_at)
                    values (?, ?, ?, ?, ?, ?)
                    on conflict (user_id, product_id)
                    do update set
                        weekday_hist = excluded.weekday_hist,
                        hour_hist = excluded.hour_hist,
                        last_weeks_mask = excluded.last_weeks_mask,
                        last_purchase_at = excluded.last_purchase_at
                    """);
                ps.setObject(1, userId);
                ps.setString(2, productId);
                ps.setArray(3, connection.createArrayOf("integer", toIntegerArray(weekdayHist)));
                ps.setArray(4, connection.createArrayOf("integer", toIntegerArray(hourHist)));
                ps.setInt(5, finalMask);
                ps.setTimestamp(6, Timestamp.from(timestamp));
                return ps;
            });
        }
    }

    private Integer[] toIntegerArray(int[] values) {
        Integer[] array = new Integer[values.length];
        for (int i = 0; i < values.length; i++) {
            array[i] = values[i];
        }
        return array;
    }

    private UserProductRow fetchUserProductRow(UUID userId, String productId) {
        return jdbcTemplate.query("""
            select weekday_hist, hour_hist, last_weeks_mask, last_purchase_at
            from user_prod_stats
            where user_id = ? and product_id = ?
            """, rs -> {
            if (!rs.next()) {
                return null;
            }
            int[] weekdayHist = sqlArrayToInt(rs.getArray("weekday_hist"));
            int[] hourHist = sqlArrayToInt(rs.getArray("hour_hist"));
            int mask = rs.getInt("last_weeks_mask");
            Timestamp lastPurchaseTs = rs.getTimestamp("last_purchase_at");
            Instant lastPurchaseAt = lastPurchaseTs != null ? lastPurchaseTs.toInstant() : null;
            return new UserProductRow(weekdayHist, hourHist, mask, lastPurchaseAt);
        }, userId, productId);
    }

    private int[] sqlArrayToInt(Array array) throws SQLException {
        if (array == null) {
            return new int[0];
        }
        try {
            Object[] raw = (Object[]) array.getArray();
            int[] result = new int[raw.length];
            for (int i = 0; i < raw.length; i++) {
                result[i] = raw[i] == null ? 0 : ((Number) raw[i]).intValue();
            }
            return result;
        } finally {
            array.free();
        }
    }

    private int updateWeekMask(int existingMask, Instant lastPurchaseAt, Instant currentTs) {
        if (lastPurchaseAt == null) {
            return existingMask & 0xF;
        }
        LocalDate lastWeek = lastPurchaseAt.atZone(ZoneOffset.UTC)
            .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            .toLocalDate();
        LocalDate currentWeek = currentTs.atZone(ZoneOffset.UTC)
            .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            .toLocalDate();
        int weeksDiff = (int) ChronoUnit.WEEKS.between(lastWeek, currentWeek);
        if (weeksDiff <= 0) {
            return existingMask & 0xF;
        }
        if (weeksDiff >= 4) {
            return 0;
        }
        int shifted = (existingMask << weeksDiff) & 0xF;
        return shifted & 0xF;
    }

    private boolean isWithinHabitWindow(Instant timestamp) {
        var zdt = timestamp.atZone(ZoneOffset.UTC);
        int day = zdt.getDayOfWeek().getValue();
        if (day > DayOfWeek.FRIDAY.getValue()) {
            return false;
        }
        int hour = zdt.getHour();
        int start = rulesProperties.getHabit().getWindowStartHour();
        int end = rulesProperties.getHabit().getWindowEndHour();
        return day >= DayOfWeek.MONDAY.getValue() && day <= DayOfWeek.FRIDAY.getValue()
            && hour >= start && hour < end;
    }

    private void updateAssociationStats(List<String> products) {
        if (products.size() < 2) {
            ensureSelfAssociationRows(products);
            return;
        }
        ensureSelfAssociationRows(products);

        long totalActions = jdbcTemplate.queryForObject("select count(*) from actions", Long.class);
        if (totalActions == 0) {
            totalActions = 1;
        }

        Set<Pair> processed = new HashSet<>();
        for (String productA : products) {
            for (String productB : products) {
                if (productA.equals(productB)) {
                    continue;
                }
                Pair pair = new Pair(productA, productB);
                if (processed.contains(pair)) {
                    continue;
                }
                processed.add(pair);

                long cntA = fetchSingleCount(productA);
                long cntB = fetchSingleCount(productB);

                Long cntAb = jdbcTemplate.queryForObject("""
                    insert into assoc_stats (product_a, product_b, cnt_ab, cnt_a, cnt_b, lift_cached)
                    values (?, ?, 1, ?, ?, 0)
                    on conflict (product_a, product_b)
                    do update set
                        cnt_ab = assoc_stats.cnt_ab + 1,
                        cnt_a = excluded.cnt_a,
                        cnt_b = excluded.cnt_b
                    returning cnt_ab
                    """,
                    Long.class,
                    productA,
                    productB,
                    cntA,
                    cntB
                );

                if (cntAb != null && cntA > 0 && cntB > 0) {
                    double lift = computeLift(cntAb, cntA, cntB, totalActions);
                    jdbcTemplate.update("""
                        update assoc_stats
                        set lift_cached = ?
                        where product_a = ? and product_b = ?
                        """, lift, productA, productB);
                }
            }
        }
    }

    private void ensureSelfAssociationRows(List<String> products) {
        for (String product : products) {
            jdbcTemplate.update("""
                insert into assoc_stats (product_a, product_b, cnt_ab, cnt_a, cnt_b, lift_cached)
                values (?, ?, 0, 1, 1, 0)
                on conflict (product_a, product_b)
                do update set
                    cnt_a = assoc_stats.cnt_a + 1,
                    cnt_b = assoc_stats.cnt_b + 1
                """, product, product);
        }
    }

    private long fetchSingleCount(String productId) {
        Long count = jdbcTemplate.queryForObject("""
            select cnt_a
            from assoc_stats
            where product_a = ? and product_b = ?
            """, Long.class, productId, productId);
        return count != null ? count : 1L;
    }

    private double computeLift(long cntAb, long cntA, long cntB, long total) {
        double numerator = (double) cntAb / total;
        double denominator = ((double) cntA / total) * ((double) cntB / total);
        if (denominator == 0.0d) {
            return 0.0d;
        }
        return numerator / denominator;
    }

    private void enrichLiftContext(AggregationContext context, Set<String> products) {
        for (String product : products) {
            List<LiftCandidate> candidates = jdbcTemplate.query("""
                select product_b, lift_cached
                from assoc_stats
                where product_a = ?
                order by lift_cached desc
                limit 5
                """,
                (rs, rowNum) -> new LiftCandidate(rs.getString("product_b"), rs.getDouble("lift_cached")),
                product
            );
            context.putLiftCandidates(product, candidates);
        }
    }

    public static AggregationContext empty() {
        return AggregationContext.empty();
    }

    private record ProductStatsRow(String productId, LocalDate dayKey, int qtySum, Double ewma, Double ewvar) {
    }

    private record UserProductRow(int[] weekdayHist, int[] hourHist, int lastWeeksMask, Instant lastPurchaseAt) {
    }

    public static final class AggregationContext {
        private static final AggregationContext EMPTY = new AggregationContext(Collections.emptyMap(), Collections.emptyMap(), Collections.emptyMap());

        private final Map<String, ProductStatSnapshot> productStats;
        private final Map<String, UserProductStatSnapshot> userProductStats;
        private final Map<String, List<LiftCandidate>> liftCandidates;

        private AggregationContext() {
            this(new HashMap<>(), new HashMap<>(), new HashMap<>());
        }

        private AggregationContext(Map<String, ProductStatSnapshot> productStats,
                                   Map<String, UserProductStatSnapshot> userProductStats,
                                   Map<String, List<LiftCandidate>> liftCandidates) {
            this.productStats = productStats;
            this.userProductStats = userProductStats;
            this.liftCandidates = liftCandidates;
        }

        static AggregationContext empty() {
            return EMPTY;
        }

        public static AggregationContext create() {
            return new AggregationContext();
        }

        public ProductStatSnapshot getProductStat(String productId) {
            return productStats.get(productId);
        }

        public UserProductStatSnapshot getUserProductStat(String productId) {
            return userProductStats.get(productId);
        }

        public List<LiftCandidate> getLiftCandidates(String productId) {
            return liftCandidates.getOrDefault(productId, List.of());
        }

        public Set<String> productIds() {
            return productStats.keySet();
        }

        public Set<String> userProductIds() {
            return userProductStats.keySet();
        }

        void putProductStat(String productId, ProductStatSnapshot snapshot) {
            productStats.put(productId, snapshot);
        }

        void putUserProductStat(String productId, UserProductStatSnapshot snapshot) {
            userProductStats.put(productId, snapshot);
        }

        void putLiftCandidates(String productId, List<LiftCandidate> candidates) {
            liftCandidates.put(productId, candidates);
        }
    }

    public record ProductStatSnapshot(LocalDate dayKey, int qtySumAfter, double ewmaBefore, double ewvarBefore) {
    }

    public record UserProductStatSnapshot(int[] weekdayHistBefore,
                                          int[] hourHistBefore,
                                          int lastWeeksMask,
                                          Instant lastPurchaseAt) {
    }

    public record LiftCandidate(String productId, double lift) {
    }

    private record Pair(String a, String b) {
    }
}

