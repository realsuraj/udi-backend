package com.kiosk.backend;

import java.time.*;
import java.util.*;

interface SaleHistory {
  List<Map<String,Object>> historyItems(String saleId);
  Map<String,List<Map<String,Object>>> visibleItems(String promoterId);
  Map<String,List<Map<String,Object>>> confirmedItems(String location, LocalDateTime startUtc, LocalDateTime endUtc);
  String json(Object value);
}
