package com.kiosk.backend;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.*;
import java.math.BigDecimal;
import java.util.*;

import static com.kiosk.backend.AuditEvents.Action.*;
import static com.kiosk.backend.AuditEvents.Resource.*;

import static com.kiosk.backend.StaffAccess.*;

@org.springframework.stereotype.Service
class PromoterAccountService implements PromoterAccountUseCase {
  private final JdbcTemplate db;
  private final SessionPort tokens;
  private final BCryptPasswordEncoder encoder;
  private final CoordinateRequestUseCase coordinateRequests;
  private final AuditPort audit;
  private final AttendanceDayPort attendanceDays;

  PromoterAccountService(JdbcTemplate db,
      SessionPort tokens,
      BCryptPasswordEncoder encoder,
      CoordinateRequestUseCase coordinateRequests,
      AuditPort audit,
      AttendanceDayPort attendanceDays) {
    this.db = db;
    this.tokens = tokens;
    this.encoder = encoder;
    this.coordinateRequests = coordinateRequests;
    this.audit = audit;
    this.attendanceDays = attendanceDays;
  }

  @Override
  public Map<String,Object> profile(Principal r, String authorization) {
    Principal p=require(r,"PROMOTER");
    Map<String,Object> m=JdbcRows.one(db, """
        SELECT id,employee_code AS "employeeCode",name AS "fullName",mobile,email,location_id AS "locationId",
               location AS "locationName",(SELECT city FROM locations WHERE id=p.location_id) AS "locationCity",latitude,longitude,geofence_radius_meters AS "geofenceRadiusMeters",
               target_hours*60 AS "expectedMinutes",CAST(shift_starts_at AS TEXT) AS "shiftStartsAt",
               CAST(shift_ends_at AS TEXT) AS "shiftEndsAt",shift_timezone AS "shiftTimezone",
               presence_interval_minutes AS "presenceIntervalMinutes",status,
               (SELECT image_url FROM promoter_photos f WHERE f.promoter_id=p.id AND f.kind='PROFILE' AND f.deleted_at IS NULL
                 ORDER BY f.uploaded_at DESC,f.id DESC LIMIT 1) AS "profilePhotoUrl"
        FROM promoter_details p WHERE id=?
        """,p.promoterId());
    m.put("coordinateRequestStatus",coordinateRequests.latestStatus(p.promoterId(),m.get("locationId")));
    m.put("shiftId","assigned");m.put("shiftName","Assigned shift");m.put("graceMinutes",10);
    Instant now=Instant.now();
    LocationEvidenceService.applyTrackingAuthorization(m,now);
    if(!Objects.toString(m.get("trackingWindowEnd"),"").isBlank()) {
      Instant from=Instant.parse(m.get("trackingWindowStart").toString());
      LocalDate date=LocalDate.ofInstant(from,LocationEvidenceService.zone(m.get("shiftTimezone")));
      var recorded=db.queryForList("SELECT presence_interval_minutes FROM attendance_days WHERE promoter_id=? AND work_date=?",
          p.promoterId(),java.sql.Date.valueOf(date));
      if(!recorded.isEmpty()) m.put("presenceIntervalMinutes",recorded.get(0).get("presence_interval_minutes"));
    }
    Instant uploadWindow=now.truncatedTo(java.time.temporal.ChronoUnit.HOURS);
    m.put("locationUploadToken",tokens.locationUploadToken(authorization.substring(7),
        uploadWindow,uploadWindow.plus(Duration.ofHours(25))));
    return m;
  }

  @Override
  @Transactional
  public Map<String,String> requestKioskCoordinates(Principal request, PromoterCoordinateRequests.Submission submission) {
    return coordinateRequests.submit(require(request,"PROMOTER"),submission);
  }

