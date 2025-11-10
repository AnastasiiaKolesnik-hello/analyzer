package com.example.smartpromo.service;

import com.example.smartpromo.domain.ReasonCode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.time.Instant;
import java.util.UUID;

public class NotificationDraft {

    private final UUID userId;
    private final ReasonCode reasonCode;
    private final String message;
    private final Instant visibleAt;
    private final Instant cooldownUntil;
    private final String periodKey;
    private final ObjectNode meta;

    public NotificationDraft(UUID userId,
                             ReasonCode reasonCode,
                             String message,
                             Instant visibleAt,
                             Instant cooldownUntil,
                             String periodKey,
                             ObjectNode meta) {
        this.userId = userId;
        this.reasonCode = reasonCode;
        this.message = message;
        this.visibleAt = visibleAt;
        this.cooldownUntil = cooldownUntil;
        this.periodKey = periodKey;
        this.meta = meta;
    }

    public UUID getUserId() {
        return userId;
    }

    public ReasonCode getReasonCode() {
        return reasonCode;
    }

    public String getMessage() {
        return message;
    }

    public Instant getVisibleAt() {
        return visibleAt;
    }

    public Instant getCooldownUntil() {
        return cooldownUntil;
    }

    public String getPeriodKey() {
        return periodKey;
    }

    public ObjectNode getMeta() {
        return meta;
    }
}

