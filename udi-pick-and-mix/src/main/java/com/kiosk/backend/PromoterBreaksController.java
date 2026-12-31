package com.kiosk.backend;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.kiosk.backend.PromoterBreaksUseCase.*;

@RestController
@RequestMapping("/api/v1")
class PromoterBreaksController {
  private final PromoterBreaksUseCase operations;

  PromoterBreaksController(PromoterBreaksUseCase operations) {
    this.operations = operations;
  }

  @GetMapping("/promoter/breaks")
  BreakStatus status(HttpServletRequest request, @RequestParam String presenceId) {
    return operations.status((Principal) request.getAttribute("principal"), presenceId);
  }

  @PostMapping("/promoter/breaks")
  BreakStatus start(HttpServletRequest request, @RequestBody StartBreak input) {
    return operations.start((Principal) request.getAttribute("principal"), input);
  }

  @PostMapping("/promoter/breaks/{id}/end")
  BreakStatus end(HttpServletRequest request, @PathVariable UUID id) {
    return operations.end((Principal) request.getAttribute("principal"), id);
  }

  @GetMapping("/admin/break-types")
  List<BreakType> adminTypes(HttpServletRequest request, @RequestParam(required=false) String promoterId) {
    return operations.adminTypes((Principal) request.getAttribute("principal"), promoterId);
  }

  @PostMapping("/admin/break-types")
  BreakType createType(HttpServletRequest request, @RequestBody TypeSettings settings) {
    return operations.createType((Principal) request.getAttribute("principal"), settings);
  }

  @PutMapping("/admin/break-types/{id}")
  BreakType updateType(HttpServletRequest request, @PathVariable UUID id, @RequestBody TypeSettings settings) {
    return operations.updateType((Principal) request.getAttribute("principal"), id, settings);
  }

  @PutMapping("/admin/promoters/{promoterId}/break-types/{typeId}")
  void configurePromoter(HttpServletRequest request, @PathVariable String promoterId, @PathVariable UUID typeId,
                         @RequestBody PromoterTypeSettings settings) {
    operations.configurePromoter((Principal) request.getAttribute("principal"), promoterId, typeId, settings);
  }

  @GetMapping("/admin/breaks")
  List<ReportRow> report(HttpServletRequest request,
      @RequestParam @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) LocalDate from,
      @RequestParam @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) LocalDate to,
      @RequestParam(required=false) String promoterId) {
    return operations.report((Principal) request.getAttribute("principal"), from, to, promoterId);
  }
}
