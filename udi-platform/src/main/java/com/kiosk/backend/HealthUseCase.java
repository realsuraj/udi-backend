package com.kiosk.backend;

import org.springframework.http.ResponseEntity;

interface HealthUseCase {

  ResponseEntity<Void> health();
}
