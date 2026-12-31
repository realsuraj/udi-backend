package com.kiosk.backend;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.bind.annotation.*;

import com.kiosk.backend.NotificationSenderUseCase.*;

@RestController
@RequestMapping("/api/v1/admin/settings/notifications/sender")
class NotificationSenderController {
  private final NotificationSenderUseCase operations;

  NotificationSenderController(NotificationSenderUseCase operations) {
    this.operations = operations;
  }

  @GetMapping
  SenderSettings read(HttpServletRequest request, HttpServletResponse response) {
    response.setHeader("Cache-Control", "no-store");
    return operations.read((Principal) request.getAttribute("principal"));
  }

  @PutMapping
  SenderSettings update(HttpServletRequest request, HttpServletResponse response, @RequestBody Update update) {
    response.setHeader("Cache-Control", "no-store");
    return operations.update((Principal) request.getAttribute("principal"), update);
  }
}
