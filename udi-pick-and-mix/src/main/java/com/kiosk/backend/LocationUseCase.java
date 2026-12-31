package com.kiosk.backend;

import java.util.*;

interface LocationUseCase {
  List<Map<String,Object>> locations(Principal request);
  Map<String,Object> addLocation(Principal request, Map<String,Object> body);
  Map<String,Object> editLocation(Principal request, String id, Map<String,Object> body);
  void deleteLocation(Principal request, String id);
}
