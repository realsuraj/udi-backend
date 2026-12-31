package com.kiosk.backend;

import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;

@org.springframework.stereotype.Service
class HealthService implements HealthUseCase {
  private final JdbcTemplate database;

  HealthService(JdbcTemplate database) {
    this.database = database;
  }

  @Override
  public ResponseEntity<Void> health() {
    try {
      database.queryForObject("SELECT 1", Integer.class);
      return ResponseEntity.ok().build();
    } catch (DataAccessException unavailable) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
    }
  }
}
