package com.kiosk.backend;

import org.springframework.jdbc.core.JdbcTemplate;
import java.time.LocalDate;
import java.time.Instant;
import java.sql.Timestamp;
import java.util.*;

@org.springframework.stereotype.Repository
class JdbcTrackerRepository implements TrackerRepository {
  private final JdbcTemplate db;

  JdbcTrackerRepository(JdbcTemplate db) { this.db = db; }

  @Override
  public List<Map<String,Object>> activities(String tracker, int year, Scope scope, Principal actor) {
    boolean visit = tracker.equals("travel");
    String fields = visit ? "a.purpose, false AS \"hasPhoto\"" : """
        a.channel,a.brand,a.store_name AS store,a.display_type AS "displayType",
        a.outlet_location AS location,a.allocated_by_name AS "allocatedBy",
        EXISTS(SELECT 1 FROM tnv_trackers.store_photo_history p WHERE p.display_serial=a.serial_no
          AND p.archived_at IS NULL AND p.uploaded_at>=?) AS "hasPhoto",
        (SELECT MAX(p.uploaded_at) FROM tnv_trackers.store_photo_history p WHERE p.display_serial=a.serial_no
          AND p.archived_at IS NULL) AS "photoUploadedAt"
        """;
    var args = new ArrayList<Object>();
    var policy = visit ? null : photoPolicy();
    var now = Instant.now();
    if (!visit) args.add(Timestamp.from(policy.cutoff(now)));
    Collections.addAll(args,LocalDate.of(year,12,31),LocalDate.of(year,1,1),scope == Scope.ALL,actor.id(),scope.managerId(actor));
    var rows = db.queryForList("""
        SELECT a.serial_no AS serial,a.revision,a.user_id AS "userId",COALESCE(u.display_name,a.user_name) AS "userName",
               a.city,a.zone,a.start_date AS "start",a.end_date AS "end",a.status,a.store_manager_id AS "storeManagerId",%s
        FROM %s a LEFT JOIN app_users u ON u.id=a.user_id
        WHERE a.deleted_at IS NULL AND a.start_date<=? AND a.end_date>=? AND (? OR a.user_id=? OR a.store_manager_id=?)
        ORDER BY a.start_date,a.serial_no
        """.formatted(fields,table(tracker)),args.toArray());
    if (!visit) {
      if (policy.frequency().equals("CUSTOM")) {
        for (var row : rows) row.put("photoExpiryDays",policy.days());
      } else {
        String expiry = policy.nextExpiry(now).toString();
        for (var row : rows) row.put("photoExpiresAt",expiry);
      }
    }
    return rows;
  }

  private String table(String tracker) {
    return tracker.equals("travel") ? "tnv_trackers.visits" : "tnv_trackers.store_visibility";
  }

  @Override
  public List<Map<String,Object>> people(boolean allEmployees, Principal actor) {
    return db.queryForList("""
        SELECT id,display_name AS name,login FROM app_users WHERE role IN ('ASM','HO','BRAND_MANAGER') AND (? OR id=?) ORDER BY display_name,id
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
        UPDATE %s SET deleted_at=CURRENT_TIMESTAMP,deleted_by=?,revision=revision+1
        WHERE serial_no=? AND revision=? AND deleted_at IS NULL
          AND (? OR user_id=? OR store_manager_id=?)
        """.formatted(table(tracker)),actor.id(),serial,revision,scope == Scope.ALL,actor.id(),scope.managerId(actor));
  }

  @Override
  public PhotoPolicy photoPolicy() {
    return readPolicy(false);
  }

  private PhotoPolicy readPolicy(boolean lock) {
    return db.queryForObject("SELECT frequency,weekday,month_day,expiry_days FROM tnv_trackers.photo_policy WHERE id=1"
        + (lock ? " FOR UPDATE" : ""), (rs,i) -> new PhotoPolicy(rs.getString(1),rs.getInt(2),rs.getInt(3),rs.getInt(4)));
  }

  private Timestamp cutoff() {
    return Timestamp.from(photoPolicy().cutoff(Instant.now()));
  }

  @Override
  public void changeExpiry(PhotoPolicy policy) {
    var previous = readPolicy(true);
    var now = Instant.now();
    var oldStart = previous.cutoff(now);
    var newStart = policy.cutoff(now);
    // Keep expired images in history even if the new period is longer.
    db.update("""
        UPDATE tnv_trackers.store_photo_history SET archived_at=CURRENT_TIMESTAMP
        WHERE archived_at IS NULL AND uploaded_at<?
        """,Timestamp.from(oldStart.isAfter(newStart) ? oldStart : newStart));
    db.update("UPDATE tnv_trackers.photo_policy SET frequency=?,weekday=?,month_day=?,expiry_days=? WHERE id=1",
        policy.frequency(),policy.weekday(),policy.monthDay(),policy.days());
  }

  private static final String STORE_PHOTOS = """
      FROM tnv_trackers.store_visibility a
      JOIN tnv_trackers.store_photo_history p ON p.store_name=a.store_name AND p.city=a.city
      JOIN tnv_trackers.store_visibility origin ON origin.serial_no=p.display_serial
      WHERE a.serial_no=? AND a.deleted_at IS NULL AND (? OR a.user_id=? OR a.store_manager_id=?)
        AND (? OR (origin.deleted_at IS NULL AND (origin.user_id=? OR origin.store_manager_id=?)))
      """;

