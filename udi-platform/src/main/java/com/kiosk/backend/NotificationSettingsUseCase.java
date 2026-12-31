package com.kiosk.backend;

import java.util.Map;

interface NotificationSettingsUseCase {
  record Preferences(String salesEmail, boolean dailySales, boolean weeklySales, boolean monthlySales,
      String stockEmail, boolean stockAlerts, int revision) {
    Map<String, ?> auditFields() {
      return Map.of("salesEmail", salesEmail, "dailySales", dailySales, "weeklySales", weeklySales,
          "monthlySales", monthlySales, "stockEmail", stockEmail, "stockAlerts", stockAlerts);
    }
  }
  record Settings(Preferences preferences, boolean mailConfigured) {}
  record Update(String salesEmail, Boolean dailySales, Boolean weeklySales, Boolean monthlySales,
      String stockEmail, Boolean stockAlerts, Integer revision) {}

  Settings read(Principal request);
  Settings update(Principal request, Update update);
}
