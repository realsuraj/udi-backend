package com.kiosk.backend;

import java.io.*;
import java.time.LocalDate;
import java.util.*;

import java.util.concurrent.Semaphore;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

@org.springframework.stereotype.Service
class FinanceQueryService implements FinanceQueryUseCase {
  private final FinanceReadRepository repository;
  private final Semaphore exports = new Semaphore(2);

  FinanceQueryService(FinanceReadRepository repository) { this.repository = repository; }

  @Override
  public Entries entries(Criteria filters, Map<String, String> params, String cursor, int size) {
    if (size < 1 || size > 100)
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid finance page.");
    Cursor after = null;
    if (cursor != null && !cursor.isBlank()) {
      try {
        String[] parts = cursor.split("/", -1);
        if (parts.length != 2) throw new IllegalArgumentException();
        LocalDate date = LocalDate.parse(parts[0]);
        UUID id = UUID.fromString(parts[1]);
        after = new Cursor(date, id);
      } catch (IllegalArgumentException | java.time.DateTimeException error) {
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid finance cursor.");
      }
    }
    var rows = repository.entries(filters, params, after, size + 1);
    boolean hasMore = rows.size() > size;
    var visible = hasMore ? rows.subList(0, size) : rows;
    String nextCursor = null;
    if (hasMore) {
      var last = visible.get(visible.size() - 1);
      nextCursor = last.get("transaction_date") + "/" + last.get("entry_id");
    }
    return new Entries(visible, hasMore, nextCursor);
  }

  @Override
  public Dashboard dashboard(Criteria filters, String group) {
    Dimension dimension;
    try { dimension = Dimension.valueOf(group); }
    catch (IllegalArgumentException error) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown finance breakdown.");
    }
    var totals = Map.<String, Object>of();
    var months = new ArrayList<Map<String, Object>>();
    var breakdown = new ArrayList<Map<String, Object>>();
    for (var row : repository.aggregates(filters, dimension)) {
      switch (row.get("kind").toString()) {
        case "total" -> totals = row;
        case "month" -> months.add(row);
        case "group" -> breakdown.add(row);
        default -> throw new IllegalStateException("Unknown finance aggregate");
      }
    }
    months.sort(Comparator.comparing(row -> row.get("month").toString()));
    return new Dashboard(totals, months, breakdown);
  }

  @Override
  public void export(Criteria filters, Map<String, String> params, ExportTarget target) throws IOException {
    if (!exports.tryAcquire())
      throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Two exports are active. Retry shortly.");
    try {
      repository.export(filters, params, target);
    } finally {
      exports.release();
    }
  }
}
