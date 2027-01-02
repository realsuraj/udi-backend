package com.kiosk.backend;

import com.kiosk.backend.tnvtracker.domain.ActivityRules;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;

import com.kiosk.backend.TrackerRepository.ActivityWrite;
import com.kiosk.backend.TrackerRepository.Scope;

@org.springframework.stereotype.Service
class TrackerService implements TrackerUseCase {
  private static final Set<String> CHANNELS = Set.of("MT", "GT", "Ecom");
  private final TrackerRepository records;

  TrackerService(TrackerRepository records) { this.records = records; }

  private Principal authorize(Principal actor, String tracker) {
    if (actor == null
        || !AccessRoles.isEmployee(actor.role()))
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Tracker access required.");
    if (!Set.of("travel","visibility").contains(tracker))
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown tracker.");
    return actor;
  }

  @Override
  public Map<String,Object> list(Principal request, String tracker, int year, boolean personal) {
    var actor = authorize(request,tracker);
    if (year < 1900 || year > 9999) throw invalid("Invalid year.");
    var rows = records.activities(tracker, year, personal ? Scope.PERSONAL : Scope.ALL, actor);
    boolean manager = AccessRoles.canManageField(actor.role());
    boolean assignedEditor = AccessRoles.ASM.equals(actor.role()) ||
        (AccessRoles.BRAND_MANAGER.equals(actor.role()) && "visibility".equals(tracker));
    for (var row : rows) {
      // Existing mobile builds and web filters still consume the legacy keys.
      row.put("asmId", row.get("userId"));
      row.put("asmName", row.get("userName"));
      var storeManager = row.remove("storeManagerId");
      boolean assigned = actor.id().equals(row.get("userId")) || actor.id().equals(storeManager);
      row.put("canEdit", personal || manager || (assignedEditor && assigned));
      row.put("canDelete", personal || "SUPER_ADMIN".equals(actor.role()) || (assignedEditor && assigned));
    }
    var people = personal ? List.of(Map.of("id",actor.id(),"name",actor.name())) : records.people(true, actor);
    return Map.of("rows",rows,"people",people,"zoneStates",BusinessZones.STATES,"masters",tracker.equals("visibility") ? masters() : Map.of());
  }

  private Map<String,Object> masters() {
    return Map.of("brands",records.brands(),
        "stores",records.stores());
  }

  @Override
  public Map<String,Object> listMasters(Principal request, String tracker) {
    var actor = authorize(request,tracker);
    if (!AccessRoles.canManageField(actor.role()) || !"visibility".equals(tracker))
      throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Administrator access required.");
    return masters();
  }

  @Transactional
  @Override
  public Map<String,Object> addMaster(Principal request, String tracker, Master input) {
    var actor = authorize(request,tracker);
    if (!AccessRoles.canManageField(actor.role()) || !"visibility".equals(tracker))
      throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Administrator access required.");
    // Serialize new names, including concurrent requests with different capitalization.
    records.lockMasters();
    int added;
    if ("brand".equals(input.type())) {
      var name = field(input.name(),120,"brand");
      added = records.addBrand(name);
    } else if ("store".equals(input.type())) {
      var name = field(input.name(),160,"store");
      var city = IndiaCityCatalog.require(input.city());
      added = records.addStore(name, city);
    } else throw invalid("Choose brand or store.");
    if (added==0) throw new ResponseStatusException(HttpStatus.CONFLICT,"This entry already exists. Refresh the list.");
    return masters();
  }

