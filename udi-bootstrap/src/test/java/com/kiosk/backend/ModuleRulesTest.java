package com.kiosk.backend;

import com.kiosk.backend.finance.domain.FinanceAmount;
import com.kiosk.backend.pickandmix.sales.domain.SaleOrder;
import com.kiosk.backend.tnvtracker.domain.ActivityRules;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ModuleRulesTest {
  @Test void saleRetryDoesNotTouchStockOrReprice() {
    var sales = mock(SaleRepository.class);
    var pricing = mock(ProductPricingPort.class);
    var service = new CreateSaleService(sales, pricing);
    when(sales.findByKey("key")).thenReturn(Optional.of(new SaleRepository.Existing("owner", "SALE-1")));
    assertEquals(Map.of("transactionId", "SALE-1"),
        service.execute(new CreateSaleUseCase.Command("owner", "key", null, null)));
    assertThrows(SaleConflict.class,
        () -> service.execute(new CreateSaleUseCase.Command("other", "key", null, null)));
    verify(sales, times(2)).findByKey("key");
    verifyNoMoreInteractions(sales, pricing);
  }

  @Test void packUsesCatalogPriceAndCountsChildren() {
    var order = SaleOrder.price(List.of(Map.of("productId", "parent", "quantity", 2,
            "children", List.of(Map.of("productId", "child", "quantity", 6)))),
        Map.of("parent", Map.of("name", "Pack", "sku", "P", "sellingPrice", "12.15", "totalQuantity", 3),
            "child", Map.of("id", "child", "role", "CHILD", "name", "Piece", "sku", "C", "parentIds", List.of("parent"))));
    assertEquals(new BigDecimal("24.30"), order.total());
    assertEquals(Map.of("parent", 2, "child", 6), order.stock());
  }

  @Test void financeFiltersRetainPrecisionAndRejectExtremeScale() {
    assertEquals(new BigDecimal("0.000000000000000001"), FinanceAmount.parseFilter("1E-18"));
    assertThrows(IllegalArgumentException.class, () -> FinanceAmount.parseFilter("1E-19"));
    assertThrows(IllegalArgumentException.class, () -> FinanceAmount.parseFilter("1E40"));
  }

  @Test void activityStatusAndDatesMustMatchTracker() {
    var start = LocalDate.of(2026, 1, 1);
    ActivityRules.validate(false, "Live", start, start);
    assertThrows(IllegalArgumentException.class, () -> ActivityRules.validate(true, "Live", start, start));
    assertThrows(IllegalArgumentException.class, () -> ActivityRules.validate(true, "Planned", start, start.minusDays(1)));
  }
}
