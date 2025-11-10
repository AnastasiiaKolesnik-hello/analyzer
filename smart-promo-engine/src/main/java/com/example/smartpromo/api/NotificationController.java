package com.example.smartpromo.api;

import com.example.smartpromo.service.NotificationService;
import com.example.smartpromo.service.dto.NotificationView;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
public class NotificationController {

    private final NotificationService notificationService;

    public NotificationController(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @GetMapping("/notifications")
    public List<NotificationView> list(@RequestParam(name = "userId", required = false) UUID userId,
                                       @RequestParam(name = "onlyVisible", defaultValue = "true") boolean onlyVisible) {
        return notificationService.listNotifications(userId, onlyVisible);
    }
}

