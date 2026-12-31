package com.kiosk.backend;

import java.time.LocalDate;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@org.springframework.stereotype.Service
class InventoryScheduleService implements InventoryScheduleUseCase {
  private final JdbcTemplate db;

  InventoryScheduleService(JdbcTemplate db) { this.db = db; }

  @Override
  public Map<String, Object> get(Principal request) {
    NotificationSettingsService.requireSuperAdmin(request);
    return InventorySchedule.read(db).view(LocalDate.now(InventorySchedule.ZONE));
  }

  @Override
  @Transactional
  public Map<String, Object> save(Principal request, Update body) {
    NotificationSettingsService.requireSuperAdmin(request);
    if (body.frequency() == null || !Set.of("DAILY", "WEEKLY", "MONTHLY").contains(body.frequency()) ||
        body.weekday() == null || body.weekday() < 1 || body.weekday() > 7 ||
        body.monthDay() == null || body.monthDay() < 1 || body.monthDay() > 31)
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Select a valid inventory update schedule.");
    db.update("UPDATE inventory_update_policy SET frequency=?,weekday=?,month_day=?,monday_only=? WHERE id=1",
        body.frequency(), body.weekday(), body.monthDay(), "WEEKLY".equals(body.frequency()) && body.weekday() == 1);
    return get(request);
  }
}
