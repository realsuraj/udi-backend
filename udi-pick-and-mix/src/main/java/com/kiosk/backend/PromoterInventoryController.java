package com.kiosk.backend;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

import com.kiosk.backend.PromoterInventoryUseCase.*;

@RestController
@RequestMapping("/api/v1")
class PromoterInventoryController {
  private final PromoterInventoryUseCase operations;

  PromoterInventoryController(PromoterInventoryUseCase operations) {
    this.operations = operations;
  }

  @GetMapping("/promoter/inventory")
  Map<String, Object> inventory(HttpServletRequest request, HttpServletResponse response) {
    response.setHeader("Cache-Control", "no-store");
    return operations.inventory((Principal) request.getAttribute("principal"));
  }

  @PutMapping("/promoter/inventory/products/{productId}")
  Map<String, Integer> submit(HttpServletRequest request, @PathVariable String productId, @RequestBody Count body) {
    return operations.submit((Principal) request.getAttribute("principal"), productId, body);
  }
}
