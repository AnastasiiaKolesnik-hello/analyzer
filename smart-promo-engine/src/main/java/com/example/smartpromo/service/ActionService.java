package com.example.smartpromo.service;

import com.example.smartpromo.domain.Action;
import com.example.smartpromo.repo.ActionRepository;
import com.example.smartpromo.service.AggregatesUpdater.AggregationContext;
import com.example.smartpromo.service.dto.ActionRequest;
import com.example.smartpromo.service.dto.PurchaseItem;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.transaction.Transactional;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Service
public class ActionService {

    private final ActionRepository actionRepository;
    private final AggregatesUpdater aggregatesUpdater;
    private final RuleEvaluator ruleEvaluator;
    private final NotificationService notificationService;
    private final ObjectMapper objectMapper;

    public ActionService(ActionRepository actionRepository,
                         AggregatesUpdater aggregatesUpdater,
                         RuleEvaluator ruleEvaluator,
                         NotificationService notificationService,
                         ObjectMapper objectMapper) {
        this.actionRepository = actionRepository;
        this.aggregatesUpdater = aggregatesUpdater;
        this.ruleEvaluator = ruleEvaluator;
        this.notificationService = notificationService;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public void save(ActionRequest request) {
        List<PurchaseItem> items = extractItems(request);
        JsonNode payloadNode = request.getPayload() != null
            ? objectMapper.valueToTree(request.getPayload())
            : objectMapper.createObjectNode();

        Action action = new Action(
            UUID.randomUUID(),
            request.getUserId(),
            request.getActionType(),
            normalizeTimestamp(request.getTimestamp()),
            payloadNode
        );

        actionRepository.save(action);

        AggregationContext aggregationContext = aggregatesUpdater.apply(action, items);
        notificationService.emit(ruleEvaluator.evaluate(action, items, aggregationContext));
    }

    private Instant normalizeTimestamp(Instant timestamp) {
        return timestamp == null ? Instant.now() : timestamp;
    }

    private List<PurchaseItem> extractItems(ActionRequest request) {
        if (request.getPayload() == null || request.getPayload().getItems() == null) {
            return List.of();
        }
        List<PurchaseItem> items = new ArrayList<>();
        for (ActionRequest.Item item : request.getPayload().getItems()) {
            items.add(new PurchaseItem(
                item.getProductId(),
                item.getQty(),
                item.getPrice()
            ));
        }
        return items;
    }
}

