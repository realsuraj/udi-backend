package com.kiosk.backend;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import java.util.*;

@Repository
class JdbcLocationRepository implements LocationRepository {
  private final JdbcTemplate db;

  JdbcLocationRepository(JdbcTemplate db) { this.db = db; }

  @Override
  public List<Map<String,Object>> list() {
    return db.queryForList("SELECT id,name,city,zone FROM locations ORDER BY name");
  }

  @Override
  public void insert(String id, String name, String city, String zone) {
    db.update("INSERT INTO locations(id,name,city,zone) VALUES(?,?,?,?)",id,name,city,zone);
  }

  @Override
  public void update(String id, String name, String city, String zone) {
    db.update("UPDATE locations SET name=?,city=?,zone=? WHERE id=?",name,city,zone,id);
  }

  @Override
  public Map<String,Object> load(String id) {
    return JdbcRows.one(db, "SELECT name,city,zone FROM locations WHERE id=?",id);
  }

  @Override
  public Map<String,Object> lock(String id) {
    return JdbcRows.one(db, "SELECT name,city,zone FROM locations WHERE id=? FOR UPDATE",id);
  }

  @Override
  public Map<String,Object> lockName(String id) {
    return JdbcRows.one(db, "SELECT name FROM locations WHERE id=? FOR UPDATE",id);
  }

  @Override
  public boolean hasSales(String id) {
    return !db.queryForList("SELECT id FROM sales WHERE location_id=? LIMIT 1",id).isEmpty();
  }

  @Override
  public boolean hasStock(String id) {
    return !db.queryForList("SELECT 1 FROM product_location_stock WHERE location_id=? AND stock>0 LIMIT 1",id).isEmpty();
  }

  @Override
  public boolean hasBackOfficeStock(String id) {
    return !db.queryForList("SELECT 1 FROM back_office_location_stock WHERE location_id=? LIMIT 1",id).isEmpty();
  }

  @Override
  public List<Map<String,Object>> assignedPromoters(String id) {
    return db.queryForList("SELECT id,name FROM promoters WHERE location_id=? ORDER BY id",id);
  }

  @Override
  public void delete(String id) {
    db.update("DELETE FROM product_location_stock WHERE location_id=?",id);
    db.update("DELETE FROM locations WHERE id=?",id);
  }
}
