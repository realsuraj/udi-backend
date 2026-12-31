package com.kiosk.backend;

import com.kiosk.backend.pickandmix.sales.domain.SaleOrder;
import java.time.*;
import java.util.*;

@org.springframework.stereotype.Service
class CreateSaleService implements CreateSaleUseCase {
  private final SaleRepository sales;
  private final ProductPricingPort pricing;

  CreateSaleService(SaleRepository sales, ProductPricingPort pricing) {
    this.sales = sales;
    this.pricing = pricing;
  }

  @Override
  @org.springframework.transaction.annotation.Transactional
  public Map<String,Object> execute(Command command) {
    String promoterId = command.promoterId();
    String key = command.key();
    if (key != null) {
      var existing = sales.findByKey(key);
      if (existing.isPresent()) {
        if (!promoterId.equals(existing.get().promoterId())) throw new SaleConflict("Sale ID belongs to another promoter.");
        return Map.of("transactionId", existing.get().transactionId());
      }
    }
    LocalDateTime createdAt = LocalDateTime.now(ZoneOffset.UTC);
    if (command.createdAt() instanceof String timestamp) {
      try {
        createdAt = LocalDateTime.ofInstant(java.time.Instant.parse(timestamp), ZoneOffset.UTC);
      } catch (java.time.format.DateTimeParseException error) {
        throw new IllegalArgumentException("Invalid sale date.");
      }
      if (createdAt.isAfter(LocalDateTime.now(ZoneOffset.UTC).plusMinutes(5)))
        throw new IllegalArgumentException("Sale date cannot be in the future.");
    }
    String location = sales.locationFor(promoterId);
    if (location.isBlank()) throw new IllegalArgumentException("Assign a kiosk before recording sales.");
    if (!(command.items() instanceof List<?> items) || items.isEmpty() || items.size()>50) throw new IllegalArgumentException("A sale must contain 1 to 50 parents.");
    var catalog = new HashMap<String,Map<String,Object>>();
    pricing.mobileCatalog(location,null).forEach(product -> catalog.put(product.get("id").toString(),product));
    var order = SaleOrder.price(items, catalog);
    // Deduct in product ID order so concurrent sales acquire locks consistently.
    for (var entry : order.stock().entrySet()) {
      if (!sales.deductStock(entry.getKey(), location, entry.getValue()))
        throw new SaleConflict("Insufficient stock for " + catalog.get(entry.getKey()).get("name") + " at this kiosk.");
    }
    String saleId=UUID.randomUUID().toString(), transactionId="SALE-"+UUID.randomUUID().toString().substring(0,8).toUpperCase();
    sales.save(new SaleRepository.Sale(saleId, transactionId, promoterId, createdAt, order.total(), key, location, order.lines()));
    return Map.of("transactionId",transactionId,"totalAmount",order.total(),"status","CONFIRMED");
  }
}
