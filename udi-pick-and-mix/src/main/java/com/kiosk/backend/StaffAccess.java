package com.kiosk.backend;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import java.util.function.Predicate;

final class StaffAccess {
  private StaffAccess() {}

  static Principal requireStaff(Principal principal, Predicate<String> allowed) {
    if (principal == null || !allowed.test(principal.role()))
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Insufficient role");
    return principal;
  }

  static Principal require(Principal principal, String role) {
    return requireStaff(principal, "ADMIN".equals(role) ? AccessRoles::isAdmin : role::equals);
  }
}
