package com.example.smartpromo.repo;

import com.example.smartpromo.domain.Action;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface ActionRepository extends JpaRepository<Action, UUID> {
}

