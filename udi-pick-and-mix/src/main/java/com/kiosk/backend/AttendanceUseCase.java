package com.kiosk.backend;

import java.time.*;
import java.util.*;

interface AttendanceUseCase {
  Map<String,Object> today(Principal r);
  List<Map<String,Object>> attendanceHistory(Principal r);
  Map<String,String> attendanceResets(Principal r);
  List<Map<String,Object>> targets(Principal r);
  List<Map<String,Object>> events(Principal r, Map<String, List<Map<String,Object>>> body);
  Map<String,Integer> savePunchTimes(Principal request, Map<String, List<Map<String,Object>>> body);
  Map<String,Object> locationStatus(Principal r, Map<String,String> b);
  List<String> savePunches(Principal request, Map<String, List<Map<String,String>>> body);
  List<Map<String,Object>> adminPresence(Principal request, LocalDate from, LocalDate to, String promoterId);
  Map<String,Object> attendanceDetails(Principal request, String promoterId, LocalDate day);
  void deleteAttendance(Principal request, String promoterId, LocalDate day);
}