  @Transactional
  @Override
  public Map<String,Object> editMaster(Principal request, String tracker, Master input) {
    requireOwner(request,tracker);
    if (!"visibility".equals(tracker) || !"brand".equals(Objects.toString(input.type(),"")))
      throw invalid("Only Store Visibility brands can be edited.");
    records.lockMasters();
    var previousName=field(input.previousName(),120,"brand");
    var name=field(input.name(),120,"brand");
    var existing=records.lockBrand(previousName);
    if (existing.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Brand no longer exists. Refresh the list.");
    var current=existing.get(0);
    if (name.equals(current)) return masters();
    Integer duplicate=records.duplicates(name, current);
    if (duplicate!=null && duplicate>0)
      throw new ResponseStatusException(HttpStatus.CONFLICT,"A brand with this name already exists.");
    records.renameBrand(name, current);
    return masters();
  }

  @Transactional
  @Override
  public Map<String,Object> deleteMaster(Principal request, String tracker, Master input) {
    requireOwner(request,tracker);
    if (!"visibility".equals(tracker)) throw invalid("Choose Store Visibility.");
    try {
      int deleted = switch (Objects.toString(input.type(),"")) {
        case "brand" -> records.removeBrand(input.name());
        case "store" -> records.removeStore(input.name(), input.city());
        default -> throw invalid("Choose brand or store.");
      };
      if (deleted==0) throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Entry already removed.");
    } catch (DataIntegrityViolationException error) {
      throw new ResponseStatusException(HttpStatus.CONFLICT,"This entry is linked to display history and cannot be removed.");
    }
    return masters();
  }

  private Principal requireOwner(Principal request,String tracker) {
    var actor=authorize(request,tracker);
    if (!"SUPER_ADMIN".equals(actor.role()))
      throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Only super admins can edit or delete master entries.");
    return actor;
  }

  @Transactional
  @Override
  public void delete(Principal request, String tracker, int serial, int revision, boolean personal, UUID operationId) {
    var actor=authorize(request,tracker);
    boolean owner = "SUPER_ADMIN".equals(actor.role());
    boolean assignedEditor = AccessRoles.ASM.equals(actor.role()) ||
        (AccessRoles.BRAND_MANAGER.equals(actor.role()) && "visibility".equals(tracker));
    if (!personal && !owner && !assignedEditor)
      throw new ResponseStatusException(HttpStatus.FORBIDDEN,"You cannot delete tracker records.");
    if (operationId != null && records.lockUpload(actor.id(),tracker,operationId) != null) return;
    int changed=records.delete(actor, tracker, serial, revision, scope(personal, owner));
    if (changed!=1) throw new ResponseStatusException(HttpStatus.CONFLICT,"Activity changed or already removed. Refresh and try again.");
    if (operationId != null) records.acknowledge(actor.id(),tracker,operationId,serial);
  }

  private Scope scope(boolean personal, boolean unrestricted) {
    if (personal) return Scope.PERSONAL;
    return unrestricted ? Scope.ALL : Scope.ASSIGNED;
  }

  @Override
  public byte[] photo(Principal request, String tracker, int serial, String id, boolean personal) {
    var actor = authorize(request,tracker);
    if (!tracker.equals("visibility")) throw invalid("Choose Store Visibility.");
    var results = records.photo(serial, id, scope(personal, AccessRoles.canManageField(actor.role())), actor);
    if (results.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Photo unavailable.");
    return results.get(0);
  }

  @Override
  public List<Map<String,Object>> history(Principal request, String tracker, int serial, boolean personal) {
    var actor = authorize(request,tracker);
    if (!tracker.equals("visibility")) throw invalid("Choose Store Visibility.");
    return records.history(serial, scope(personal,AccessRoles.canManageField(actor.role())), actor);
  }

  @Override
  @Transactional
  public PhotoPolicy photoPolicy(Principal request, String tracker, PhotoPolicy policy) {
    var actor = authorize(request,tracker);
    if (!tracker.equals("visibility") || !AccessRoles.isAdmin(actor.role()))
      throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Administrator access required.");
    if (policy != null) {
      if (!policy.valid()) throw invalid("Choose a valid store photo expiry schedule.");
      records.changeExpiry(policy);
    }
    return records.photoPolicy();
  }

  @Transactional
  @Override
  public Map<String,Integer> save(Principal request, String tracker, Activity input, PhotoSource photo, boolean personal, UUID operationId) {
    var actor = authorize(request,tracker);
    boolean admin = AccessRoles.canManageField(actor.role()), travel = tracker.equals("travel");
    if (!(personal || admin || AccessRoles.ASM.equals(actor.role())
        || (AccessRoles.BRAND_MANAGER.equals(actor.role()) && !travel)))
      throw new ResponseStatusException(HttpStatus.FORBIDDEN,"You can view tracker records but cannot edit them.");
    if (operationId != null) {
      var saved = records.lockUpload(actor.id(),tracker,operationId);
      if (saved != null) return Map.of("serial", saved);
    }
    try {
      ActivityRules.validate(travel, input.status(), input.start(), input.end());
    } catch (IllegalArgumentException invalidActivity) {
      throw invalid(invalidActivity.getMessage());
    }
    var userId = personal || AccessRoles.ASM.equals(actor.role()) ? actor.id() : input.userId();
    String name;
    if (AccessRoles.BRAND_MANAGER.equals(actor.role()) && (userId == null || userId.isBlank()))
      throw invalid("Choose a TNV user.");
    if (personal) {
      name = actor.name();
    } else if (userId == null || userId.isBlank()) {
      userId = null;
      name = field(input.userName(),160,"user name");
    } else {
      var people = records.userNames(userId);
      if (people.isEmpty()) throw invalid("Choose an active TNV user.");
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
      if (records.brandCount(brand)==0)
        throw invalid("Choose a brand from the master list.");
      if (input.createOutlet()) {
        // A typed outlet is registered in the same transaction as the authorized display save.
        records.lockMasters();
        var matches=records.matchingStores(store, city);
        if (matches.isEmpty()) {
          records.registerStore(store, city);
        }
        else {
          store=(String)matches.get(0).get("name");
          city=(String)matches.get(0).get("city");
        }
      } else if (records.storeCount(store, city)==0) {
        throw invalid("Choose a store and its city from the master list.");
      }
    }
    if (input.removePhoto()) throw invalid("Replace the display photos with a new set.");
    List<byte[]> photos = List.of();
    if (photo != null) {
      if (travel) throw invalid("Photos are only available for store visibility.");
      photos = photo.read();
    }
    if (!travel && input.serial()==null && photos.isEmpty()) throw invalid("Add at least one store photo.");
    var serial = input.serial();
    if (serial == null) {
      records.increment(tracker);
      serial = records.serial(tracker);
      records.insert(new ActivityWrite(tracker, serial, userId, name, city, input, purpose, brand, store, display, location, allocatedBy, actor, channel, zone, scope(personal, admin), travel));
    } else {
      int changed = records.update(new ActivityWrite(tracker, serial, userId, name, city, input, purpose, brand, store, display, location, allocatedBy, actor, channel, zone, scope(personal, admin), travel));
      if (changed != 1) throw new ResponseStatusException(HttpStatus.CONFLICT,"Activity changed or unavailable. Refresh and try again.");
    }
    if (!travel) records.savePhotos(serial,store,city,actor,photos);
    if (operationId != null) records.acknowledge(actor.id(),tracker,operationId,serial);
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
