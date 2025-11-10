package com.example.smartpromo.repo;

import com.example.smartpromo.domain.Notification;
import com.example.smartpromo.domain.ReasonCode;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface NotificationRepository extends JpaRepository<Notification, UUID> {

    List<Notification> findByUserId(UUID userId);

    List<Notification> findByUserIdAndVisibleAtLessThanEqual(UUID userId, Instant visibleAt);

    List<Notification> findByVisibleAtLessThanEqual(Instant visibleAt);

    Optional<Notification> findByUserIdAndReasonCodeAndPeriodKey(UUID userId, ReasonCode reasonCode, String periodKey);
}

