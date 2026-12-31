package com.kiosk.backend;

import java.util.*;

interface LocationRepository {
  List<Map<String,Object>> list();
  void insert(String id, String name, String city, String zone);
  void update(String id, String name, String city, String zone);
  Map<String,Object> load(String id);
  Map<String,Object> lock(String id);
  Map<String,Object> lockName(String id);
  boolean hasSales(String id);
  boolean hasStock(String id);
  boolean hasBackOfficeStock(String id);
  List<Map<String,Object>> assignedPromoters(String id);
  void delete(String id);
}
