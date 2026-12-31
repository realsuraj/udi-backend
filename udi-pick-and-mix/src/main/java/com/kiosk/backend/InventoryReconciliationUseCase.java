package com.kiosk.backend;

import java.time.*;
import java.util.*;

interface InventoryReconciliationUseCase {
  record Tally(int expected, int physical, int variance, String actor, OffsetDateTime at) {}
  record Row(String productId, String name, String sku, long opening, long inward, long salesOutward,
      long reversals, long adjustments, long expectedClosing, long tallyAdjustment, long systemClosing,
      long unexplainedDifference, long countEvents, long countVariances, Tally latestTally, Tally previousTally, boolean recorded) {}
  record EarlierSale(String productId, String name, String sku, long units, long pieces) {}
  record Report(LocalDate date, LocalDate from, LocalDate to, OffsetDateTime trackingStartedAt, boolean available,
      boolean partial, List<Row> rows, List<EarlierSale> earlierSales) {}
  record Closing(String locationId, String productId, int stock) {}

  List<Closing> closing(Principal request, LocalDate date);
  Report report(Principal request, LocalDate date, LocalDate from, LocalDate to, String locationId);
  Report managerReport(Principal request, LocalDate date, LocalDate from, LocalDate to, String locationId);
}
