package com.kiosk.backend;

import java.util.Map;

interface NotificationSenderUseCase {
  record SenderSettings(String provider, String email, boolean configured, int revision) {
    Map<String, ?> auditFields() { return Map.of("provider", provider, "email", email, "configured", configured); }
  }
  record Update(String provider, String email, String appPassword, Integer revision) {}

  SenderSettings read(Principal request);
  SenderSettings update(Principal request, Update update);
}