  @Override
  @Transactional
  public Map<String,Object> editOwnProfile(Principal request, ProfileEdit edit, String authorization) {
    var actor=require(request,"PROMOTER");
    String name=Objects.toString(edit.fullName(),"").trim();
    String mobile=Objects.toString(edit.mobile(),"").trim();
    String email=Objects.toString(edit.email(),"").trim();
    if(name.isBlank() || name.length()>160) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Enter a full name of up to 160 characters.");
    if(mobile.length()>40) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Enter a mobile number of up to 40 characters.");
    if(email.length()>160 || (!email.isEmpty() && !email.matches("[^\\s@]+@[^\\s@]+\\.[^\\s@]+")))
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Enter a valid email address.");
    String promoterId=actor.promoterId();
    JdbcRows.one(db, "SELECT id FROM promoters WHERE id=? FOR UPDATE",promoterId);
    var before=JdbcRows.one(db, PROMOTER_FIELDS+" WHERE id=?",promoterId);
    db.update("UPDATE promoters SET name=?,mobile=?,email=? WHERE id=?",name,mobile.isEmpty()?null:mobile,email.isEmpty()?null:email,promoterId);
    db.update("UPDATE app_users SET display_name=? WHERE promoter_id=? AND role='PROMOTER'",name,promoterId);
    auditPromoter(actor,UPDATE,before,JdbcRows.one(db, PROMOTER_FIELDS+" WHERE id=?",promoterId));
    return profile(request, authorization);
  }

  private static final String PROMOTER_FIELDS = """
      SELECT id,employee_code AS "employeeCode",name,mobile,email,location,location_id AS "locationId",
             latitude,longitude,geofence_radius_meters AS "geofenceRadiusMeters",target_hours AS "targetHours",
             CAST(shift_starts_at AS TEXT) AS "shiftStartsAt",CAST(shift_ends_at AS TEXT) AS "shiftEndsAt",
             shift_timezone AS "shiftTimezone",presence_interval_minutes AS "presenceIntervalMinutes",
             week_off AS "weekOff",status FROM promoter_details
      """;

  @Override
  public List<Map<String,Object>> promoters(Principal request) {
    requireStaff(request, AccessRoles::isPromoterManager);
    var promoters = db.queryForList(PROMOTER_FIELDS + " ORDER BY name");
    var pending = coordinateRequests.pendingByPromoter();
    for (var promoter : promoters) {
      var coordinateRequest = pending.get(promoter.get("id"));
      if (coordinateRequest != null) promoter.put("coordinateRequest",coordinateRequest);
    }
    return promoters;
  }

  @Override
  @Transactional
  public Map<String,Object> addPromoter(Principal request, Map<String,Object> body) {
    Principal actor = requireStaff(request, AccessRoles::isPromoterManager);
    var promoter = savePromoter(UUID.randomUUID().toString(),body,true);
    auditPromoter(actor,CREATE,Map.of(),promoter);
    return promoter;
  }

  @Override
  @Transactional
  public Map<String,Object> editPromoter(Principal request, String id, Map<String,Object> body) {
    Principal actor = requireStaff(request, AccessRoles::isPromoterManager);
    JdbcRows.one(db, "SELECT id FROM promoters WHERE id=? FOR UPDATE",id);
    var before = JdbcRows.one(db, PROMOTER_FIELDS + " WHERE id=?",id);
    var fields = new HashMap<>(before);
    fields.putAll(body);
    var promoter = savePromoter(id,fields,false);
    attendanceDays.updateCurrentSchedule(id,Instant.now(),
        LocationEvidenceService.time(promoter.get("shiftStartsAt")),LocationEvidenceService.time(promoter.get("shiftEndsAt")),
        LocationEvidenceService.zone(promoter.get("shiftTimezone")),
        LocationEvidenceService.presenceInterval(before.get("presenceIntervalMinutes")),
        LocationEvidenceService.presenceInterval(promoter.get("presenceIntervalMinutes")));
    if (!Objects.equals(before.get("locationId"),promoter.get("locationId")) || !"Active".equals(promoter.get("status")) ||
        !Objects.equals(before.get("latitude"),promoter.get("latitude")) || !Objects.equals(before.get("longitude"),promoter.get("longitude"))) {
      coordinateRequests.cancelPending(actor,id);
    }
    auditPromoter(actor,UPDATE,before,promoter);
    return promoter;
  }

  @Override
  @Transactional
  public Map<String,String> reviewKioskCoordinates(Principal request, String id, String requestId, PromoterCoordinateRequests.Review review) {
    return coordinateRequests.review(requireStaff(request, AccessRoles::isPromoterManager),id,requestId,review);
  }

