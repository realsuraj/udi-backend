package com.kiosk.backend;

import java.util.*;

interface LocationEvidenceUseCase {
  boolean applyDeviceKiosk(String promoterId, String eventId, Object target);
  Map<String, Object> record(String promoterId, Map<String, ?> event, Map<String,Object> issued);
  boolean reportIssue(String promoterId,String presenceId,String status);
  List<Map<String,Object>> batch(String promoterId, List<Map<String,Object>> events);
  boolean savePunchTime(String promoterId,Map<String,?> event);
  Map<String,Object> today(String promoterId);
  List<Map<String,Object>> history(String promoterId);
}
