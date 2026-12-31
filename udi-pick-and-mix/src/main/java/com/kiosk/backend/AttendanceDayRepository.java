package com.kiosk.backend;

import org.springframework.jdbc.core.JdbcTemplate;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;

/** The identity and assignment of a work day are shared by online and imported evidence. */
@org.springframework.stereotype.Service
class AttendanceDayRepository implements AttendanceDayPort {
  private final JdbcTemplate db;
  AttendanceDayRepository(JdbcTemplate db) { this.db=db; }
  @Override
  public boolean resetSince(String dayId,LocalDateTime punchedAt) {
    var resets=db.queryForList("SELECT reset_at FROM attendance_days WHERE id=? FOR UPDATE",Timestamp.class,dayId);
    return !resets.isEmpty() && resets.get(0)!=null && !punchedAt.isAfter(resets.get(0).toLocalDateTime());
  }

  @Override
  public String ensure(String promoterId,Instant at,Map<String,Object> assignment) {
    var schedule=new ShiftSchedule(LocationEvidenceService.time(assignment.get("shiftStart")),
        LocationEvidenceService.time(assignment.get("shiftEnd")),LocationEvidenceService.zone(assignment.get("timezone")));
    Instant now=Instant.now();
    LocalDate day=schedule.workDate(at);
    boolean currentDay=day.equals(schedule.workDate(now));
    String id=promoterId+"/"+day;
    if(currentDay) {
      var configured=db.query("""
          SELECT shift_starts_at,shift_ends_at,shift_timezone FROM promoters
          WHERE id=? AND NOT EXISTS (SELECT 1 FROM attendance_days WHERE id=?)
          """,(row,index) -> new ShiftSchedule(row.getTime(1).toLocalTime(),row.getTime(2).toLocalTime(),
          LocationEvidenceService.zone(row.getString(3))),promoterId,id);
      if(!configured.isEmpty() && day.equals(configured.get(0).workDate(now))) schedule=configured.get(0);
    }
    int target=assignment.get("target_minutes") instanceof Number n ? n.intValue()
        : ((Number)assignment.getOrDefault("target_hours",8)).intValue()*60;
    db.update("""
        INSERT INTO attendance_days(id,promoter_id,work_date,location_id,location_name,timezone,shift_start,shift_end,target_minutes,presence_interval_minutes)
        SELECT ?,?,?,?,?,?,?,?,?,CASE WHEN ? THEN p.presence_interval_minutes ELSE ? END
        FROM promoters p WHERE p.id=? ON CONFLICT DO NOTHING
        """,id,promoterId,java.sql.Date.valueOf(day),assignment.get("location_id"),assignment.get("location"),schedule.zone().getId(),
        schedule.start(day),schedule.end(day),
        target,currentDay,LocationEvidenceService.presenceInterval(assignment.get("presence_interval_minutes")),promoterId);
    return id;
  }

  @Override
  public void updateCurrentSchedule(String promoterId,Instant now,LocalTime starts,LocalTime ends,ZoneId zone,
      int previousIntervalMinutes,int intervalMinutes) {
    var schedule=new ShiftSchedule(starts,ends,zone);
    LocalDate day=schedule.workDate(now);
    var workDate=java.sql.Date.valueOf(day);
    if(previousIntervalMinutes!=intervalMinutes) {
      db.update("""
          INSERT INTO attendance_interval_changes(promoter_id,work_date,effective_at,previous_minutes,interval_minutes)
          VALUES(?,?,?,?,?)
          """,promoterId,workDate,now.atOffset(ZoneOffset.UTC),previousIntervalMinutes,intervalMinutes);
    }
    var shiftStart=schedule.start(day);
    var shiftEnd=schedule.end(day);
    db.update("""
        UPDATE attendance_days SET shift_start=?,shift_end=?,timezone=?,presence_interval_minutes=?
        WHERE promoter_id=? AND work_date=?
          AND (shift_start<>? OR shift_end<>? OR timezone<>? OR presence_interval_minutes<>?)
        """,shiftStart,shiftEnd,zone.getId(),intervalMinutes,promoterId,workDate,
        shiftStart,shiftEnd,zone.getId(),intervalMinutes);
  }

  private record ShiftSchedule(LocalTime starts,LocalTime ends,ZoneId zone) {
    LocalDate workDate(Instant at) {
      return LocationEvidenceService.workDate(at.atZone(zone).toLocalDateTime(),starts,ends);
    }

    Timestamp start(LocalDate day) { return timestamp(day,starts); }

    Timestamp end(LocalDate day) { return timestamp(ends.isAfter(starts) ? day : day.plusDays(1),ends); }

    private Timestamp timestamp(LocalDate day,LocalTime time) {
      return Timestamp.valueOf(day.atTime(time).atZone(zone).withZoneSameInstant(ZoneOffset.UTC).toLocalDateTime());
    }
  }

  static Map<String,Object> issued(Map<String,Object> profile) {
    var result=new HashMap<String,Object>();
    result.put("location_id",profile.get("locationId"));result.put("location",profile.get("locationName"));
    result.put("timezone",profile.getOrDefault("shiftTimezone","Asia/Kolkata"));
    result.put("shiftStart",profile.getOrDefault("shiftStartsAt","09:00"));
    result.put("shiftEnd",profile.getOrDefault("shiftEndsAt","17:00"));
    result.put("target_minutes",profile.getOrDefault("expectedMinutes",480));
    result.put("presence_interval_minutes",LocationEvidenceService.presenceInterval(profile.get("presenceIntervalMinutes")));
    return result;
  }

  @Override
  public Map<String,String> resets(String promoterId) {
    var resets=new LinkedHashMap<String,String>();
    db.query("SELECT id,reset_at FROM attendance_days WHERE promoter_id=? AND reset_at IS NOT NULL",row -> {
      resets.put(row.getString("id"),row.getTimestamp("reset_at").toLocalDateTime().toInstant(ZoneOffset.UTC).toString());
    },promoterId);
    return resets;
  }

  @Override
  public String promoterName(String promoterId) {
    return db.queryForObject("SELECT name FROM promoters WHERE id=?", String.class, promoterId);
  }

  @Override
  public List<Map<String,Object>> targets(String promoterId) {
    return db.queryForList("""
      SELECT incentive_type AS "targetType",'PROMOTER' AS "scopeType",
        CASE WHEN incentive_type='DAILY_TARGET' THEN 'DAILY' ELSE 'MONTHLY' END AS "periodType",
        period_start AS "periodStart",period_end AS "periodEnd",target_quantity AS "targetValue",
        actual_quantity AS "actualValue",actual_quantity*100.0/target_quantity AS "achievementPercent"
      FROM pick_and_mix.incentive_progress WHERE promoter_id=? AND NOT completed AND target_quantity IS NOT NULL
      """,promoterId);
  }
}
