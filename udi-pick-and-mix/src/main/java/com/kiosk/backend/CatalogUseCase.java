package com.kiosk.backend;

import java.time.*;
import java.util.*;

interface CatalogUseCase {
  List<Map<String,Object>> products(Principal request);
  Map<String,Object> inventorySnapshot(Principal request);
  Map<String,Object> inventoryDashboardSnapshot(Principal request);
  List<Map<String,Object>> productsForAdmin(Principal request);
  Map<String,Object> kioskStockHistory(Principal request, String productId, String locationId, LocalDate from, LocalDate to);
  Map<String,Object> addProduct(Principal request, Map<String,Object> body);
  Map<String,Object> editProduct(Principal request, String id, Map<String,Object> body);
  Map<String,Object> editProductStock(Principal request, String id, Map<String,Object> body);
  Map<String,Object> recordPhysicalCount(Principal request, String id, Map<String,Object> body);
  Map<String,Object> editProductMinimumStock(Principal request, String id, Map<String,Object> body);
  void delProduct(Principal request, String id);
}
