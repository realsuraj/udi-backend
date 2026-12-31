package com.kiosk.backend;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

import com.kiosk.backend.BackOfficeInventoryUseCase.*;

@RestController
@RequestMapping("/api/v1/admin/back-office-inventory")
class BackOfficeInventoryController {
  private final BackOfficeInventoryUseCase operations;

  BackOfficeInventoryController(BackOfficeInventoryUseCase operations) {
    this.operations = operations;
  }

  @GetMapping
  Map<String, Object> inventory(HttpServletRequest request) {
    return operations.inventory((Principal) request.getAttribute("principal"));
  }

  @PutMapping("/products/{productId}/box-size")
  void setBoxSize(HttpServletRequest request, @PathVariable String productId, @RequestBody BoxSize body) {
    operations.setBoxSize((Principal) request.getAttribute("principal"), productId, body);
  }

  @PutMapping("/locations/{locationId}/products/{productId}/stock")
  void setStock(HttpServletRequest request, @PathVariable String locationId, @PathVariable String productId,
      @RequestBody BoxStock body) {
    operations.setStock((Principal) request.getAttribute("principal"), locationId, productId, body);
  }

  @PostMapping("/transfers")
  Map<String, Integer> transfer(HttpServletRequest request, @RequestBody Transfer body) {
    return operations.transfer((Principal) request.getAttribute("principal"), body);
  }
}
