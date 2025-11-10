package com.example.smartpromo.service;

import com.example.smartpromo.domain.Notification;
import com.example.smartpromo.domain.ReasonCode;
import com.example.smartpromo.repo.NotificationRepository;
import com.example.smartpromo.service.dto.NotificationView;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.transaction.Transactional;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
public class NotificationService {

    private final NotificationRepository notificationRepository;
    private final ObjectMapper objectMapper;

    public NotificationService(NotificationRepository notificationRepository, ObjectMapper objectMapper) {
        this.notificationRepository = notificationRepository;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public void emit(List<NotificationDraft> drafts) {
        if (drafts == null || drafts.isEmpty()) {
            return;
        }
        Instant now = Instant.now();
        for (NotificationDraft draft : drafts) {
            UUID userId = draft.getUserId();
            ReasonCode reason = draft.getReasonCode();
            String periodKey = draft.getPeriodKey();

            Optional<Notification> existingOpt = notificationRepository.findByUserIdAndReasonCodeAndPeriodKey(userId, reason, periodKey);
            if (existingOpt.isPresent()) {
                Notification existing = existingOpt.get();
                Instant cooldownUntil = existing.getCooldownUntil();
                if (cooldownUntil != null && cooldownUntil.isAfter(now)) {
                    continue;
                }
                updateFromDraft(existing, draft);
                notificationRepository.save(existing);
            } else {
                Notification notification = new Notification(
                    userId,
                    reason,
                    draft.getMessage(),
                    draft.getVisibleAt(),
                    draft.getCooldownUntil(),
                    periodKey,
                    draft.getMeta()
                );
                notificationRepository.save(notification);
            }
        }
    }

    private void updateFromDraft(Notification notification, NotificationDraft draft) {
        notification.setMessage(draft.getMessage());
        notification.setVisibleAt(draft.getVisibleAt());
        notification.setCooldownUntil(draft.getCooldownUntil());
        notification.setMeta(draft.getMeta());
        notification.setPeriodKey(draft.getPeriodKey());
    }

    @Transactional(Transactional.TxType.SUPPORTS)
    public List<NotificationView> listNotifications(UUID userId, boolean onlyVisible) {
        Instant now = Instant.now();
        List<Notification> notifications;
        if (userId != null) {
            notifications = onlyVisible
                ? notificationRepository.findByUserIdAndVisibleAtLessThanEqual(userId, now)
                : notificationRepository.findByUserId(userId);
        } else {
            notifications = onlyVisible
                ? notificationRepository.findByVisibleAtLessThanEqual(now)
                : notificationRepository.findAll();
        }
        List<NotificationView> views = new ArrayList<>();
        for (Notification notification : notifications) {
            views.add(toView(notification));
        }
        return views;
    }

    private NotificationView toView(Notification notification) {
        NotificationView view = new NotificationView();
        view.setId(notification.getId());
        view.setUserId(notification.getUserId());
        view.setReason(notification.getReasonCode().name());
        view.setMessage(notification.getMessage());
        view.setVisibleAt(notification.getVisibleAt());
        JsonNode meta = notification.getMeta();
        view.setMeta(meta != null ? meta.deepCopy() : objectMapper.createObjectNode());
        return view;
    }
}

