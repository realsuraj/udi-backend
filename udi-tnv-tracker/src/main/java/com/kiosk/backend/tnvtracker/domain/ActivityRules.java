package com.kiosk.backend.tnvtracker.domain;

import java.time.LocalDate;
import java.util.Set;

public final class ActivityRules {
  private static final Set<String> TRAVEL = Set.of("Planned", "Completed", "Cancelled");
  private static final Set<String> VISIBILITY = Set.of("Planned", "Live", "Completed", "Not executed");

  private ActivityRules() {}

  public static void validate(boolean travel, String status, LocalDate start, LocalDate end) {
    if (status == null || !(travel ? TRAVEL : VISIBILITY).contains(status))
      throw new IllegalArgumentException("Choose a valid status.");
    if (start == null || end == null || start.getYear() < 1900 || end.getYear() > 9999 || end.isBefore(start))
      throw new IllegalArgumentException("Check the start and end dates.");
  }
}
