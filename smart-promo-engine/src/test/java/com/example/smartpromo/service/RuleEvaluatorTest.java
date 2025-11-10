package com.example.smartpromo.service;

import com.example.smartpromo.config.RulesProperties;
import com.example.smartpromo.domain.Action;
import com.example.smartpromo.domain.ReasonCode;
import com.example.smartpromo.service.AggregatesUpdater.AggregationContext;
import com.example.smartpromo.service.AggregatesUpdater.LiftCandidate;
import com.example.smartpromo.service.AggregatesUpdater.ProductStatSnapshot;
import com.example.smartpromo.service.AggregatesUpdater.UserProductStatSnapshot;
import com.example.smartpromo.service.dto.PurchaseItem;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class RuleEvaluatorTest {

    private RuleEvaluator evaluator;
    private RulesProperties properties;

    @BeforeEach
    void setUp() {
        properties = new RulesProperties();
        properties.setLiftThreshold(1.5);
        properties.setEwmaAlpha(0.3);
        properties.setZThresholdDrop(-1.5);
        RulesProperties.HabitProperties habit = new RulesProperties.HabitProperties();
        habit.setMinPurchases(3);
        habit.setWindowStartHour(18);
        habit.setWindowEndHour(22);
        properties.setHabit(habit);

        evaluator = new RuleEvaluator(properties, new ObjectMapper());
    }

    @Test
    void liftRuleTriggersWhenLiftHighAndProductMissing() {
        UUID userId = UUID.randomUUID();
        Action action = new Action(UUID.randomUUID(), userId, "PURCHASE", Instant.parse("2025-11-07T12:30:00Z"), null);
        AggregationContext context = AggregationContext.create();
        context.putLiftCandidates("MOZZARELLA", List.of(new LiftCandidate("TOMATO", 1.6)));

        List<NotificationDraft> drafts = evaluator.evaluateLift(
            action,
            List.of(new PurchaseItem("MOZZARELLA", 1, BigDecimal.valueOf(3.49))),
            context
        );

        assertThat(drafts).hasSize(1);
        NotificationDraft draft = drafts.get(0);
        assertThat(draft.getReasonCode()).isEqualTo(ReasonCode.BUNDLE_MISS_B);
        assertThat(draft.getMeta().get("productB").asText()).isEqualTo("TOMATO");
    }

    @Test
    void liftRuleSkipsWhenProductAlreadyInCart() {
        UUID userId = UUID.randomUUID();
        Action action = new Action(UUID.randomUUID(), userId, "PURCHASE", Instant.now(), null);
        AggregationContext context = AggregationContext.create();
        context.putLiftCandidates("MOZZARELLA", List.of(new LiftCandidate("TOMATO", 1.6)));

        List<NotificationDraft> drafts = evaluator.evaluateLift(
            action,
            List.of(
                new PurchaseItem("MOZZARELLA", 1, BigDecimal.TEN),
                new PurchaseItem("TOMATO", 2, BigDecimal.ONE)
            ),
            context
        );

        assertThat(drafts).isEmpty();
    }

    @Test
    void demandDropRuleTriggersOnNegativeZScore() {
        UUID userId = UUID.randomUUID();
        Instant timestamp = Instant.parse("2025-11-07T12:30:00Z");
        Action action = new Action(UUID.randomUUID(), userId, "PURCHASE", timestamp, null);
        AggregationContext context = AggregationContext.create();
        context.putProductStat("TOMATO", new ProductStatSnapshot(
            LocalDate.ofInstant(timestamp, ZoneOffset.UTC),
            2,
            10.0d,
            4.0d
        ));

        List<NotificationDraft> drafts = evaluator.evaluateDemandDrop(action, context);

        assertThat(drafts).hasSize(1);
        NotificationDraft draft = drafts.get(0);
        assertThat(draft.getReasonCode()).isEqualTo(ReasonCode.DEMAND_DROP);
        assertThat(draft.getMeta().get("productId").asText()).isEqualTo("TOMATO");
    }

    @Test
    void habitBreakRuleTriggersAfterThursdayIfNoCurrentWeekPurchases() {
        UUID userId = UUID.randomUUID();
        Instant timestamp = Instant.parse("2025-11-07T12:00:00Z"); // Friday
        Action action = new Action(UUID.randomUUID(), userId, "PURCHASE", timestamp, null);
        AggregationContext context = AggregationContext.create();
        context.putUserProductStat("TOMATO", new UserProductStatSnapshot(
            new int[7],
            new int[24],
            0b1110,
            timestamp.minusSeconds(7 * 24 * 3600L)
        ));

        List<NotificationDraft> drafts = evaluator.evaluateHabitBreak(action, context);

        assertThat(drafts).hasSize(1);
        NotificationDraft draft = drafts.get(0);
        assertThat(draft.getReasonCode()).isEqualTo(ReasonCode.HABIT_BREAK_PRODUCT);
        assertThat(draft.getMeta().get("productId").asText()).isEqualTo("TOMATO");
    }
}

