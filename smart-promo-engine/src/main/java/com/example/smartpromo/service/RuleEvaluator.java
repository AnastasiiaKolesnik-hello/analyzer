package com.example.smartpromo.service;

import com.example.smartpromo.config.RulesProperties;
import com.example.smartpromo.domain.Action;
import com.example.smartpromo.domain.ReasonCode;
import com.example.smartpromo.service.AggregatesUpdater.AggregationContext;
import com.example.smartpromo.service.AggregatesUpdater.LiftCandidate;
import com.example.smartpromo.service.AggregatesUpdater.ProductStatSnapshot;
import com.example.smartpromo.service.AggregatesUpdater.UserProductStatSnapshot;
import com.example.smartpromo.service.dto.PurchaseItem;
import com.example.smartpromo.util.TimeUtil;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Component;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.WeekFields;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

@Component
public class RuleEvaluator {

    private static final WeekFields ISO_WEEK = WeekFields.ISO;

    private final RulesProperties rulesProperties;
    private final ObjectMapper objectMapper;

    public RuleEvaluator(RulesProperties rulesProperties, ObjectMapper objectMapper) {
        this.rulesProperties = rulesProperties;
        this.objectMapper = objectMapper;
    }

    public List<NotificationDraft> evaluate(Action action,
                                            List<PurchaseItem> items,
                                            AggregationContext aggregationContext) {
        List<NotificationDraft> drafts = new ArrayList<>();
        if (items == null || items.isEmpty()) {
            return drafts;
        }

        drafts.addAll(evaluateLift(action, items, aggregationContext));
        drafts.addAll(evaluateDemandDrop(action, aggregationContext));
        drafts.addAll(evaluateHabitBreak(action, aggregationContext));

        return drafts;
    }

    List<NotificationDraft> evaluateLift(Action action,
                                         List<PurchaseItem> items,
                                         AggregationContext context) {
        Set<String> productsInCart = new HashSet<>();
        for (PurchaseItem item : items) {
            productsInCart.add(item.getProductId());
        }
        double threshold = rulesProperties.getLiftThreshold();
        Instant now = Instant.now();
        List<NotificationDraft> drafts = new ArrayList<>();

        for (String productId : productsInCart) {
            List<LiftCandidate> candidates = context.getLiftCandidates(productId);
            if (candidates == null || candidates.isEmpty()) {
                continue;
            }
            for (LiftCandidate candidate : candidates) {
                if (candidate.lift() < threshold) {
                    continue;
                }
                if (productsInCart.contains(candidate.productId())) {
                    continue;
                }
                ObjectNode meta = objectMapper.createObjectNode();
                meta.put("productA", productId);
                meta.put("productB", candidate.productId());
                meta.put("discount", 10);

                String message = String.format(Locale.getDefault(),
                    "К %s часто берут %s — сегодня −10%%", productId, candidate.productId());

                drafts.add(new NotificationDraft(
                    action.getUserId(),
                    ReasonCode.BUNDLE_MISS_B,
                    message,
                    now,
                    now.plusSeconds(7 * 24 * 3600L),
                    TimeUtil.toUtcDate(action.getTimestamp()).toString(),
                    meta
                ));
            }
        }
        return drafts;
    }

    List<NotificationDraft> evaluateDemandDrop(Action action,
                                               AggregationContext context) {
        List<NotificationDraft> drafts = new ArrayList<>();
        Instant timestamp = action.getTimestamp();
        for (String productId : context.productIds()) {
            ProductStatSnapshot snapshot = context.getProductStat(productId);
            if (snapshot == null) {
                continue;
            }
            double ewma = snapshot.ewmaBefore();
            double ewvar = snapshot.ewvarBefore();
            double z = calculateZScore(snapshot.qtySumAfter(), ewma, ewvar);
            if (Double.isNaN(z) || z >= rulesProperties.getZThresholdDrop()) {
                continue;
            }

            ObjectNode meta = objectMapper.createObjectNode();
            meta.put("productId", productId);
            meta.put("suggestedDiscount", 15);

            Instant visibleAt = TimeUtil.nextWeekdayAt(timestamp, DayOfWeek.MONDAY, 9);
            String periodKey = weekKey(timestamp);

            drafts.add(new NotificationDraft(
                action.getUserId(),
                ReasonCode.DEMAND_DROP,
                String.format(Locale.getDefault(),
                    "Спрос на %s снизился — акция на следующей неделе", productId),
                visibleAt,
                null,
                periodKey,
                meta
            ));
        }

        return drafts;
    }

    List<NotificationDraft> evaluateHabitBreak(Action action,
                                               AggregationContext context) {
        List<NotificationDraft> drafts = new ArrayList<>();
        Instant timestamp = action.getTimestamp();
        Instant threshold = TimeUtil.weekDayAt(timestamp, DayOfWeek.THURSDAY, 22);
        if (timestamp.isBefore(threshold)) {
            return drafts;
        }

        int minPurchases = rulesProperties.getHabit().getMinPurchases();
        Instant now = Instant.now();

        for (String productId : context.userProductIds()) {
            UserProductStatSnapshot snapshot = context.getUserProductStat(productId);
            if (snapshot == null) {
                continue;
            }
            int mask = snapshot.lastWeeksMask();
            boolean hasThisWeekPurchases = (mask & 0x1) == 0x1;
            int previousWeeksCount = Integer.bitCount((mask >> 1) & 0x7);
            if (hasThisWeekPurchases) {
                continue;
            }
            if (previousWeeksCount < minPurchases) {
                continue;
            }
            ObjectNode meta = objectMapper.createObjectNode();
            meta.put("productId", productId);
            meta.put("discount", 15);
            meta.put("window", "18:00-22:00");

            Instant visibleAt = TimeUtil.weekDayAt(timestamp, DayOfWeek.FRIDAY, 9);
            String periodKey = weekKey(timestamp);

            drafts.add(new NotificationDraft(
                action.getUserId(),
                ReasonCode.HABIT_BREAK_PRODUCT,
                String.format(Locale.getDefault(),
                    "Вы пропустили привычный вечерний %s — сегодня −15%%", productId),
                visibleAt,
                now.plus(14, java.time.temporal.ChronoUnit.DAYS),
                periodKey,
                meta
            ));
        }

        return drafts;
    }

    private double calculateZScore(double observed, double ewma, double ewvar) {
        double variance = ewvar + 1e-6;
        double std = Math.sqrt(variance);
        if (std == 0.0d) {
            return Double.NaN;
        }
        return (observed - ewma) / std;
    }

    private String weekKey(Instant instant) {
        var zdt = instant.atZone(ZoneOffset.UTC);
        int week = zdt.get(ISO_WEEK.weekOfWeekBasedYear());
        int year = zdt.get(ISO_WEEK.weekBasedYear());
        return String.format(Locale.getDefault(), "%d-W%02d", year, week);
    }
}

