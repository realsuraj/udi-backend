package com.kiosk.backend;

import com.kiosk.backend.pickandmix.sales.domain.PackContents;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.transaction.annotation.Transactional;

import java.time.*;
import java.util.*;

import static com.kiosk.backend.AuditEvents.Action.*;
import static com.kiosk.backend.AuditEvents.Resource.*;

import static com.kiosk.backend.StaffAccess.*;

@org.springframework.stereotype.Service
class SalesService implements SalesUseCase {
  private final SaleRepository repository;
  private final SaleHistory history;
  private final CreateSaleUseCase create;
  private final EditSaleUseCase edits;
  private final AuditPort audit;

  SalesService(SaleRepository repository,
      SaleHistory history,
      CreateSaleUseCase create,
      EditSaleUseCase edits,
      AuditPort audit) {
    this.repository = repository;
    this.history = history;
    this.create = create;
    this.edits = edits;
    this.audit = audit;
  }

  @Override
  public Map<String,Object> dashboard(Principal actor) {
    var result = repository.dashboard(require(actor, "PROMOTER").promoterId());
    return Map.of("todayRevenue", result.get("revenue"), "unitsSold", result.get("units"));
  }

  @Override
  @Transactional(readOnly=true, isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
  public List<Map<String,Object>> promoterSales(Principal r) {return saleRecords(require(r,"PROMOTER").promoterId());}

  private List<Map<String,Object>> saleRecords(String promoterId) {
    var sales = repository.visibleSales(promoterId);
    var history = this.history.visibleItems(promoterId);
    for (var sale : sales) {
      String utc = (String) sale.get("createdAt");
      if (promoterId != null) {
        sale.remove("promoterId");
        sale.remove("promoter");
        sale.remove("location");
        sale.remove("saleLocation");
        sale.remove("editVersion");
      }
      sale.put("date",utc.substring(0,10));
      sale.put("time",utc.substring(11,19));
      sale.put("items",history.getOrDefault(sale.get("id"),List.of()));
    }
    return sales;
  }

  @Override
  public Map<String,Object> createSale(Principal r, String key, Map<String,Object> body) {
    try { return create.execute(new CreateSaleUseCase.Command(require(r,"PROMOTER").promoterId(), key,
        body.get("createdAt"), body.get("items"))); }
    catch (SaleConflict error) { throw new ResponseStatusException(HttpStatus.CONFLICT, error.getMessage()); }
    catch (IllegalArgumentException error) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST,error.getMessage()); }
  }

  @Override
  @Transactional(readOnly=true, isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
  public List<Map<String,Object>> sales(Principal request) {
    require(request,"ADMIN");
    var sales = saleRecords(null);
    for (var sale : sales) {
      var items = (List<Map<String,Object>>) sale.get("items");
      sale.put("orderNumber", sale.get("transactionId"));
      sale.put("product", items.stream().map(i -> i.get("productName").toString()).collect(java.util.stream.Collectors.joining(", ")));
      sale.put("quantity", items.stream().mapToLong(i -> ((Number)i.get("quantity")).longValue()).sum());
      sale.put("amount", sale.get("totalAmount"));
    }
    return sales;
  }

  @Override
  @Transactional
  public void deleteSale(Principal request, String id) {
    Principal actor = require(request,"ADMIN");
    var sale = repository.lockSale(id);
    if (sale.get("deletedAt") != null)
      throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Sale was already deleted.");
    String location = Objects.toString(sale.get("locationId"),"");
    var restored = new LinkedHashMap<String,Integer>();
    if ("CONFIRMED".equals(sale.get("status"))) {
      if (location.isBlank())
        throw new ResponseStatusException(HttpStatus.CONFLICT,"This older sale has no recorded store, so its stock cannot be restored safely. Reconcile the store stock before deleting it.");
      var items = this.history.historyItems(id);
      if (items.isEmpty())
        throw new ResponseStatusException(HttpStatus.CONFLICT,"This sale has no item details, so its stock cannot be restored safely.");
      for (var entry : PackContents.stockQuantities(items).entrySet()) {
        if (repository.restoreStock(entry.getKey(), location, entry.getValue())) {
          restored.put(entry.getKey(),entry.getValue());
        }
      }
    }
    if (!repository.markDeleted(id, actor.login(), LocalDateTime.now(ZoneOffset.UTC)))
      throw new ResponseStatusException(HttpStatus.CONFLICT,"Sale changed while it was being deleted. Refresh and try again.");
    sale.remove("deletedAt");
    audit.change(actor,DELETE,SALES,id,sale.get("transactionId").toString(),sale,Map.of(),
        restored.isEmpty() ? Map.of() : Map.of("restoredStock",restored));
  }

  @Override
  @Transactional
  public void editSale(Principal request, String id, SaleEdits.Draft draft) {
    Principal actor=require(request,"SUPER_ADMIN");
    try { edits.save(actor,id,draft); }
    catch (IllegalArgumentException error) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST,error.getMessage()); }
  }
}
