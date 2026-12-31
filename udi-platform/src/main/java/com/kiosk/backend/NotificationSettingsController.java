package com.kiosk.backend;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.bind.annotation.*;

import com.kiosk.backend.NotificationSettingsUseCase.*;

@RestController
@RequestMapping("/api/v1/admin/settings/notifications")
class NotificationSettingsController {
  private final NotificationSettingsUseCase operations;

  NotificationSettingsController(NotificationSettingsUseCase operations) {
    this.operations = operations;
  }

  @GetMapping
  Settings read(HttpServletRequest request, HttpServletResponse response) {
    response.setHeader("Cache-Control", "no-store");
    return operations.read((Principal) request.getAttribute("principal"));
  }

  @PutMapping
  Settings update(HttpServletRequest request, @RequestBody Update update) {
    return operations.update((Principal) request.getAttribute("principal"), update);
  }
}
