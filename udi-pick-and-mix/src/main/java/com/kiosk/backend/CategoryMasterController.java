package com.kiosk.backend;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;
import java.util.Objects;

@RestController
@RequestMapping("/api/v1/admin/categories")
class CategoryMasterController {
  private final CategoryUseCase categories;
  private final AuditPort audit;

  CategoryMasterController(CategoryUseCase categories, AuditPort audit) { this.categories = categories; this.audit = audit; }

  private Principal requireAdmin(HttpServletRequest request) {
    if (!(request.getAttribute("principal") instanceof Principal principal) || !AccessRoles.isInventoryManager(principal.role()))
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Insufficient role");
    return principal;
  }

  @GetMapping
  List<Map<String, Object>> list(HttpServletRequest request) {
    requireAdmin(request);
    return categories.list();
  }

  @Transactional @PostMapping
  Map<String, Object> create(HttpServletRequest request, @RequestBody Map<String, Object> body) {
    Principal actor = requireAdmin(request);
    var category = categories.create(Objects.toString(body.get("name"), ""));
    String name = category.get("name").toString();
    audit.change(actor, AuditEvents.Action.CREATE, AuditEvents.Resource.CATEGORY, category.get("id").toString(), name,
        Map.of(), Map.of("name", name), Map.of());
    return category;
  }
}
