package com.kiosk.backend;

import java.util.*;

interface ProductPricingPort {
  List<Map<String,Object>> mobileCatalog(String location, List<String> selected);
  void attachOptions(List<Map<String,Object>> products);
  void save(String productId, Map<String,Object> changes, boolean create);
  void assertCanDelete(String productId);
}
