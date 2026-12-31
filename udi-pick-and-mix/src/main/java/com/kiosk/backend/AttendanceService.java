package com.kiosk.backend;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.transaction.annotation.Transactional;

import java.time.*;
import java.util.*;

import static com.kiosk.backend.AuditEvents.Action.*;
import static com.kiosk.backend.AuditEvents.Resource.*;

import static com.kiosk.backend.StaffAccess.*;

@org.springframework.stereotype.Service
class AttendanceService implements AttendanceUseCase {
  private final AttendanceDayPort days;
  private final LocationEvidenceUseCase locationEvidence;
  private final AttendanceDayUseCase attendance;
  private final SavePunchUseCase punchWriter;
  private final AuditPort audit;

  AttendanceService(AttendanceDayPort days,
      LocationEvidenceUseCase locationEvidence,
      AttendanceDayUseCase attendance,
      SavePunchUseCase punchWriter,
      AuditPort audit) {
    this.days = days;
    this.locationEvidence = locationEvidence;
    this.attendance = attendance;
    this.punchWriter = punchWriter;
    this.audit = audit;
  }

  @Override
  public Map<String,Object> today(Principal r) {Principal p=require(r,"PROMOTER");return locationEvidence.today(p.promoterId());}

  @Override
  public List<Map<String,Object>> attendanceHistory(Principal r) {Principal p=require(r,"PROMOTER");return locationEvidence.history(p.promoterId());}

  @Override
  public Map<String,String> attendanceResets(Principal r) {
    Principal p=require(r,"PROMOTER");
    return days.resets(p.promoterId());
  }

  @Override
  @Transactional
  public List<Map<String,Object>> events(Principal r, Map<String, List<Map<String,Object>>> body) {Principal p=require(r,"PROMOTER");List<Map<String,Object>> events=body.getOrDefault("events",List.of());if(events.size()>100)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"A location batch may contain at most 100 samples.");return locationEvidence.batch(p.promoterId(),events);}

  @Override
  public Map<String,Integer> savePunchTimes(Principal request, Map<String, List<Map<String,Object>>> body) {
    var promoter=require(request,"PROMOTER");
    var events=body.getOrDefault("events",List.of());
    if(events.size()>100) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"A batch may contain at most 100 punch times.");
    int updated=0;
    for(var event:events) if(locationEvidence.savePunchTime(promoter.promoterId(),event)) updated++;
    return Map.of("updated",updated);
  }

  @Override
  public Map<String,Object> locationStatus(Principal r, Map<String,String> b) {
    var promoter=require(r,"PROMOTER");
    return Map.of("saved",locationEvidence.reportIssue(promoter.promoterId(),b.get("presenceId"),b.get("status")));
  }

  @Override
  @Transactional
  public List<String> savePunches(Principal request, Map<String, List<Map<String,String>>> body) {
    var promoter=require(request,"PROMOTER");
    var punches=body.getOrDefault("punches",List.of());
    if (punches.size()>100) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"A batch may contain at most 100 punches.");
    var saved=new ArrayList<String>();
    for (var punch:punches) if (punchWriter.save(promoter.promoterId(),punch)) saved.add(punch.get("presenceId"));
    return saved;
  }

  @Override
  public List<Map<String,Object>> adminPresence(Principal request, LocalDate from, LocalDate to, String promoterId) {
    requireStaff(request, AccessRoles::isPromoterManager);
    LocalDate until=to==null ? LocalDate.now(ZoneId.of("Asia/Kolkata")) : to;
    return attendance.days(from==null ? until.minusDays(6) : from,until,promoterId);
  }

  @Override
  @Transactional(readOnly=true, isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
  public Map<String,Object> attendanceDetails(Principal request, String promoterId, LocalDate day) {
    requireStaff(request, AccessRoles::isPromoterManager);
    return attendance.detail(promoterId,day);
  }

  @Override
  @Transactional
  public void deleteAttendance(Principal request, String promoterId, LocalDate day) {
    Principal actor=requireStaff(request, AccessRoles::isPromoterManager);
    var deleted=attendance.deleteEvidence(promoterId,day);
    if(deleted.gpsFixes()+deleted.punches()>0) {
      String name = days.promoterName(promoterId);
      audit.record(actor,DELETE,ATTENDANCE,promoterId+"/"+day,name+" Â· "+day,
          Map.of("gpsFixes",deleted.gpsFixes(),"reportedPunches",deleted.punches()));
    }
  }

  @Override
  public List<Map<String,Object>> targets(Principal r) {
    return days.targets(require(r, "PROMOTER").promoterId());
  }
}
