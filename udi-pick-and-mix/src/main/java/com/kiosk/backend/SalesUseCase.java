package com.kiosk.backend;

import java.util.*;

interface SalesUseCase {
  Map<String,Object> dashboard(Principal r);
  List<Map<String,Object>> promoterSales(Principal r);
  Map<String,Object> createSale(Principal r, String key, Map<String,Object> body);
  List<Map<String,Object>> sales(Principal request);
  void deleteSale(Principal request, String id);
  void editSale(Principal request, String id, SaleEdits.Draft draft);
}
