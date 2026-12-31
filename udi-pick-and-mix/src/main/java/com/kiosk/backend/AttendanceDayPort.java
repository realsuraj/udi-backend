package com.kiosk.backend;

import java.time.*;
import java.util.*;

interface AttendanceDayPort {
  Map<String,String> resets(String promoterId);
  List<Map<String,Object>> targets(String promoterId);
  String promoterName(String promoterId);
  boolean resetSince(String dayId,LocalDateTime punchedAt);
  String ensure(String promoterId,Instant at,Map<String,Object> assignment);
  void updateCurrentSchedule(String promoterId,Instant now,LocalTime starts,LocalTime ends,ZoneId zone,
      int previousIntervalMinutes,int intervalMinutes);
}
