package com.kiosk.backend;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

interface PromoterBreaksUseCase {
  record BreakType(UUID id, String label, boolean active, boolean allowed, int durationMinutes) {}
  record BreakEntry(UUID id, String label, OffsetDateTime startedAt, OffsetDateTime endedAt, long durationSeconds,
                    Integer plannedMinutes) {}
  record BreakStatus(boolean punchSynced, List<BreakType> types, BreakEntry activeBreak) {}
  record StartBreak(String presenceId, UUID typeId, UUID requestId) {}
  record TypeSettings(String label, Boolean active, Integer durationMinutes) {}
  record PromoterTypeSettings(Boolean allowed) {}
  record ReportRow(String promoterId, String promoter, String employeeCode, String kiosk,
                   LocalDate workDate, String timezone, BreakEntry entry) {}

  BreakStatus status(Principal request, String presenceId);
  BreakStatus start(Principal request, StartBreak input);
  BreakStatus end(Principal request, UUID id);
  List<BreakType> adminTypes(Principal request, String promoterId);
  BreakType createType(Principal request, TypeSettings settings);
  BreakType updateType(Principal request, UUID id, TypeSettings settings);
  void configurePromoter(Principal request, String promoterId, UUID typeId, PromoterTypeSettings settings);
  List<ReportRow> report(Principal request, LocalDate from, LocalDate to, String promoterId);
}
