package com.kiosk.backend;

import java.io.*;
import java.time.LocalDate;
import java.util.*;

interface FinanceQueryUseCase {
  record Dashboard(Map<String, Object> totals, List<Map<String, Object>> months, List<Map<String, Object>> breakdown) {}

  record Entries(List<Map<String, Object>> rows, boolean hasMore, String nextCursor) {}

  record Criteria(LocalDate from, LocalDate to, String brand, String city, String region, String state) {}
  record Cursor(LocalDate date, UUID id) {}
  enum Dimension { brand, city, region, state }

  Entries entries(Criteria filters, Map<String, String> params, String cursor, int size);
  Dashboard dashboard(Criteria filters, String group);
  void export(Criteria filters, Map<String, String> params, ExportTarget target) throws IOException;

  interface ExportTarget { OutputStream open() throws IOException; }
}
