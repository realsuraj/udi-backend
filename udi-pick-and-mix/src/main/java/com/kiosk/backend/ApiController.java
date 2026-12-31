package com.kiosk.backend;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.time.*;
import java.util.*;

import com.kiosk.backend.PromoterAccountUseCase.ProfileEdit;

@RestController @RequestMapping("/api/v1")
class ApiController {
  private final AuthenticationUseCase authenticationOperations;
  private final PromoterAccountUseCase promoterAccountOperations;
  private final SalesUseCase salesOperations;
  private final AttendanceUseCase attendanceOperations;
  private final CatalogUseCase catalogOperations;
  private final LocationUseCase locationOperations;

  ApiController(AuthenticationUseCase authenticationOperations,
      PromoterAccountUseCase promoterAccountOperations,
      SalesUseCase salesOperations,
      AttendanceUseCase attendanceOperations,
      CatalogUseCase catalogOperations,
      LocationUseCase locationOperations) {
    this.authenticationOperations = authenticationOperations;
    this.promoterAccountOperations = promoterAccountOperations;
    this.salesOperations = salesOperations;
    this.attendanceOperations = attendanceOperations;
    this.catalogOperations = catalogOperations;
    this.locationOperations = locationOperations;
  }

  @PostMapping("/auth/login")
  Map<String,Object> login(@RequestBody Map<String,String> body) {
    return authenticationOperations.login(body);
  }

  @PostMapping("/auth/refresh")
  Map<String,Object> refresh(@RequestBody Map<String,String> b) {
    return authenticationOperations.refresh(b);
  }

  @PostMapping("/auth/logout")
  Map<String,Object> logout(@RequestBody(required=false) Map<String,String> b) {
    return authenticationOperations.logout(b);
  }

  @PostMapping("/auth/change-password")
  Map<String,Object> change(HttpServletRequest r,@RequestBody Map<String,String>b) {
    return authenticationOperations.change((Principal) r.getAttribute("principal"), b);
  }

  @GetMapping("/products")
  List<Map<String,Object>> products(HttpServletRequest request) {
    return catalogOperations.products((Principal) request.getAttribute("principal"));
  }

  @GetMapping("/promoter/profile")
  Map<String,Object> profile(HttpServletRequest r) {
    return promoterAccountOperations.profile((Principal) r.getAttribute("principal"), r.getHeader("Authorization"));
  }

  @PostMapping("/promoter/kiosk-coordinate-requests")
  Map<String,String> requestKioskCoordinates(HttpServletRequest request,@RequestBody PromoterCoordinateRequests.Submission submission) {
    return promoterAccountOperations.requestKioskCoordinates((Principal) request.getAttribute("principal"), submission);
  }

  @PatchMapping("/promoter/profile")
  Map<String,Object> editOwnProfile(HttpServletRequest request,@RequestBody ProfileEdit edit) {
    return promoterAccountOperations.editOwnProfile((Principal) request.getAttribute("principal"), edit, request.getHeader("Authorization"));
  }

  @GetMapping("/promoter/dashboard")
  Map<String,Object> dashboard(HttpServletRequest r) {
    return salesOperations.dashboard((Principal) r.getAttribute("principal"));
  }

  @GetMapping("/promoter/sales")
  List<Map<String,Object>> promoterSales(HttpServletRequest r) {
    return salesOperations.promoterSales((Principal) r.getAttribute("principal"));
  }

  @PostMapping("/sales")
  Map<String,Object> createSale(HttpServletRequest r,@RequestHeader(value="Idempotency-Key",required=false) String key,@RequestBody Map<String,Object> body) {
    return salesOperations.createSale((Principal) r.getAttribute("principal"), key, body);
  }

  @GetMapping("/promoter/attendance/today")
  Map<String,Object> today(HttpServletRequest r) {
    return attendanceOperations.today((Principal) r.getAttribute("principal"));
  }

  @GetMapping("/promoter/attendance/history")
  List<Map<String,Object>> attendanceHistory(HttpServletRequest r) {
    return attendanceOperations.attendanceHistory((Principal) r.getAttribute("principal"));
  }

  @GetMapping("/promoter/attendance/resets")
  Map<String,String> attendanceResets(HttpServletRequest r) {
    return attendanceOperations.attendanceResets((Principal) r.getAttribute("principal"));
  }

  @GetMapping("/promoter/targets")
  List<Map<String,Object>> targets(HttpServletRequest r) {
    return attendanceOperations.targets((Principal) r.getAttribute("principal"));
  }

