package com.kiosk.backend;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import org.springframework.web.bind.annotation.*;

import com.kiosk.backend.InventoryScheduleUseCase.*;

@RestController
@RequestMapping("/api/v1/admin/settings/inventory-schedule")
class InventoryScheduleController {
  private final InventoryScheduleUseCase operations;

  InventoryScheduleController(InventoryScheduleUseCase operations) {
    this.operations = operations;
  }

  @GetMapping
  Map<String, Object> get(HttpServletRequest request) {
    return operations.get((Principal) request.getAttribute("principal"));
  }

  @PutMapping
  Map<String, Object> save(HttpServletRequest request, @RequestBody Update body) {
    return operations.save((Principal) request.getAttribute("principal"), body);
  }
}
