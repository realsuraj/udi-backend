package com.kiosk.backend;

import com.fasterxml.jackson.annotation.JsonAlias;

import java.math.BigDecimal;
import java.util.Map;

interface BackOfficeInventoryUseCase {
  record BoxStock(BigDecimal boxes, BigDecimal expectedBoxes, @JsonAlias("looseMinis") BigDecimal pcs,
      @JsonAlias("expectedLooseMinis") BigDecimal expectedPcs,
      BigDecimal expectedUnitsPerBox, BigDecimal unitsPerBox) {}
  record BoxSize(BigDecimal unitsPerBox, BigDecimal expectedUnitsPerBox) {}
  record Transfer(String requestId, String locationId, String productId, BigDecimal boxes, BigDecimal expectedUnitsPerBox,
      @JsonAlias("looseUnits") BigDecimal pcs) {}

  Map<String, Object> inventory(Principal request);
  void setBoxSize(Principal request, String productId, BoxSize body);
  void setStock(Principal request, String locationId, String productId, BoxStock body);
  Map<String, Integer> transfer(Principal request, Transfer body);
}
