package com.kiosk.backend;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;

import java.time.*;
import java.util.*;

import com.kiosk.backend.InventoryReconciliationUseCase.*;

@RestController
@RequestMapping("/api/v1/admin")
class InventoryReconciliationController {
  private final InventoryReconciliationUseCase operations;

  InventoryReconciliationController(InventoryReconciliationUseCase operations) {
    this.operations = operations;
  }

  @GetMapping("/kiosk-stock-closing")
  List<Closing> closing(HttpServletRequest request, @RequestParam LocalDate date) {
    return operations.closing((Principal) request.getAttribute("principal"), date);
  }

  @GetMapping("/inventory-management/reconciliation")
  Report report(HttpServletRequest request, @RequestParam(required = false) LocalDate date,
      @RequestParam(required = false) LocalDate from, @RequestParam(required = false) LocalDate to, @RequestParam String locationId) {
    return operations.report((Principal) request.getAttribute("principal"), date, from, to, locationId);
  }

  @GetMapping("/inventory-dashboard/reconciliation")
  Report managerReport(HttpServletRequest request, @RequestParam(required = false) LocalDate date,
      @RequestParam(required = false) LocalDate from, @RequestParam(required = false) LocalDate to, @RequestParam String locationId) {
    return operations.managerReport((Principal) request.getAttribute("principal"), date, from, to, locationId);
  }
}
