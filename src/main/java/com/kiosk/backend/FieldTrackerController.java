package com.kiosk.backend;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import javax.imageio.ImageIO;
import java.io.*;
import java.time.LocalDate;
import java.util.*;

@RestController
@RequestMapping("/api/v1/admin/trackers/{tracker}")
class FieldTrackerController {
  private static final Set<String> CHANNELS = Set.of("MT", "GT", "Ecom");
  private final JdbcTemplate db;
  private final PromoterPhotoFiles images;

  FieldTrackerController(JdbcTemplate db, PromoterPhotoFiles images) {
    this.db = db;
    this.images = images;
  }

  record Activity(Integer serial, Integer revision, String asmId, String asmName, String city,
                  LocalDate start, LocalDate end, String status, String purpose, String brand,
                  String store, String displayType, String location, String allocatedBy, boolean removePhoto,
                  boolean createOutlet, String channel, String zone, boolean zoneLinkedCity) {}

  private Principal authorize(HttpServletRequest request, String tracker) {
    if (!(request.getAttribute("principal") instanceof Principal actor)
        || !AccessRoles.isEmployee(actor.role()))
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Tracker access required.");
    if (!Set.of("travel","visibility").contains(tracker))
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown tracker.");
    return actor;
  }

  @GetMapping
  Map<String,Object> list(HttpServletRequest request, @PathVariable String tracker, @RequestParam int year) {
    var actor = authorize(request,tracker);
    if (year < 1900 || year > 9999) throw invalid("Invalid year.");
    boolean allEmployees = AccessRoles.isEmployee(actor.role());
    var rows = db.queryForList("""
        SELECT a.serial_no AS serial,a.revision,a.asm_id AS "asmId",COALESCE(u.display_name,a.asm_name) AS "asmName",
               a.city,a.zone,a.channel,a.start_date AS "start",a.end_date AS "end",a.status,a.purpose,a.brand,
               a.store_name AS store,a.display_type AS "displayType",a.outlet_location AS location,
               a.allocated_by_name AS "allocatedBy",a.photo IS NOT NULL AS "hasPhoto",
               a.store_manager_id AS "storeManagerId"
        FROM tnv_trackers.activities a LEFT JOIN app_users u ON u.id=a.asm_id
        WHERE a.tracker=? AND a.deleted_at IS NULL AND a.start_date<=? AND a.end_date>=? AND (? OR a.asm_id=? OR a.store_manager_id=?)
        ORDER BY a.start_date,a.serial_no
        """,tracker,LocalDate.of(year,12,31),LocalDate.of(year,1,1),allEmployees,actor.id(),actor.id());
    boolean manager = AccessRoles.canManageField(actor.role());
    boolean assignedEditor = AccessRoles.ASM.equals(actor.role()) ||
        (AccessRoles.BRAND_MANAGER.equals(actor.role()) && "visibility".equals(tracker));
    for (var row : rows) {
      var storeManager = row.remove("storeManagerId");
      boolean assigned = actor.id().equals(row.get("asmId")) || actor.id().equals(storeManager);
      row.put("canEdit", manager || (assignedEditor && assigned));
      row.put("canDelete", "SUPER_ADMIN".equals(actor.role()) || (assignedEditor && assigned));
    }
    var people = db.queryForList("""
        SELECT id,display_name AS name,login FROM app_users WHERE role='ASM' AND (? OR id=?) ORDER BY display_name,id
        """,allEmployees,actor.id());
    return Map.of("rows",rows,"people",people,"zoneStates",BusinessZones.STATES,"masters",tracker.equals("visibility") ? masters() : Map.of());
  }

  private Map<String,Object> masters() {
    return Map.of("brands",db.queryForList("SELECT name FROM tnv_trackers.brands ORDER BY lower(name),name",String.class),
        "stores",db.queryForList("SELECT name,city FROM tnv_trackers.stores ORDER BY lower(name),lower(city)"));
  }

  record Master(String type, String name, String city, String previousName) {}

  @GetMapping("/masters")
  Map<String,Object> listMasters(HttpServletRequest request,@PathVariable String tracker) {
    var actor = authorize(request,tracker);
    if (!AccessRoles.canManageField(actor.role()) || !"visibility".equals(tracker))
      throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Administrator access required.");
    return masters();
  }

