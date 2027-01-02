package com.kiosk.backend;

import java.time.*;
import java.time.temporal.TemporalAdjusters;
import java.util.Set;

record PhotoPolicy(String frequency, Integer weekday, Integer monthDay, Integer days) {
  private static final ZoneId ZONE = ZoneId.of("Asia/Kolkata");

  PhotoPolicy {
    // Older admin clients send only the rolling day count.
    if (frequency == null && days != null) frequency = "CUSTOM";
    if (weekday == null && !"WEEKLY".equals(frequency)) weekday = 1;
    if (monthDay == null && !"MONTHLY".equals(frequency)) monthDay = 1;
    if (days == null && !"CUSTOM".equals(frequency)) days = 30;
  }

  boolean valid() {
    return frequency != null && Set.of("DAILY","WEEKLY","MONTHLY","CUSTOM").contains(frequency)
        && weekday != null && weekday >= 1 && weekday <= 7
        && monthDay != null && monthDay >= 1 && monthDay <= 31
        && days != null && days >= 1 && days <= 3650;
  }

  private LocalDate boundary(YearMonth month) {
    return month.atDay(Math.min(monthDay,month.lengthOfMonth()));
  }

  Instant cutoff(Instant now) {
    if (frequency.equals("CUSTOM")) return now.minus(Duration.ofDays(days));
    var today = now.atZone(ZONE).toLocalDate();
    var month = YearMonth.from(today);
    LocalDate start = switch (frequency) {
      case "WEEKLY" -> today.with(TemporalAdjusters.previousOrSame(DayOfWeek.of(weekday)));
      case "MONTHLY" -> boundary(month).isAfter(today) ? boundary(month.minusMonths(1)) : boundary(month);
      default -> today;
    };
    return start.atStartOfDay(ZONE).toInstant();
  }

  Instant nextExpiry(Instant now) {
    var start = cutoff(now).atZone(ZONE).toLocalDate();
    LocalDate next = switch (frequency) {
      case "WEEKLY" -> start.plusWeeks(1);
      case "MONTHLY" -> boundary(YearMonth.from(start).plusMonths(1));
      case "DAILY" -> start.plusDays(1);
      default -> throw new IllegalStateException("Rolling expiry depends on upload time");
    };
    return next.atStartOfDay(ZONE).toInstant();
  }
}
