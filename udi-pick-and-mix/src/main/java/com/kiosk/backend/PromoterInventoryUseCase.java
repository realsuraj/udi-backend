package com.kiosk.backend;

import com.fasterxml.jackson.annotation.JsonCreator;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

import static com.kiosk.backend.BackOfficeInventoryService.quantity;

interface PromoterInventoryUseCase {
  enum Balance {
    KIOSK("kioskStock"), BOXES("boxes"), PCS("pcs");
    final String field;
    Balance(String field) { this.field = field; }

    @JsonCreator
    static Balance parse(String value) {
      return "LOOSE_UNITS".equals(value) ? PCS : valueOf(value);
    }

    boolean matchesSaved(String value) {
      return name().equals(value) || (this == PCS && "LOOSE_UNITS".equals(value));
    }
  }
  record Count(UUID submissionId, String locationId, Balance balance, BigDecimal quantity, BigDecimal expectedQuantity,
      BigDecimal expectedUnitsPerBox) {}

  Map<String, Object> inventory(Principal request);
  Map<String, Integer> submit(Principal request, String productId, Count body);
}
