package com.kiosk.backend;

import org.springframework.jdbc.core.JdbcTemplate;
import java.time.LocalDate;
import java.util.*;

@org.springframework.stereotype.Repository
class JdbcTrackerRepository implements TrackerRepository {
  private final JdbcTemplate db;

  JdbcTrackerRepository(JdbcTemplate db) { this.db = db; }

  @Override
  public List<Map<String,Object>> activities(String tracker, int year, Scope scope, Principal actor) {
    return db.queryForList("""
        SELECT a.serial_no AS serial,a.revision,a.asm_id AS "asmId",COALESCE(u.display_name,a.asm_name) AS "asmName",
               a.city,a.zone,a.channel,a.start_date AS "start",a.end_date AS "end",a.status,a.purpose,a.brand,
               a.store_name AS store,a.display_type AS "displayType",a.outlet_location AS location,
               a.allocated_by_name AS "allocatedBy",a.photo IS NOT NULL AS "hasPhoto",
               a.store_manager_id AS "storeManagerId"
        FROM tnv_trackers.activities a LEFT JOIN app_users u ON u.id=a.asm_id
        WHERE a.tracker=? AND a.deleted_at IS NULL AND a.start_date<=? AND a.end_date>=? AND (? OR a.asm_id=? OR a.store_manager_id=?)
        ORDER BY a.start_date,a.serial_no
        """,tracker,LocalDate.of(year,12,31),LocalDate.of(year,1,1),scope == Scope.ALL,actor.id(),scope.managerId(actor));
  }

  @Override
  public List<Map<String,Object>> people(boolean allEmployees, Principal actor) {
    return db.queryForList("""
        SELECT id,display_name AS name,login FROM app_users WHERE role='ASM' AND (? OR id=?) ORDER BY display_name,id
        """,allEmployees,actor.id());
  }

  @Override
  public List<String> brands() {
    return db.queryForList("SELECT name FROM tnv_trackers.brands ORDER BY lower(name),name",String.class);
  }

  @Override
  public List<Map<String,Object>> stores() {
    return db.queryForList("SELECT name,city FROM tnv_trackers.stores ORDER BY lower(name),lower(city)");
  }

  @Override
  public void lockMasters() {
    db.queryForObject("SELECT last_number FROM tnv_trackers.counters WHERE tracker='visibility' FOR UPDATE",Integer.class);
  }

  @Override
  public int addBrand(String name) {
    return db.update("""
          INSERT INTO tnv_trackers.brands(name) SELECT ? WHERE NOT EXISTS
          (SELECT 1 FROM tnv_trackers.brands WHERE lower(name)=lower(?))
          """,name,name);
  }

  @Override
  public int addStore(String name, String city) {
    return db.update("""
          INSERT INTO tnv_trackers.stores(name,city) SELECT ?,? WHERE NOT EXISTS
          (SELECT 1 FROM tnv_trackers.stores WHERE lower(name)=lower(?) AND lower(city)=lower(?))
          """,name,city,name,city);
  }

  @Override
  public List<String> lockBrand(String previousName) {
    return db.query("SELECT name FROM tnv_trackers.brands WHERE lower(name)=lower(?) FOR UPDATE",
        (rs,row)->rs.getString(1),previousName);
  }

  @Override
  public Integer duplicates(String name, String current) {
    return db.queryForObject("SELECT COUNT(*) FROM tnv_trackers.brands WHERE lower(name)=lower(?) AND name<>?",
        Integer.class,name,current);
  }

  @Override
  public void renameBrand(String name, String current) {
    db.update("UPDATE tnv_trackers.brands SET name=? WHERE name=?",name,current);
  }

  @Override
  public int removeBrand(String name) {
    return db.update("DELETE FROM tnv_trackers.brands WHERE name=?",name);
  }

  @Override
  public int removeStore(String name, String city) {
    return db.update("DELETE FROM tnv_trackers.stores WHERE name=? AND city=?",name,city);
  }

  @Override
  public int delete(Principal actor, String tracker, int serial, int revision, Scope scope) {
    return db.update("""
        UPDATE tnv_trackers.activities SET deleted_at=CURRENT_TIMESTAMP,deleted_by=?,revision=revision+1
        WHERE tracker=? AND serial_no=? AND revision=? AND deleted_at IS NULL
          AND (? OR asm_id=? OR store_manager_id=?)
        """,actor.id(),tracker,serial,revision,scope == Scope.ALL,actor.id(),scope.managerId(actor));
  }

