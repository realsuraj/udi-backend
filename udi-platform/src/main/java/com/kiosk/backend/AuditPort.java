package com.kiosk.backend;

import java.util.*;
import java.time.OffsetDateTime;

interface AuditPort {
  Map<String, Object> export(Principal actor, AuditEvents.Filter filter);
  void change(Principal actor, AuditEvents.Action action, AuditEvents.Resource resource, String id, String label,
      Map<String, ?> before, Map<String, ?> after, Map<String, ?> details);
  void record(Principal actor, AuditEvents.Action action, AuditEvents.Resource resource, String id, String label, Map<String, ?> details);
  void inventoryCount(Principal actor, String submissionId, String id, String label, AuditEvents.Change change, Map<String, ?> details);
  Optional<AuditEvents.Event> inventorySubmission(Principal actor, String submissionId);
  void rejectedImport(Principal actor, String filename, Map<String, ?> details);
  AuditEvents.Page page(AuditEvents.Filter filter, Long before, int limit);
  List<AuditEvents.InventoryActivity> inventoryActivity(OffsetDateTime from, OffsetDateTime to, OffsetDateTime previousFrom);
  AuditEvents.Page inventoryPage(OffsetDateTime from, OffsetDateTime to, String actorId, String productId, Long before, int limit);
  AuditEvents.Event detail(long id);
}
