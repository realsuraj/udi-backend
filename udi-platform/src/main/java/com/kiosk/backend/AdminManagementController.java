package com.kiosk.backend;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import java.util.*;

import com.kiosk.backend.AdminManagementUseCase.*;

@RestController
@RequestMapping("/api/v1/admin/admins")
class AdminManagementController {
  private final AdminManagementUseCase operations;

  AdminManagementController(AdminManagementUseCase operations) {
    this.operations = operations;
  }

  @GetMapping
  List<Map<String,Object>> list(HttpServletRequest request) {
    return operations.list((Principal) request.getAttribute("principal"));
  }

  @GetMapping("/mobile-users")
  List<Map<String,Object>> mobileUsers(HttpServletRequest request) {
    return operations.mobileUsers((Principal) request.getAttribute("principal"));
  }

  @GetMapping("/field-users")
  List<Map<String,Object>> fieldUsers(HttpServletRequest request) {
    return operations.fieldUsers((Principal) request.getAttribute("principal"));
  }

  @PatchMapping({"/{id}/mobile-password", "/{id}/password"})
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void resetMobilePassword(HttpServletRequest request,@PathVariable String id,@RequestBody PasswordReset body) {
    operations.resetMobilePassword((Principal) request.getAttribute("principal"), id, body);
  }

  @PostMapping
  Map<String,Object> create(HttpServletRequest request,@RequestBody CreateAdmin body) {
    return operations.create((Principal) request.getAttribute("principal"), body);
  }

  @PatchMapping("/{id}")
  Map<String, Object> edit(HttpServletRequest request, @PathVariable String id, @RequestBody EditAdmin body) {
    return operations.edit((Principal) request.getAttribute("principal"), id, body);
  }
}