  @Override
  @Transactional
  public void setPromoterPassword(Principal request, String id, Map<String,Object> body) {
    Principal actor = requireStaff(request, AccessRoles::isPromoterManager);
    String password = validPromoterPassword(body.get("password"));
    var promoter = JdbcRows.one(db, "SELECT employee_code,name FROM promoters WHERE id=? FOR UPDATE",id);
    var accounts = db.queryForList("SELECT id FROM app_users WHERE promoter_id=? AND role='PROMOTER'",String.class,id);
    String passwordHash = encoder.encode(password);
    if (accounts.isEmpty()) {
      try {
        db.update("""
            INSERT INTO app_users(id,login,password_hash,role,display_name,promoter_id)
            VALUES(?,?,?,'PROMOTER',?,?)
            """,UUID.randomUUID().toString(),promoter.get("employee_code"),passwordHash,promoter.get("name"),id);
      } catch (DuplicateKeyException error) {
        throw new ResponseStatusException(HttpStatus.CONFLICT,"Employee ID or login already exists.");
      }
    } else {
      String userId = accounts.get(0);
      db.update("UPDATE app_users SET password_hash=? WHERE id=?",passwordHash,userId);
      tokens.revokeSessions(userId);
    }
    audit.record(actor,CHANGE_PASSWORD,PROMOTER,id,promoter.get("name").toString(),Map.of());
  }

  private void auditPromoter(Principal actor, AuditEvents.Action action, Map<String,Object> before, Map<String,Object> after) {
    var record = after.isEmpty() ? before : after;
    var previous = new LinkedHashMap<>(before);
    var current = new LinkedHashMap<>(after);
    previous.remove("id");
    current.remove("id");
    audit.change(actor,action,PROMOTER,record.get("id").toString(),record.get("name").toString(),previous,current,Map.of());
  }

