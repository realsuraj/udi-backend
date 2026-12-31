package com.kiosk.backend;

import com.kiosk.backend.pickandmix.sales.domain.SaleOrder;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;

interface SaleRepository {
  record Existing(String promoterId, String transactionId) {}
  record Sale(String id, String transactionId, String promoterId, LocalDateTime createdAt,
              BigDecimal total, String key, String location, List<SaleOrder.Line> items) {}

  Optional<Existing> findByKey(String key);
  String locationFor(String promoterId);
  boolean deductStock(String product, String location, int quantity);
  void save(Sale sale);
  Map<String,Object> dashboard(String promoterId);
  List<Map<String,Object>> visibleSales(String promoterId);
  Map<String,Object> lockSale(String id);
  boolean restoreStock(String product, String location, int quantity);
  boolean markDeleted(String id, String login, LocalDateTime at);
}
