package com.kiosk.backend;

import com.kiosk.backend.finance.domain.FinanceAmount;
import org.postgresql.PGConnection;
import org.springframework.http.*;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.io.*;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.*;

import com.kiosk.backend.FinanceQueryUseCase.*;

@org.springframework.stereotype.Repository
class JdbcFinanceReadRepository implements FinanceReadRepository {
  private final JdbcTemplate db;

  JdbcFinanceReadRepository(JdbcTemplate db) { this.db = db; }

  @Override
  public List<Map<String, Object>> entries(Criteria filters, Map<String, String> params, Cursor cursor, int limit) {
    var where = new Filters(filters).entryWhere(params);
    if (cursor != null) {
      where.conditions().add("(transaction_date, entry_id) < (?, ?)");
      where.values().add(cursor.date());
      where.values().add(cursor.id());
    }
    var values = new ArrayList<>(where.values());
    values.add(limit);
    // Preserve decimal precision through JSON and JavaScript.
    String columns = String.join(", ", FinanceFile.COLUMNS.stream()
        .map(field -> Set.of("quantity", "alt_quantity", "rate", "value").contains(field)
            ? field + "::text AS " + field : field).toList());
    return db.queryForList("SELECT entry_id, " + columns +
        " FROM finance.finance_entries " + where.sql() +
        " ORDER BY transaction_date DESC, entry_id DESC LIMIT ?", values.toArray());
  }

  @Override
  public List<Map<String, Object>> aggregates(Criteria filters, Dimension dimension) {
    var where = new Filters(filters).where();
    // A single snapshot supplies the totals, monthly trend, and leading groups.
    String sql = """
        WITH grouped AS (
          SELECT CASE WHEN GROUPING(date_trunc('month', transaction_date)) = 0 THEN 'month'
                      WHEN GROUPING(%1$s) = 0 THEN 'group' ELSE 'total' END AS kind,
                 to_char(date_trunc('month', transaction_date), 'YYYY-MM') AS month,
                 %1$s AS label, COALESCE(sum(row_count),0)::text AS rows,
                 COALESCE(sum(quantity),0)::text AS quantity,
                 COALESCE(sum(alt_quantity),0)::text AS alt_quantity,
                 COALESCE(sum(value),0)::text AS value
          FROM finance.finance_daily %2$s
          GROUP BY GROUPING SETS ((), (date_trunc('month', transaction_date)), (%1$s))
        )
        SELECT * FROM grouped WHERE kind <> 'group'
        UNION ALL
        (SELECT * FROM grouped WHERE kind = 'group' ORDER BY value::numeric DESC, label LIMIT 20)
        """.formatted(dimension.name(), where.sql());
    return db.queryForList(sql, where.values().toArray());
  }

  @Override
  public void export(Criteria filters, Map<String, String> params, ExportTarget target) throws IOException {
    var where = new Filters(filters).entryWhere(params);
    try (OutputStream output = target.open()) {
      // A UTF-8 BOM lets Excel detect the encoding when opening plain CSV.
      output.write(new byte[]{(byte) 0xef, (byte) 0xbb, (byte) 0xbf});
      db.execute((ConnectionCallback<Long>) connection -> {
        try {
          return connection.unwrap(PGConnection.class).getCopyAPI().copyOut(
              "COPY (SELECT " + exportColumns() + " FROM finance.finance_entries " + where.forCopy() +
                  ") TO STDOUT WITH (FORMAT csv, HEADER true)", output);
        } catch (IOException error) {
          throw new UncheckedIOException(error);
        }
      });
    } catch (UncheckedIOException error) {
      throw error.getCause();
    }
  }

  private static String exportColumns() {
    var columns = new StringJoiner(", ");
    for (int i = 0; i < FinanceFile.COLUMNS.size(); i++) {
      String field = FinanceFile.COLUMNS.get(i);
      String expression = (i == 1 || (i >= 6 && i <= 9)) ? field
          : "CASE WHEN " + field + " ~ '^[[:space:]]*[=+@-]|^[[:cntrl:]]' THEN chr(39) || " + field + " ELSE " + field + " END";
      columns.add(expression + " AS \"" + FinanceFile.HEADERS.get(i) + "\"");
    }
    return columns.toString();
  }

  private record Filters(LocalDate from,
                 LocalDate to,
                 String brand, String city, String region, String state) {
    Filters(Criteria c) { this(c.from(), c.to(), c.brand(), c.city(), c.region(), c.state()); }

    Where entryWhere(Map<String, String> params) {
      var where = where();
      for (String field : List.of("source_name", "party_name", "party_code", "item_name", "item_code",
          "voucher_type", "voucher_no", "ledger", "sku")) {
        String value = params.get(field);
        if (value == null || value.isBlank()) continue;
        if (value.length() > 128 || value.indexOf(0) >= 0)
          throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid finance filter.");
        boolean code = Set.of("party_code", "item_code", "voucher_no", "sku").contains(field);
        where.conditions().add(code ? field + " = ?" : "strpos(lower(" + field + "), lower(?)) > 0");
        where.values().add(value.strip());
      }
      for (String field : List.of("quantity", "alt_quantity", "rate", "value")) {
        BigDecimal min = decimalFilter(params.get(field + "_min"));
        BigDecimal max = decimalFilter(params.get(field + "_max"));
        if (min != null && max != null && min.compareTo(max) > 0)
          throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Minimum " + field + " exceeds maximum.");
        if (min != null) {
          where.conditions().add(field + " >= ?");
          where.values().add(min);
        }
        if (max != null) {
          where.conditions().add(field + " <= ?");
          where.values().add(max);
        }
      }
      return where;
    }

    private static BigDecimal decimalFilter(String value) {
      try { return FinanceAmount.parseFilter(value); }
      catch (IllegalArgumentException invalid) {
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, invalid.getMessage());
      }
    }

    Where where() {
      if (from != null && to != null && from.isAfter(to))
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The start date must be on or before the end date.");
      var conditions = new ArrayList<String>();
      var values = new ArrayList<Object>();
      if (from != null) {
        conditions.add("transaction_date >= ?");
        values.add(from);
      }
      if (to != null) {
        conditions.add("transaction_date <= ?");
        values.add(to);
      }
      addDimension(conditions, values, "brand", brand);
      addDimension(conditions, values, "city", city);
      addDimension(conditions, values, "region", region);
      addDimension(conditions, values, "state", state);
      return new Where(conditions, values);
    }

    private static void addDimension(List<String> conditions, List<Object> values, String name, String value) {
      if (value == null || value.isBlank()) return;
      if (value.length() > 128 || value.indexOf(0) >= 0)
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid finance filter.");
      conditions.add(name + " = ?");
      values.add(value.strip());
    }
  }

  private record Where(List<String> conditions, List<Object> values) {
    String sql() { return conditions.isEmpty() ? "" : "WHERE " + String.join(" AND ", conditions); }

    String forCopy() {
      if (conditions.isEmpty()) return "";
      var result = new StringJoiner(" AND ", "WHERE ", "");
      for (int i = 0; i < conditions.size(); i++) {
        Object value = values.get(i);
        // COPY has no bind parameters. Encode user text as hex so it cannot alter the SQL.
        String literal = value instanceof LocalDate date ? "DATE '" + date + "'"
            : value instanceof BigDecimal number ? number.toPlainString()
            : "convert_from(decode('" + HexFormat.of().formatHex(value.toString().getBytes(StandardCharsets.UTF_8)) + "','hex'),'UTF8')";
        result.add(conditions.get(i).replace("?", literal));
      }
      return result.toString();
    }
  }

}
