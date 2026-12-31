package com.kiosk.backend;

import org.springframework.web.bind.annotation.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import java.util.Map;

@RestController
@RequestMapping("/api/v1")
class TnvAccountController {
  private final AdminManagementUseCase accounts;
  TnvAccountController(AdminManagementUseCase accounts) { this.accounts = accounts; }

  @PostMapping("/auth/tnv-account-requests")
  Map<String,String> submit(@RequestBody AdminManagementUseCase.FieldRequest input) {
    return accounts.requestFieldAccount(input);
  }

  @GetMapping("/admin/tnv-account-requests")
  Map<String,Object> requests(@RequestAttribute Principal principal) {
    return accounts.fieldRequests(principal);
  }

  @PutMapping("/admin/tnv-account-requests/policy")
  void policy(@RequestAttribute Principal principal, @RequestBody Map<String,Object> body) {
    if (!(body.get("autoApprove") instanceof Boolean enabled))
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Choose an approval mode.");
    accounts.fieldPolicy(principal, enabled);
  }

  @PostMapping("/admin/tnv-account-requests/{id}/{decision:approve|reject}")
  void decide(@RequestAttribute Principal principal, @PathVariable String id, @PathVariable String decision) {
    accounts.decideFieldRequest(principal, id, decision.equals("approve"));
  }
}