  @PostMapping(value="/masters",consumes=MediaType.APPLICATION_JSON_VALUE)
  @Transactional
  Map<String,Object> addMaster(HttpServletRequest request,@PathVariable String tracker,@RequestBody Master input) {
    var actor = authorize(request,tracker);
    if (!AccessRoles.canManageField(actor.role()) || !"visibility".equals(tracker))
      throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Administrator access required.");
    // Serialize new names, including concurrent requests with different capitalization.
    db.queryForObject("SELECT last_number FROM tnv_trackers.counters WHERE tracker='visibility' FOR UPDATE",Integer.class);
    int added;
    if ("brand".equals(input.type())) {
      var name = field(input.name(),120,"brand");
      added = db.update("""
          INSERT INTO tnv_trackers.brands(name) SELECT ? WHERE NOT EXISTS
          (SELECT 1 FROM tnv_trackers.brands WHERE lower(name)=lower(?))
          """,name,name);
    } else if ("store".equals(input.type())) {
      var name = field(input.name(),160,"store");
      var city = IndiaCityCatalog.require(input.city());
      added = db.update("""
          INSERT INTO tnv_trackers.stores(name,city) SELECT ?,? WHERE NOT EXISTS
          (SELECT 1 FROM tnv_trackers.stores WHERE lower(name)=lower(?) AND lower(city)=lower(?))
          """,name,city,name,city);
    } else throw invalid("Choose brand or store.");
    if (added==0) throw new ResponseStatusException(HttpStatus.CONFLICT,"This entry already exists. Refresh the list.");
    return masters();
  }