  private Map<String,Object> savePromoter(String id, Map<String,Object> fields, boolean create) {
    String code = Objects.toString(fields.get("employeeCode"),"").trim();
    String name = Objects.toString(fields.get("name"),"").trim();
    String locationId = Objects.toString(fields.get("locationId"),"");
    String status = Objects.toString(fields.get("status"),"Active");
    if (code.isBlank() || code.length()>80 || name.isBlank() || name.length()>160 ||
        !Set.of("Active","Inactive").contains(status))
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Enter a valid employee ID, name and status.");
    if (locationId.equals("__unassigned__") || db.queryForList("SELECT id FROM locations WHERE id=?",locationId).isEmpty())
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Select a store from the store list.");
    String password = create ? validPromoterPassword(fields.get("initialPassword")) : null;
    int hours;
    try {
      hours = new BigDecimal(fields.getOrDefault("targetHours",8).toString()).intValueExact();
      if (hours<1 || hours>24) throw new ArithmeticException();
    } catch (RuntimeException error) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Target hours must be a whole number from 1 to 24.");
    }
    int interval;
    try {
      interval = new BigDecimal(Objects.toString(fields.getOrDefault("presenceIntervalMinutes",
          LocationEvidenceService.DEFAULT_PRESENCE_INTERVAL))).intValueExact();
      if (!LocationEvidenceService.PRESENCE_INTERVALS.contains(interval)) throw new ArithmeticException();
    } catch (RuntimeException error) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Choose a GPS recording interval of 1, 5, 10, 15 or 30 minutes.");
    }
    LocalTime shiftStart=validShiftTime(fields,"shiftStartsAt","09:00");
    LocalTime shiftEnd=validShiftTime(fields,"shiftEndsAt","17:00");
    String timezone=validZone(fields.get("shiftTimezone"));
    String weekOff=Objects.toString(fields.get("weekOff"),"").trim();
    if (weekOff.isEmpty()) weekOff=null;
    else if (!Set.of("Sunday","Monday","Tuesday","Wednesday","Thursday","Friday","Saturday").contains(weekOff))
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Choose a weekday for the weekly day off.");
    String sql = create ? """
        INSERT INTO promoters(employee_code,name,mobile,email,location_id,target_hours,status,latitude,longitude,
          geofence_radius_meters,shift_starts_at,shift_ends_at,shift_timezone,presence_interval_minutes,week_off,id)
          VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
        """ : """
        UPDATE promoters SET employee_code=?,name=?,mobile=?,email=?,location_id=?,target_hours=?,status=?,latitude=?,
          longitude=?,geofence_radius_meters=?,shift_starts_at=?,shift_ends_at=?,shift_timezone=?,presence_interval_minutes=?,week_off=? WHERE id=?
        """;
    try {
      db.update(sql,code,name,fields.get("mobile"),fields.get("email"),locationId,hours,status,
          validOptionalCoordinate(fields,"latitude",-90,90),validOptionalCoordinate(fields,"longitude",-180,180),
          validCoordinate(fields,"geofenceRadiusMeters",1,10000),shiftStart,shiftEnd,timezone,interval,weekOff,id);
      if (create) db.update("""
          INSERT INTO app_users(id,login,password_hash,role,display_name,promoter_id)
          VALUES(?,?,?,'PROMOTER',?,?)
          """,UUID.randomUUID().toString(),code,encoder.encode(password),name,id);
      else db.update("UPDATE app_users SET login=?,display_name=? WHERE promoter_id=?",code,name,id);
    } catch (DuplicateKeyException ex) {
      throw new ResponseStatusException(HttpStatus.CONFLICT,"Employee ID or login already exists.");
    }
    return JdbcRows.one(db, PROMOTER_FIELDS + " WHERE id=?",id);
  }

  private static String validPromoterPassword(Object value) {
    if (!(value instanceof String password) || password.isBlank() || password.length()<8 ||
        password.getBytes(StandardCharsets.UTF_8).length>72)
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Use a password of at least 8 characters and at most 72 bytes.");
    return password;
  }

  private static Double validOptionalCoordinate(Map<String,Object> body,String field,double min,double max){Object raw=body.get(field);if(raw==null||Objects.toString(raw).isBlank())return null;double value;try{value=raw instanceof Number number?number.doubleValue():Double.parseDouble(Objects.toString(raw));}catch(Exception error){throw new ResponseStatusException(HttpStatus.BAD_REQUEST,field+" must be numeric when provided");}if(!Double.isFinite(value)||value<min||value>max)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,field+" must be between "+min+" and "+max);return value;}

  private static double validCoordinate(Map<String,Object> body,String field,double min,double max){Object raw=body.get(field);double value;try{value=raw instanceof Number number?number.doubleValue():Double.parseDouble(Objects.toString(raw));}catch(Exception error){throw new ResponseStatusException(HttpStatus.BAD_REQUEST,field+" is required and must be numeric");}if(!Double.isFinite(value)||value<min||value>max)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,field+" must be between "+min+" and "+max);return value;}

  private static LocalTime validShiftTime(Map<String,Object> body,String field,String fallback){try{return LocalTime.parse(Objects.toString(body.getOrDefault(field,fallback)).substring(0,5));}catch(Exception error){throw new ResponseStatusException(HttpStatus.BAD_REQUEST,field+" must be a valid time");}}

  private static String validZone(Object raw){String zone=Objects.toString(raw,"Asia/Kolkata");try{ZoneId.of(zone);return zone;}catch(DateTimeException error){throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Shift timezone must be a valid IANA timezone.");}}

  @Override
  @Transactional
  public void delPromoter(Principal request, String id) {
    Principal actor = requireStaff(request, AccessRoles::isPromoterManager);
    JdbcRows.one(db, "SELECT id FROM promoters WHERE id=? FOR UPDATE",id);
    var before = JdbcRows.one(db, PROMOTER_FIELDS + " WHERE id=?",id);
    try {
      if (db.update("DELETE FROM promoters WHERE id=?",id)==0)
        throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Promoter not found.");
    } catch (org.springframework.dao.DataIntegrityViolationException ex) {
      throw new ResponseStatusException(HttpStatus.CONFLICT,"This promoter has history. Set the account inactive instead.");
    }
    auditPromoter(actor,DELETE,before,Map.of());
  }
}