  @Override
  public List<byte[]> photo(String tracker, int serial, Scope scope, Principal actor) {
    return db.queryForList("""
        SELECT photo FROM tnv_trackers.activities WHERE tracker=? AND serial_no=?
          AND deleted_at IS NULL AND photo IS NOT NULL AND (? OR asm_id=? OR store_manager_id=?)
        """,byte[].class,tracker,serial,scope == Scope.ALL,actor.id(),scope.managerId(actor));
  }

  @Override
  public List<String> asmNames(String asmId) {
    return db.queryForList("SELECT display_name FROM app_users WHERE id=? AND role IN ('ASM','HO','BRAND_MANAGER')",String.class,asmId);
  }

  @Override
  public Integer brandCount(String brand) {
    return db.queryForObject("SELECT COUNT(*) FROM tnv_trackers.brands WHERE name=?",Integer.class,brand);
  }

  @Override
  public List<Map<String,Object>> matchingStores(String store, String city) {
    return db.queryForList("SELECT name,city FROM tnv_trackers.stores WHERE lower(name)=lower(?) AND lower(city)=lower(?) ORDER BY name,city",store,city);
  }

  @Override
  public void registerStore(String store, String city) {
    db.update("INSERT INTO tnv_trackers.stores(name,city) VALUES(?,?)",store,city);
  }

  @Override
  public Integer storeCount(String store, String city) {
    return db.queryForObject("SELECT COUNT(*) FROM tnv_trackers.stores WHERE name=? AND city=?",Integer.class,store,city);
  }

  @Override
  public Integer lockUpload(String owner, String tracker, UUID operationId) {
    // Serialize retries for this account until both the activity and receipt commit.
    db.queryForObject("SELECT id FROM app_users WHERE id=? FOR UPDATE", String.class, owner);
    return db.queryForList("""
        SELECT serial_no FROM tnv_trackers.upload_receipts
        WHERE owner_id=? AND tracker=? AND operation_id=?
        """, Integer.class, owner, tracker, operationId.toString()).stream().findFirst().orElse(null);
  }

  @Override
  public void acknowledge(String owner, String tracker, UUID operationId, int serial) {
    db.update("""
        INSERT INTO tnv_trackers.upload_receipts(owner_id,tracker,operation_id,serial_no) VALUES(?,?,?,?)
        """,owner,tracker,operationId.toString(),serial);
  }

  @Override
  public void increment(String tracker) {
    db.update("UPDATE tnv_trackers.counters SET last_number=last_number+1 WHERE tracker=?",tracker);
  }

  @Override
  public Integer serial(String tracker) {
    return db.queryForObject("SELECT last_number FROM tnv_trackers.counters WHERE tracker=?",Integer.class,tracker);
  }

  @Override
  public void insert(ActivityWrite data) {
    db.update("""
          INSERT INTO tnv_trackers.activities(tracker,serial_no,asm_id,asm_name,city,start_date,end_date,status,
            purpose,brand,store_name,display_type,outlet_location,allocated_by_name,photo,updated_by,store_manager_id,channel,zone)
            VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
          """,data.tracker(),data.serial(),data.asmId(),data.name(),data.city(),data.input().start(),data.input().end(),data.input().status(),data.purpose(),data.brand(),data.store(),data.display(),data.location(),
          data.travel() ? null : Objects.toString(data.allocatedBy(),data.actor().name()),data.jpeg(),data.actor().id(),
          AccessRoles.BRAND_MANAGER.equals(data.actor().role()) ? data.actor().id() : null,data.channel(),data.zone());
  }

  @Override
  public int update(ActivityWrite data) {
    return db.update("""
          UPDATE tnv_trackers.activities SET asm_id=?,asm_name=?,city=?,start_date=?,end_date=?,status=?,purpose=?,
            brand=?,store_name=?,display_type=?,outlet_location=COALESCE(?,outlet_location),
            allocated_by_name=COALESCE(?,allocated_by_name),photo=CASE WHEN ? THEN ? ELSE photo END,
            updated_by=?,updated_at=CURRENT_TIMESTAMP,revision=revision+1,
            channel=COALESCE(?,channel),zone=COALESCE(?,zone)
          WHERE tracker=? AND serial_no=? AND revision=? AND deleted_at IS NULL AND (? OR asm_id=? OR store_manager_id=?)
          """,data.asmId(),data.name(),data.city(),data.input().start(),data.input().end(),data.input().status(),data.purpose(),data.brand(),data.store(),data.display(),data.location(),data.allocatedBy(),
          data.jpeg()!=null || data.input().removePhoto(),data.jpeg(),data.actor().id(),data.channel(),data.zone(),data.tracker(),data.serial(),data.input().revision(),data.scope() == Scope.ALL,data.actor().id(),data.scope().managerId(data.actor()));
  }
}
