package com.example.smartpromo.api;

import com.example.smartpromo.service.ActionService;
import com.example.smartpromo.service.dto.ActionRequest;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/actions")
public class ActionController {

    private final ActionService actionService;

    public ActionController(ActionService actionService) {
        this.actionService = actionService;
    }

    @PostMapping
    public ResponseEntity<Map<String, String>> save(@Valid @RequestBody ActionRequest request) {
        actionService.save(request);
        return ResponseEntity.accepted().body(Map.of("status", "ok"));
    }
}

