package com.kiosk.backend;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;

final class JdbcRows {
  private JdbcRows() {}

  static Map<String,Object> one(JdbcTemplate db, String sql, Object... args) {
    var rows = db.queryForList(sql, args);
    if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Record not found");
    return rows.get(0);
  }
}