  @Override
  public List<byte[]> photo(int serial, String id, Scope scope, Principal actor) {
    boolean all = scope == Scope.ALL;
    var args = new ArrayList<Object>();
    Collections.addAll(args,serial,all,actor.id(),scope.managerId(actor),all,actor.id(),scope.managerId(actor));
    String filter;
    if (id == null) {
      filter = " AND p.display_serial=a.serial_no AND p.archived_at IS NULL AND p.uploaded_at>=? ORDER BY p.position_no LIMIT 1";
      args.add(cutoff());
    } else {
      filter = " AND p.id=?";
      args.add(id);
    }
    return db.queryForList("SELECT p.photo " + STORE_PHOTOS + filter,byte[].class,args.toArray());
  }

  @Override
  public List<Map<String,Object>> history(int serial, Scope scope, Principal actor) {
    boolean all = scope == Scope.ALL;
    return db.queryForList("""
        SELECT p.id,p.display_serial AS "displaySerial",p.uploaded_at AS "uploadedAt",
          p.archived_at IS NULL AND p.uploaded_at>=? AND p.display_serial=a.serial_no AS "current"
        """ + STORE_PHOTOS + " ORDER BY p.uploaded_at DESC,p.position_no",
        cutoff(),serial,all,actor.id(),scope.managerId(actor),all,actor.id(),scope.managerId(actor));
  }

  @Override
  public void savePhotos(int serial, String store, String city, Principal actor, List<byte[]> photos) {
    if (photos.isEmpty()) {
      int count = db.queryForObject("""
          SELECT COUNT(*) FROM tnv_trackers.store_photo_history
          WHERE display_serial=? AND store_name=? AND city=? AND archived_at IS NULL AND uploaded_at>=?
          """,Integer.class,serial,store,city,cutoff());
      if (count == 0) throw new org.springframework.web.server.ResponseStatusException(
          org.springframework.http.HttpStatus.BAD_REQUEST,"Add at least one new store photo.");
      return;
    }
    db.update("UPDATE tnv_trackers.store_photo_history SET archived_at=CURRENT_TIMESTAMP WHERE display_serial=? AND archived_at IS NULL",serial);
    for (int i=0;i<photos.size();i++) {
      db.update("""
          INSERT INTO tnv_trackers.store_photo_history(id,display_serial,store_name,city,uploaded_by,position_no,photo)
          VALUES(?,?,?,?,?,?,?)
          """,UUID.randomUUID().toString(),serial,store,city,actor.id(),i,photos.get(i));
    }
  }

  @Override
  public List<String> userNames(String userId) {
    return db.queryForList("SELECT display_name FROM app_users WHERE id=? AND role IN ('ASM','HO','BRAND_MANAGER')",String.class,userId);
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
    var args = new ArrayList<Object>();
    Collections.addAll(args,data.serial(),data.userId(),data.userName(),data.city(),data.input().start(),data.input().end(),
        data.input().status(),data.actor().id(),AccessRoles.BRAND_MANAGER.equals(data.actor().role()) ? data.actor().id() : null,data.zone());
    String columns;
    if (data.travel()) {
      columns = "purpose) VALUES(?,?,?,?,?,?,?,?,?,?,?)";
      args.add(data.purpose());
    } else {
      columns = "brand,store_name,display_type,outlet_location,allocated_by_name,channel) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)";
      Collections.addAll(args,data.brand(),data.store(),data.display(),data.location(),Objects.toString(data.allocatedBy(),data.actor().name()),data.channel());
    }
    db.update("INSERT INTO "+table(data.tracker())+"(serial_no,user_id,user_name,city,start_date,end_date,status,updated_by,store_manager_id,zone,"+columns,args.toArray());
  }

  @Override
  public int update(ActivityWrite data) {
    var args = new ArrayList<Object>();
    Collections.addAll(args,data.userId(),data.userName(),data.city(),data.input().start(),data.input().end(),data.input().status());
    String fields;
    if (data.travel()) {
      fields = "purpose=?";
      args.add(data.purpose());
    } else {
      fields = "brand=?,store_name=?,display_type=?,outlet_location=COALESCE(?,outlet_location),allocated_by_name=COALESCE(?,allocated_by_name),channel=COALESCE(?,channel)";
      Collections.addAll(args,data.brand(),data.store(),data.display(),data.location(),data.allocatedBy(),data.channel());
    }
    Collections.addAll(args,data.actor().id(),data.zone(),data.serial(),data.input().revision(),data.scope()==Scope.ALL,data.actor().id(),data.scope().managerId(data.actor()));
    return db.update("""
        UPDATE %s SET user_id=?,user_name=?,city=?,start_date=?,end_date=?,status=?,%s,
          updated_by=?,updated_at=CURRENT_TIMESTAMP,revision=revision+1,zone=COALESCE(?,zone)
        WHERE serial_no=? AND revision=? AND deleted_at IS NULL AND (? OR user_id=? OR store_manager_id=?)
        """.formatted(table(data.tracker()),fields),args.toArray());
  }
}
