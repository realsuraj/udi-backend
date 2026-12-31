package com.kiosk.backend;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class HealthController {
  private final HealthUseCase operations;

  HealthController(HealthUseCase operations) {
    this.operations = operations;
  }

  @GetMapping("/healthz")
  ResponseEntity<Void> health() {
    return operations.health();
  }
}