  @PostMapping("/promoter/location-events/batch")
  List<Map<String,Object>> events(HttpServletRequest r,@RequestBody Map<String,List<Map<String,Object>>> body) {
    return attendanceOperations.events((Principal) r.getAttribute("principal"), body);
  }

  @PostMapping("/promoter/location-events/punch-times")
  Map<String,Integer> savePunchTimes(
      HttpServletRequest request,@RequestBody Map<String,List<Map<String,Object>>> body) {
    return attendanceOperations.savePunchTimes((Principal) request.getAttribute("principal"), body);
  }

  @PostMapping("/promoter/location-status")
  Map<String,Object> locationStatus(HttpServletRequest r,@RequestBody Map<String,String>b) {
    return attendanceOperations.locationStatus((Principal) r.getAttribute("principal"), b);
  }

  @PostMapping({"/promoter/punches","/promoter/punch-outs"})
  List<String> savePunches(
      HttpServletRequest request,@RequestBody Map<String,List<Map<String,String>>> body) {
    return attendanceOperations.savePunches((Principal) request.getAttribute("principal"), body);
  }

  @GetMapping("/admin/inventory-management/snapshot")
  Map<String,Object> inventorySnapshot(HttpServletRequest request) {
    return catalogOperations.inventorySnapshot((Principal) request.getAttribute("principal"));
  }

  @GetMapping("/admin/inventory-dashboard/snapshot")
  Map<String,Object> inventoryDashboardSnapshot(HttpServletRequest request) {
    return catalogOperations.inventoryDashboardSnapshot((Principal) request.getAttribute("principal"));
  }

  @GetMapping("/admin/products")
  List<Map<String,Object>> productsForAdmin(HttpServletRequest request) {
    return catalogOperations.productsForAdmin((Principal) request.getAttribute("principal"));
  }

  @GetMapping("/admin/locations")
  List<Map<String,Object>> locations(HttpServletRequest request) {
    return locationOperations.locations((Principal) request.getAttribute("principal"));
  }

  @GetMapping("/admin/promoters")
  List<Map<String,Object>> promoters(HttpServletRequest request) {
    return promoterAccountOperations.promoters((Principal) request.getAttribute("principal"));
  }

  @GetMapping("/admin/sales")
  List<Map<String,Object>> sales(HttpServletRequest request) {
    return salesOperations.sales((Principal) request.getAttribute("principal"));
  }

  @DeleteMapping("/admin/sales/{id}")
  void deleteSale(HttpServletRequest request,@PathVariable String id) {
    salesOperations.deleteSale((Principal) request.getAttribute("principal"), id);
  }

  @PatchMapping("/admin/sales/{id}")
  void editSale(HttpServletRequest request,@PathVariable String id,@RequestBody SaleEdits.Draft draft) {
    salesOperations.editSale((Principal) request.getAttribute("principal"), id, draft);
  }

  @GetMapping("/admin/attendance")
  List<Map<String,Object>> adminPresence(HttpServletRequest request,
      @RequestParam(required=false) @org.springframework.format.annotation.DateTimeFormat(iso=org.springframework.format.annotation.DateTimeFormat.ISO.DATE) LocalDate from,
      @RequestParam(required=false) @org.springframework.format.annotation.DateTimeFormat(iso=org.springframework.format.annotation.DateTimeFormat.ISO.DATE) LocalDate to,
      @RequestParam(required=false) String promoterId) {
    return attendanceOperations.adminPresence((Principal) request.getAttribute("principal"), from, to, promoterId);
  }

  @GetMapping("/admin/kiosk-stock-history")
  Map<String,Object> kioskStockHistory(HttpServletRequest request, @RequestParam String productId,
      @RequestParam String locationId,
      @RequestParam @org.springframework.format.annotation.DateTimeFormat(iso=org.springframework.format.annotation.DateTimeFormat.ISO.DATE) LocalDate from,
      @RequestParam @org.springframework.format.annotation.DateTimeFormat(iso=org.springframework.format.annotation.DateTimeFormat.ISO.DATE) LocalDate to) {
    return catalogOperations.kioskStockHistory((Principal) request.getAttribute("principal"), productId, locationId, from, to);
  }

  @GetMapping("/admin/attendance/{promoterId}/{day}")
  Map<String,Object> attendanceDetails(HttpServletRequest request,@PathVariable String promoterId,
      @PathVariable @org.springframework.format.annotation.DateTimeFormat(iso=org.springframework.format.annotation.DateTimeFormat.ISO.DATE) LocalDate day) {
    return attendanceOperations.attendanceDetails((Principal) request.getAttribute("principal"), promoterId, day);
  }

