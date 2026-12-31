package com.kiosk.backend;

import java.time.*;
import java.util.*;

interface AttendanceDayUseCase {
  List<Map<String,Object>> days(LocalDate from,LocalDate to,String promoterId);
  Map<String,Object> detail(String promoterId,LocalDate day);
  AttendanceDayService.DeletedEvidence deleteEvidence(String promoterId,LocalDate date);
  Map<String,Object> today(String promoterId);
  List<Map<String,Object>> history(String promoterId);
}
