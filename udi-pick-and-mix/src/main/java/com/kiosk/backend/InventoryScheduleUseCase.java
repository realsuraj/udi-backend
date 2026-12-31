package com.kiosk.backend;

import java.util.Map;

interface InventoryScheduleUseCase {
  record Update(String frequency, Integer weekday, Integer monthDay) {}

  Map<String, Object> get(Principal request);
  Map<String, Object> save(Principal request, Update body);
}
