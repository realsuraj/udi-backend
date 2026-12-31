package com.kiosk.backend;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.transaction.annotation.Transactional;

import java.time.*;
import java.util.*;

import static com.kiosk.backend.AuditEvents.Action.*;
import static com.kiosk.backend.AuditEvents.Resource.*;

import static com.kiosk.backend.StaffAccess.*;

@org.springframework.stereotype.Service
class LocationService implements LocationUseCase {
  private final LocationRepository locations;
  private final AuditPort audit;

  LocationService(LocationRepository locations,
      AuditPort audit) {
    this.locations = locations;
    this.audit = audit;
  }

  @Override
  public List<Map<String,Object>> locations(Principal request) {
    requireStaff(request, AccessRoles::isStaff);
    return locations.list();
  }

  @Override
  @Transactional
  public Map<String,Object> addLocation(Principal request, Map<String,Object> body) {
    Principal actor = requireStaff(request, AccessRoles::isStaff);
    String name = locationName(body);
    String city = IndiaCityCatalog.require(body.get("city"));
    String zone = BusinessZones.optional(body.get("zone"));
    String id = UUID.randomUUID().toString();
    try { locations.insert(id, name, city, zone); }
    catch (DuplicateKeyException error) { throw duplicateLocation(); }
    var saved = locations.load(id);
    audit.change(actor,CREATE,LOCATION,id,name,Map.of(),saved,Map.of());
    saved.put("id",id);
    return saved;
  }

  @Override
  @Transactional
  public Map<String,Object> editLocation(Principal request, String id, Map<String,Object> body) {
    Principal actor = require(request,"ADMIN");
    String name = locationName(body);
    String city = IndiaCityCatalog.require(body.get("city"));
    var before = locations.lock(id);
    String zone = body.containsKey("zone") ? BusinessZones.optional(body.get("zone")) : (String)before.get("zone");
    try { locations.update(id, name, city, zone); }
    catch (DuplicateKeyException error) { throw duplicateLocation(); }
    var saved = locations.load(id);
    audit.change(actor,UPDATE,LOCATION,id,name,before,saved,Map.of());
    saved.put("id",id);
    return saved;
  }

  private static String locationName(Map<String,Object> body) {
    String name = Objects.toString(body.get("name"),"").trim();
    if (name.isBlank() || name.length()>160)
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Store name is required and must be 160 characters or fewer.");
    return name;
  }

  private static ResponseStatusException duplicateLocation() {
    return new ResponseStatusException(HttpStatus.CONFLICT,"A store with this name already exists.");
  }

  @Override
  @Transactional
  public void deleteLocation(Principal request, String id) {
    Principal actor = require(request,"ADMIN");
    var location = locations.lockName(id);
    if (locations.hasSales(id))
      throw new ResponseStatusException(HttpStatus.CONFLICT,"This store has sales history and cannot be deleted.");
    if (locations.hasStock(id)) {
      throw new ResponseStatusException(HttpStatus.CONFLICT,"This store still has stock. Reconcile its quantities before deleting it.");
    }
    if (locations.hasBackOfficeStock(id)) {
      throw new ResponseStatusException(HttpStatus.CONFLICT,"This store still has back-office stock. Reconcile its quantities before deleting it.");
    }
    var promoters = locations.assignedPromoters(id);
    locations.delete(id);
    audit.change(actor,DELETE,LOCATION,id,location.get("name").toString(),location,Map.of(),
        promoters.isEmpty() ? Map.of() : Map.of("promotersUnassigned",promoters));
  }
}