  @DeleteMapping("/admin/attendance/{promoterId}/{day}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void deleteAttendance(HttpServletRequest request,@PathVariable String promoterId,
      @PathVariable @org.springframework.format.annotation.DateTimeFormat(iso=org.springframework.format.annotation.DateTimeFormat.ISO.DATE) LocalDate day) {
    attendanceOperations.deleteAttendance((Principal) request.getAttribute("principal"), promoterId, day);
  }

  @PostMapping("/admin/products")
  Map<String,Object> addProduct(HttpServletRequest request,@RequestBody Map<String,Object> body) {
    return catalogOperations.addProduct((Principal) request.getAttribute("principal"), body);
  }

  @PatchMapping("/admin/products/{id}")
  Map<String,Object> editProduct(HttpServletRequest request,@PathVariable String id,@RequestBody Map<String,Object> body) {
    return catalogOperations.editProduct((Principal) request.getAttribute("principal"), id, body);
  }

  @PatchMapping("/admin/products/{id}/stock")
  Map<String,Object> editProductStock(HttpServletRequest request,@PathVariable String id,@RequestBody Map<String,Object> body) {
    return catalogOperations.editProductStock((Principal) request.getAttribute("principal"), id, body);
  }

  @PostMapping("/admin/products/{id}/physical-count")
  Map<String,Object> recordPhysicalCount(HttpServletRequest request, @PathVariable String id, @RequestBody Map<String,Object> body) {
    return catalogOperations.recordPhysicalCount((Principal) request.getAttribute("principal"), id, body);
  }

  @PatchMapping("/admin/products/{id}/minimum-stock")
  Map<String,Object> editProductMinimumStock(HttpServletRequest request,@PathVariable String id,@RequestBody Map<String,Object> body) {
    return catalogOperations.editProductMinimumStock((Principal) request.getAttribute("principal"), id, body);
  }

  @DeleteMapping("/admin/products/{id}")
  void delProduct(HttpServletRequest request,@PathVariable String id) {
    catalogOperations.delProduct((Principal) request.getAttribute("principal"), id);
  }

  @PostMapping("/admin/locations")
  Map<String,Object> addLocation(HttpServletRequest request,@RequestBody Map<String,Object> body) {
    return locationOperations.addLocation((Principal) request.getAttribute("principal"), body);
  }

  @PatchMapping("/admin/locations/{id}")
  Map<String,Object> editLocation(HttpServletRequest request,@PathVariable String id,@RequestBody Map<String,Object> body) {
    return locationOperations.editLocation((Principal) request.getAttribute("principal"), id, body);
  }

  @DeleteMapping("/admin/locations/{id}")
  void deleteLocation(HttpServletRequest request, @PathVariable String id) {
    locationOperations.deleteLocation((Principal) request.getAttribute("principal"), id);
  }

  @PostMapping("/admin/promoters")
  Map<String,Object> addPromoter(HttpServletRequest request,@RequestBody Map<String,Object> body) {
    return promoterAccountOperations.addPromoter((Principal) request.getAttribute("principal"), body);
  }

  @PatchMapping("/admin/promoters/{id}")
  Map<String,Object> editPromoter(HttpServletRequest request,@PathVariable String id,@RequestBody Map<String,Object> body) {
    return promoterAccountOperations.editPromoter((Principal) request.getAttribute("principal"), id, body);
  }

  @PatchMapping("/admin/promoters/{id}/kiosk-coordinate-requests/{requestId}")
  Map<String,String> reviewKioskCoordinates(HttpServletRequest request,@PathVariable String id,@PathVariable String requestId,
      @RequestBody PromoterCoordinateRequests.Review review) {
    return promoterAccountOperations.reviewKioskCoordinates((Principal) request.getAttribute("principal"), id, requestId, review);
  }

  @PatchMapping("/admin/promoters/{id}/password")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void setPromoterPassword(HttpServletRequest request, @PathVariable String id, @RequestBody Map<String,Object> body) {
    promoterAccountOperations.setPromoterPassword((Principal) request.getAttribute("principal"), id, body);
  }

  @DeleteMapping("/admin/promoters/{id}")
  void delPromoter(HttpServletRequest request, @PathVariable String id) {
    promoterAccountOperations.delPromoter((Principal) request.getAttribute("principal"), id);
  }
}
