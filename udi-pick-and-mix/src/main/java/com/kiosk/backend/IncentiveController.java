package com.kiosk.backend;

import jakarta.servlet.http.HttpServletRequest;
import java.time.LocalDate;
import java.util.*;
import org.springframework.web.bind.annotation.*;

import com.kiosk.backend.IncentiveUseCase.*;

@RestController
@RequestMapping("/api/v1")
class IncentiveController {
  private final IncentiveUseCase operations;

  IncentiveController(IncentiveUseCase operations) {
    this.operations = operations;
  }

  @GetMapping("/admin/incentives")
  Map<String,Object> list(HttpServletRequest request) {
    return operations.list((Principal) request.getAttribute("principal"));
  }

  @PostMapping("/admin/incentives")
  Map<String,String> create(HttpServletRequest request,@RequestBody Rule rule) {
    return operations.create((Principal) request.getAttribute("principal"), rule);
  }

  @PatchMapping("/admin/incentives/{id}")
  Map<String,String> edit(HttpServletRequest request,@PathVariable String id,@RequestBody Rule rule) {
    return operations.edit((Principal) request.getAttribute("principal"), id, rule);
  }

  @PatchMapping("/admin/incentives/{id}/status")
  void status(HttpServletRequest request,@PathVariable String id,@RequestBody Activation activation) {
    operations.status((Principal) request.getAttribute("principal"), id, activation);
  }

  @PatchMapping("/admin/incentives/{id}/end")
  void end(HttpServletRequest request,@PathVariable String id,@RequestBody Map<String,LocalDate> body) {
    operations.end((Principal) request.getAttribute("principal"), id, body);
  }

  @PatchMapping("/admin/incentives/earnings/{assignment}/{period}")
  void payment(HttpServletRequest request,@PathVariable String assignment,@PathVariable LocalDate period,@RequestBody Map<String,String> body) {
    operations.payment((Principal) request.getAttribute("principal"), assignment, period, body);
  }

  @PatchMapping("/admin/incentives/adjustments/{id}")
  void payAdjustment(HttpServletRequest request,@PathVariable long id) {
    operations.payAdjustment((Principal) request.getAttribute("principal"), id);
  }

  @GetMapping("/promoter/incentives")
  List<Map<String,Object>> promoter(HttpServletRequest request) {
    return operations.promoter((Principal) request.getAttribute("principal"));
  }

  @GetMapping("/promoter/incentives/summary")
  Map<String,Object> promoterSummary(HttpServletRequest request) {
    return operations.promoterSummary((Principal) request.getAttribute("principal"));
  }
}