  @PutMapping(value="/masters",consumes=MediaType.APPLICATION_JSON_VALUE)
  @Transactional
  Map<String,Object> editMaster(HttpServletRequest request,@PathVariable String tracker,@RequestBody Master input) {
    requireOwner(request,tracker);
    if (!"visibility".equals(tracker) || !"brand".equals(Objects.toString(input.type(),"")))
      throw invalid("Only Store Visibility brands can be edited.");
    db.queryForObject("SELECT last_number FROM tnv_trackers.counters WHERE tracker='visibility' FOR UPDATE",Integer.class);
    var previousName=field(input.previousName(),120,"brand");
    var name=field(input.name(),120,"brand");
    var existing=db.query("SELECT name FROM tnv_trackers.brands WHERE lower(name)=lower(?) FOR UPDATE",
        (rs,row)->rs.getString(1),previousName);
    if (existing.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Brand no longer exists. Refresh the list.");
    var current=existing.get(0);
    if (name.equals(current)) return masters();
    Integer duplicate=db.queryForObject("SELECT COUNT(*) FROM tnv_trackers.brands WHERE lower(name)=lower(?) AND name<>?",
        Integer.class,name,current);
    if (duplicate!=null && duplicate>0)
      throw new ResponseStatusException(HttpStatus.CONFLICT,"A brand with this name already exists.");
    db.update("UPDATE tnv_trackers.brands SET name=? WHERE name=?",name,current);
    return masters();
  }

  @DeleteMapping("/masters")
  @Transactional
  Map<String,Object> deleteMaster(HttpServletRequest request,@PathVariable String tracker,@RequestBody Master input) {
    requireOwner(request,tracker);
    if (!"visibility".equals(tracker)) throw invalid("Choose Store Visibility.");
    try {
      int deleted = switch (Objects.toString(input.type(),"")) {
        case "brand" -> db.update("DELETE FROM tnv_trackers.brands WHERE name=?",input.name());
        case "store" -> db.update("DELETE FROM tnv_trackers.stores WHERE name=? AND city=?",input.name(),input.city());
        default -> throw invalid("Choose brand or store.");
      };
      if (deleted==0) throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Entry already removed.");
    } catch (DataIntegrityViolationException error) {
      throw new ResponseStatusException(HttpStatus.CONFLICT,"This entry is linked to display history and cannot be removed.");
    }
    return masters();
  }

  private Principal requireOwner(HttpServletRequest request,String tracker) {
    var actor=authorize(request,tracker);
    if (!"SUPER_ADMIN".equals(actor.role()))
      throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Only super admins can edit or delete master entries.");
    return actor;
  }

  @DeleteMapping("/{serial}")
  @Transactional
  ResponseEntity<Void> delete(HttpServletRequest request,@PathVariable String tracker,@PathVariable int serial,
                              @RequestParam int revision) {
    var actor=authorize(request,tracker);
    boolean owner = "SUPER_ADMIN".equals(actor.role());
    boolean assignedEditor = AccessRoles.ASM.equals(actor.role()) ||
        (AccessRoles.BRAND_MANAGER.equals(actor.role()) && "visibility".equals(tracker));
    if (!owner && !assignedEditor)
      throw new ResponseStatusException(HttpStatus.FORBIDDEN,"You cannot delete tracker records.");
    int changed=db.update("""
        UPDATE tnv_trackers.activities SET deleted_at=CURRENT_TIMESTAMP,deleted_by=?,revision=revision+1
        WHERE tracker=? AND serial_no=? AND revision=? AND deleted_at IS NULL
          AND (? OR asm_id=? OR store_manager_id=?)
        """,actor.id(),tracker,serial,revision,owner,actor.id(),actor.id());
    if (changed!=1) throw new ResponseStatusException(HttpStatus.CONFLICT,"Activity changed or already removed. Refresh and try again.");
    return ResponseEntity.noContent().build();
  }

  @GetMapping("/{serial}/photo")
  ResponseEntity<byte[]> photo(HttpServletRequest request, @PathVariable String tracker,@PathVariable int serial) {
    var actor = authorize(request,tracker);
    var results = db.queryForList("""
        SELECT photo FROM tnv_trackers.activities WHERE tracker=? AND serial_no=?
          AND deleted_at IS NULL AND photo IS NOT NULL AND (? OR asm_id=? OR store_manager_id=?)
        """,byte[].class,tracker,serial,AccessRoles.canManageField(actor.role()),actor.id(),actor.id());
    if (results.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Photo unavailable.");
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.IMAGE_JPEG).body(results.get(0));
  }

  @Transactional
  @PostMapping(consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
  Map<String,Integer> save(HttpServletRequest request,@PathVariable String tracker,
      @RequestPart("activity") Activity input,@RequestPart(value="photo",required=false) MultipartFile photo) {
    var actor = authorize(request,tracker);
    boolean admin = AccessRoles.canManageField(actor.role()), travel = tracker.equals("travel");
    if (!(admin || AccessRoles.ASM.equals(actor.role())
        || (AccessRoles.BRAND_MANAGER.equals(actor.role()) && !travel)))
      throw new ResponseStatusException(HttpStatus.FORBIDDEN,"You can view tracker records but cannot edit them.");
    var statuses = travel ? Set.of("Planned","Completed","Cancelled") : Set.of("Planned","Live","Completed","Not executed");
    if (!statuses.contains(Objects.toString(input.status(),""))) throw invalid("Choose a valid status.");
    if (input.start()==null || input.end()==null || input.start().getYear()<1900 || input.end().getYear()>9999
        || input.end().isBefore(input.start())) throw invalid("Check the start and end dates.");
    var asmId = AccessRoles.ASM.equals(actor.role()) ? actor.id() : input.asmId();
    String name;
    if (AccessRoles.BRAND_MANAGER.equals(actor.role()) && (asmId == null || asmId.isBlank()))
      throw invalid("Choose an ASM account.");
    if (asmId == null || asmId.isBlank()) {
      asmId = null;
      name = field(input.asmName(),160,"ASM name");
    } else {
      var people = db.queryForList("SELECT display_name FROM app_users WHERE id=? AND role='ASM'",String.class,asmId);
      if (people.isEmpty()) throw invalid("Choose an active ASM account.");
      name = people.get(0);
    }
    var city = field(input.city(),120,"city");
    var zone = BusinessZones.optional(input.zone());
    if (input.zoneLinkedCity()) city = field(IndiaCityCatalog.resolveZoneCity(city,zone),120,"city");
    var channel = travel ? null : choice(input.channel(), CHANNELS, "sales channel");
    var purpose = travel ? field(input.purpose(),500,"purpose") : null;
    var brand = travel ? null : field(input.brand(),120,"brand");
    var store = travel ? null : field(input.store(),160,"store");
    var display = travel ? null : field(input.displayType(),80,"display type");
    // Older mobile clients omit these fields. Preserve existing values on their edits.
    var location = travel || input.location()==null ? null : field(input.location(),240,"outlet location");
    var allocatedBy = travel || input.allocatedBy()==null ? null : field(input.allocatedBy(),160,"allocating user name");
    if (!travel) {
      if (db.queryForObject("SELECT COUNT(*) FROM tnv_trackers.brands WHERE name=?",Integer.class,brand)==0)
        throw invalid("Choose a brand from the master list.");
      if (input.createOutlet()) {
        // A typed outlet is registered in the same transaction as the authorized display save.
        db.queryForObject("SELECT last_number FROM tnv_trackers.counters WHERE tracker='visibility' FOR UPDATE",Integer.class);
        var matches=db.queryForList("SELECT name,city FROM tnv_trackers.stores WHERE lower(name)=lower(?) AND lower(city)=lower(?) ORDER BY name,city",store,city);
        if (matches.isEmpty()) {
          db.update("INSERT INTO tnv_trackers.stores(name,city) VALUES(?,?)",store,city);
        }
        else {
          store=(String)matches.get(0).get("name");
          city=(String)matches.get(0).get("city");
        }
      } else if (db.queryForObject("SELECT COUNT(*) FROM tnv_trackers.stores WHERE name=? AND city=?",Integer.class,store,city)==0) {
        throw invalid("Choose a store and its city from the master list.");
      }
    }
    byte[] jpeg = null;
    if (photo != null) {
      if (travel) throw invalid("Photos are only available for store visibility.");
      var output = new ByteArrayOutputStream();
      try {
        if (!ImageIO.write(PromoterPhotoFiles.resized(images.read(photo),1600),"jpeg",output))
          throw invalid("Could not convert photo.");
      } catch (IOException error) { throw invalid("Could not read photo."); }
      jpeg = output.toByteArray();
    }
    var serial = input.serial();
    if (serial == null) {
      db.update("UPDATE tnv_trackers.counters SET last_number=last_number+1 WHERE tracker=?",tracker);
      serial = db.queryForObject("SELECT last_number FROM tnv_trackers.counters WHERE tracker=?",Integer.class,tracker);
      db.update("""
          INSERT INTO tnv_trackers.activities(tracker,serial_no,asm_id,asm_name,city,start_date,end_date,status,
            purpose,brand,store_name,display_type,outlet_location,allocated_by_name,photo,updated_by,store_manager_id,channel,zone)
            VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
          """,tracker,serial,asmId,name,city,input.start(),input.end(),input.status(),purpose,brand,store,display,location,
          travel ? null : Objects.toString(allocatedBy,actor.name()),jpeg,actor.id(),
          AccessRoles.BRAND_MANAGER.equals(actor.role()) ? actor.id() : null,channel,zone);
    } else {
      int changed = db.update("""
          UPDATE tnv_trackers.activities SET asm_id=?,asm_name=?,city=?,start_date=?,end_date=?,status=?,purpose=?,
            brand=?,store_name=?,display_type=?,outlet_location=COALESCE(?,outlet_location),
            allocated_by_name=COALESCE(?,allocated_by_name),photo=CASE WHEN ? THEN ? ELSE photo END,
            updated_by=?,updated_at=CURRENT_TIMESTAMP,revision=revision+1,
            channel=COALESCE(?,channel),zone=COALESCE(?,zone)
          WHERE tracker=? AND serial_no=? AND revision=? AND deleted_at IS NULL AND (? OR asm_id=? OR store_manager_id=?)
          """,asmId,name,city,input.start(),input.end(),input.status(),purpose,brand,store,display,location,allocatedBy,
          jpeg!=null || input.removePhoto(),jpeg,actor.id(),channel,zone,tracker,serial,input.revision(),admin,actor.id(),actor.id());
      if (changed != 1) throw new ResponseStatusException(HttpStatus.CONFLICT,"Activity changed or unavailable. Refresh and try again.");
    }
    return Map.of("serial",serial);
  }

  private String choice(String value, Set<String> options, String label) {
    if (value == null || value.isBlank()) return null;
    if (!options.contains(value)) throw invalid("Choose a valid " + label + ".");
    return value;
  }

  private String field(String value,int max,String label) {
    String text = Objects.toString(value,"").strip();
    if (text.isEmpty() || text.length()>max) throw invalid("Enter "+label+" (up to "+max+" characters).");
    return text;
  }
  private ResponseStatusException invalid(String message) {
    return new ResponseStatusException(HttpStatus.BAD_REQUEST,message);
  }
}
