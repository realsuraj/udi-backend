package com.kiosk.backend;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.transaction.annotation.Transactional;

import java.time.*;
import java.math.BigDecimal;
import java.util.*;

import static com.kiosk.backend.AuditEvents.Action.*;
import static com.kiosk.backend.AuditEvents.Resource.*;

import static com.kiosk.backend.StaffAccess.*;

@org.springframework.stereotype.Service
class CatalogService implements CatalogUseCase {
  private final JdbcTemplate db;
  private final ProductPricingPort productPricing;
  private final AuditPort audit;

  CatalogService(JdbcTemplate db,
      ProductPricingPort productPricing,
      AuditPort audit) {
    this.db = db;
    this.productPricing = productPricing;
    this.audit = audit;
  }

  @Override
  public List<Map<String,Object>> products(Principal request) {
    Principal p=require(request,"PROMOTER");
    String location=Objects.toString(JdbcRows.one(db, "SELECT location_id FROM promoters WHERE id=?",p.promoterId()).get("location_id"),"");
    if(location.isBlank()) throw new ResponseStatusException(HttpStatus.CONFLICT,"Assign a kiosk before loading its inventory.");
    return productPricing.mobileCatalog(location,null);
  }

  private Map<String,Object> adminProduct(String id) { return adminProducts(id).get(0); }

  private List<Map<String,Object>> adminProducts(String productId) {
    String query = """
        SELECT p.id,p.sku,p.name,p.image_url AS "imageUrl",c.name AS category,p.category_id AS "categoryId",
               p.product_role AS "role",p.total_quantity AS "totalQuantity",p.minimum_stock AS "minimumStock",
               p.back_office_minimum_stock AS "backOfficeMinimumStock",p.total_minimum_stock AS "totalMinimumStock",
               p.units_per_carton AS "unitsPerBox",p.available_at_all_locations,
               p.price,p.status,p.product_type AS "productType"
        FROM products p LEFT JOIN product_categories c ON c.id=p.category_id
        """;
    var products = productId == null ? db.queryForList(query+ProductPricingService.CATALOG_ORDER) : db.queryForList(query+" WHERE p.id=?",productId);
    var locations = db.queryForList("SELECT id,name FROM locations ORDER BY name");
    var availableLocations = new HashMap<String,List<String>>();
    String assignmentQuery = "SELECT product_id,location_id FROM product_available_locations";
    for (var row : productId == null ? db.queryForList(assignmentQuery + " ORDER BY location_id")
        : db.queryForList(assignmentQuery + " WHERE product_id=? ORDER BY location_id",productId)) {
      availableLocations.computeIfAbsent((String)row.get("product_id"), key -> new ArrayList<>())
          .add((String)row.get("location_id"));
    }
    var balances = new HashMap<String,Map<String,Integer>>();
    String stockQuery = "SELECT product_id,location_id,stock FROM product_location_stock";
    for (var row : productId == null ? db.queryForList(stockQuery) : db.queryForList(stockQuery+" WHERE product_id=?",productId)) {
      balances.computeIfAbsent(row.get("product_id").toString(), k -> new HashMap<>())
          .put(row.get("location_id").toString(), ((Number)row.get("stock")).intValue());
    }
    var minimums = new HashMap<Object,Map<Object,Map<String,Integer>>>();
    String minimumQuery = "SELECT product_id,location_id,area,minimum_stock FROM product_location_stock_minimums";
    for (var row : productId == null ? db.queryForList(minimumQuery) : db.queryForList(minimumQuery+" WHERE product_id=?",productId)) {
      minimums.computeIfAbsent(row.get("product_id"), key -> new HashMap<>())
          .computeIfAbsent(row.get("location_id"), key -> new HashMap<>())
          .put("KIOSK".equals(row.get("area")) ? "minimumStock" : "backOfficeMinimumStock",
              ((Number) row.get("minimum_stock")).intValue());
    }
    for (var product : products) {
      var stock = balances.getOrDefault(product.get("id"), Map.of());
      var locationIds = Boolean.TRUE.equals(product.remove("available_at_all_locations")) ? null
          : availableLocations.getOrDefault(product.get("id"), List.of());
      product.put("locationIds", locationIds);
      var rows = new ArrayList<Map<String,Object>>();
      var summary = new StringJoiner(" / ");
      for (var location : locations) {
        String id = location.get("id").toString();
        if (locationIds != null && !locationIds.contains(id)) continue;
        int quantity = stock.getOrDefault(id,0);
        var overrides = minimums.getOrDefault(product.get("id"), Map.of()).getOrDefault(id, Map.of());
        rows.add(Map.of("locationId",id,"locationName",location.get("name"),"stock",quantity,
            "recorded",stock.containsKey(id),"minimumOverrides",overrides));
        summary.add(location.get("name") + ": " + (stock.containsKey(id) ? quantity : "Not entered"));
      }
      product.put("stock", stock.values().stream().mapToLong(Integer::longValue).sum());
      product.put("locationStocks", rows);
      product.put("stockByLocation", summary.toString());
    }
    productPricing.attachOptions(products);
    return products;
  }

  @Override
  @Transactional(readOnly=true, isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
  public Map<String,Object> inventorySnapshot(Principal request) {
    require(request,"SUPER_ADMIN");
    return inventoryBalances();
  }

  @Override
  @Transactional(readOnly=true, isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
  public Map<String,Object> inventoryDashboardSnapshot(Principal request) {
    requireStaff(request, AccessRoles::isInventoryManager);
    return inventoryBalances();
  }

  private Map<String,Object> inventoryBalances() {
    return Map.of("products", adminProducts(null), "locations", db.queryForList("SELECT id,name FROM locations ORDER BY name"),
        "office", BackOfficeInventoryService.readInventory(db));
  }

  @Override
  public List<Map<String,Object>> productsForAdmin(Principal request) {
    requireStaff(request, AccessRoles::isStaff);
    return adminProducts(null);
  }

  @Override
  @Transactional(readOnly=true, isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
  public Map<String,Object> kioskStockHistory(Principal request, String productId, String locationId, LocalDate from, LocalDate to) {
    requireStaff(request, AccessRoles::isInventoryManager);
    if (to.isBefore(from) || java.time.temporal.ChronoUnit.DAYS.between(from,to) >= 366)
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Select a date range of up to 366 days.");
    var zone = ZoneId.of("Asia/Kolkata");
    var start = from.atStartOfDay(zone).toOffsetDateTime();
    var end = to.plusDays(1).atStartOfDay(zone).toOffsetDateTime();
    var opening = db.queryForList("""
        SELECT balance FROM kiosk_stock_history
        WHERE product_id=? AND location_id=? AND observed_at<?
        ORDER BY observed_at DESC,id DESC LIMIT 1
        """, Integer.class,productId,locationId,start);
    var days = db.queryForList("""
        SELECT day::text AS date, MIN(balance) AS low, MAX(balance) AS high,
               (ARRAY_AGG(balance ORDER BY observed_at,id))[1] AS first,
               (ARRAY_AGG(balance ORDER BY observed_at DESC,id DESC))[1] AS close
        FROM (
          SELECT CAST(observed_at AT TIME ZONE 'Asia/Kolkata' AS DATE) AS day, observed_at,id,balance
          FROM kiosk_stock_history
          WHERE product_id=? AND location_id=? AND observed_at>=? AND observed_at<?
        ) observations
        GROUP BY day ORDER BY day
        """,productId,locationId,start,end);
    var result = new LinkedHashMap<String,Object>();
    result.put("opening",opening.isEmpty() ? null : opening.get(0));
    result.put("days",days);
    return result;
  }

  @Override
  @Transactional
  public Map<String,Object> addProduct(Principal request, Map<String,Object> body) {
    Principal actor = requireStaff(request, AccessRoles::isInventoryManager);
    String id = UUID.randomUUID().toString();
    productPricing.save(id,body,true);
    var product = adminProduct(id);
    audit.change(actor,CREATE,PRODUCT,id,product.get("name").toString(),Map.of(),productFields(product),Map.of());
    return product;
  }

  @Override
  @Transactional
  public Map<String,Object> editProduct(Principal request, String id, Map<String,Object> body) {
    Principal actor = requireStaff(request, AccessRoles::isInventoryManager);
    JdbcRows.one(db, "SELECT id FROM products WHERE id=? FOR UPDATE",id);
    var before = productFields(adminProduct(id));
    productPricing.save(id,body,false);
    var product = adminProduct(id);
    audit.change(actor,UPDATE,PRODUCT,id,product.get("name").toString(),before,productFields(product),Map.of());
    return product;
  }

  private static Map<String,Object> productFields(Map<String,Object> product) {
    var fields = new LinkedHashMap<String,Object>();
    for (String key : List.of("name","sku","categoryId","role","price","totalQuantity","minimumStock",
        "productType","status","imageUrl","parentIds","unitsPerBox","locationIds")) fields.put(key,product.get(key));
    return fields;
  }

  private static int stockValue(Object raw) {
    try {
      if (!(raw instanceof Number number)) throw new ArithmeticException();
      int value = new BigDecimal(number.toString()).intValueExact();
      if (value < 0) throw new ArithmeticException();
      return value;
    } catch (ArithmeticException e) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Stock must be a whole number from 0 to 2,147,483,647.");
    }
  }

  @Override
  @Transactional
  public Map<String,Object> editProductStock(Principal request, String id, Map<String,Object> body) {
    Principal actor = requireStaff(request, AccessRoles::isInventoryManager);
    JdbcRows.one(db, "SELECT id FROM products WHERE id=? FOR UPDATE",id);
    if (!(body.get("stocks") instanceof List<?> requested) || requested.isEmpty())
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Choose a store and stock quantity.");
    var seen = new HashSet<String>();
    var before = new LinkedHashMap<String,Object>();
    var after = new LinkedHashMap<String,Object>();
    for (var value : requested) {
      if (!(value instanceof Map<?,?> row))
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid stock row.");
      String location = Objects.toString(row.get("locationId"),"");
      var kiosk = db.queryForList("SELECT name FROM locations WHERE id=? FOR KEY SHARE",location);
      if (location.isBlank() || !seen.add(location) || kiosk.isEmpty())
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Choose distinct stores from the master list.");
      ProductPricingService.requireAvailableAt(db,id,location);
      int quantity = stockValue(row.get("stock"));
      if (row.containsKey("expectedStock")) {
        db.update("INSERT INTO product_location_stock(product_id,location_id,stock) VALUES(?,?,0) ON CONFLICT DO NOTHING",id,location);
      }
      var balance = db.queryForList("SELECT stock FROM product_location_stock WHERE product_id=? AND location_id=? FOR UPDATE",
          Integer.class,id,location);
      int previous = balance.isEmpty() ? 0 : balance.get(0);
      if (row.containsKey("expectedStock") && previous != stockValue(row.get("expectedStock")) && previous != quantity)
        throw new ResponseStatusException(HttpStatus.CONFLICT,"Store stock changed. Refresh inventory and try again.");
      String label = "Stock at " + kiosk.get(0).get("name");
      before.put(label,previous);
      after.put(label,quantity);
      db.update("""
          INSERT INTO product_location_stock(product_id,location_id,stock) VALUES(?,?,?)
          ON CONFLICT(product_id,location_id) DO UPDATE SET stock=EXCLUDED.stock
          """,id,location,quantity);
      InventoryMovements.record(db, id, location, InventoryMovements.Kind.ADJUSTMENT, (long) quantity - previous);
    }
    var product = adminProduct(id);
    audit.change(actor,UPDATE,INVENTORY,id,product.get("name").toString(),before,after,Map.of("locationIds",seen));
    return product;
  }

  @Override
  @Transactional
  public Map<String,Object> recordPhysicalCount(Principal request, String id, Map<String,Object> body) {
    Principal actor = requireStaff(request, AccessRoles::isInventoryManager);
    String location = Objects.toString(body.get("locationId"), "");
    int quantity = stockValue(body.get("quantity"));
    int expected = stockValue(body.get("expectedStock"));
    String submissionId;
    try { submissionId = UUID.fromString(Objects.toString(body.get("submissionId"), "")).toString(); }
    catch (IllegalArgumentException invalid) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid count submission ID."); }
    JdbcRows.one(db, "SELECT id FROM products WHERE id=? FOR UPDATE", id);
    var previousSubmission = db.queryForList("SELECT product_id,location_id,expected_count,physical_count,actor_login FROM kiosk_inventory_movements WHERE submission_id=?", submissionId);
    if (!previousSubmission.isEmpty()) {
      var saved = previousSubmission.get(0);
      if (!id.equals(saved.get("product_id")) || !location.equals(saved.get("location_id")) ||
          !actor.login().equals(saved.get("actor_login")) || !Objects.equals(expected,saved.get("expected_count")) ||
          !Objects.equals(quantity,saved.get("physical_count")))
        throw new ResponseStatusException(HttpStatus.CONFLICT,"This count submission ID has already been used.");
      return adminProduct(id);
    }
    var kiosk = JdbcRows.one(db, "SELECT name FROM locations WHERE id=? FOR KEY SHARE", location);
    ProductPricingService.requireAvailableAt(db,id,location);
    db.update("INSERT INTO product_location_stock(product_id,location_id,stock) VALUES(?,?,0) ON CONFLICT DO NOTHING",id,location);
    int previous = db.queryForObject("SELECT stock FROM product_location_stock WHERE product_id=? AND location_id=? FOR UPDATE", Integer.class,id,location);
    if (previous != expected)
      throw new ResponseStatusException(HttpStatus.CONFLICT,"Store stock changed. Refresh inventory and recount.");
    if (previous != quantity) db.update("UPDATE product_location_stock SET stock=? WHERE product_id=? AND location_id=?",quantity,id,location);
    InventoryMovements.count(db,id,location,previous,quantity,actor,submissionId);
    var product = adminProduct(id);
    var details = Map.of("location", kiosk.get("name"), "locationId", location, "balance", "KIOSK",
        "expectedCount", previous, "physicalCount", quantity, "source", "Admin physical count");
    if (previous == quantity) audit.record(actor,UPDATE,INVENTORY,id,product.get("name").toString(),details);
    else audit.change(actor,UPDATE,INVENTORY,id,product.get("name").toString(),Map.of("kioskStock",previous),Map.of("kioskStock",quantity),details);
    return product;
  }

  @Override
  @Transactional
  public Map<String,Object> editProductMinimumStock(Principal request, String id, Map<String,Object> body) {
    Principal actor = requireStaff(request, AccessRoles::isInventoryManager);
    var before = JdbcRows.one(db, """
        SELECT minimum_stock AS "minimumStock",back_office_minimum_stock AS "backOfficeMinimumStock",
               total_minimum_stock AS "totalMinimumStock"
        FROM products WHERE id=? FOR UPDATE
        """,id);
    if (body.containsKey("locationId")) {
      String locationId = body.get("locationId") instanceof String location ? location : "";
      if (db.queryForList("""
          SELECT 1 FROM locations l JOIN products p ON p.id=? WHERE l.id=?
          AND (p.available_at_all_locations OR EXISTS (
            SELECT 1 FROM product_available_locations a WHERE a.product_id=p.id AND a.location_id=l.id
          ))
          """,id,locationId).isEmpty())
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Choose a store where the product is available.");
      var areas = Map.of("minimumStock","KIOSK","backOfficeMinimumStock","BACK_OFFICE");
      if (body.containsKey("totalMinimumStock") || areas.keySet().stream().noneMatch(body::containsKey))
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Provide a store or back-office minimum.");
      var previous = new HashMap<String,Object>();
      var updated = new HashMap<String,Object>();
      for (var entry : areas.entrySet()) {
        String key = entry.getKey();
        if (!body.containsKey(key)) continue;
        String area = entry.getValue();
        var existing = db.queryForList("""
            SELECT minimum_stock FROM product_location_stock_minimums WHERE product_id=? AND location_id=? AND area=?
            """,id,locationId,area);
        previous.put(key, existing.isEmpty() ? "Default" : existing.get(0).get("minimum_stock"));
        Object value = body.get(key);
        if (value == null) {
          db.update("DELETE FROM product_location_stock_minimums WHERE product_id=? AND location_id=? AND area=?",id,locationId,area);
          updated.put(key,"Default");
        } else {
          int minimum = stockValue(value);
          if (existing.isEmpty())
            db.update("INSERT INTO product_location_stock_minimums(product_id,location_id,area,minimum_stock) VALUES (?,?,?,?)",
                id,locationId,area,minimum);
          else
            db.update("UPDATE product_location_stock_minimums SET minimum_stock=? WHERE product_id=? AND location_id=? AND area=?",
                minimum,id,locationId,area);
          updated.put(key,minimum);
        }
      }
      var product = adminProduct(id);
      audit.change(actor,UPDATE,INVENTORY,id,product.get("name").toString(),previous,updated,Map.of("locationId",locationId));
      return product;
    }
    if (before.keySet().stream().noneMatch(body::containsKey))
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Provide a stock minimum to update.");
    int kiosk = body.containsKey("minimumStock") ? stockValue(body.get("minimumStock")) : (int) before.get("minimumStock");
    int backOffice = body.containsKey("backOfficeMinimumStock")
        ? stockValue(body.get("backOfficeMinimumStock")) : (int) before.get("backOfficeMinimumStock");
    int total = body.containsKey("totalMinimumStock")
        ? stockValue(body.get("totalMinimumStock")) : (int) before.get("totalMinimumStock");
    db.update("UPDATE products SET minimum_stock=?,back_office_minimum_stock=?,total_minimum_stock=? WHERE id=?",kiosk,backOffice,total,id);
    var product = adminProduct(id);
    audit.change(actor,UPDATE,INVENTORY,id,product.get("name").toString(),before,
        Map.of("minimumStock",kiosk,"backOfficeMinimumStock",backOffice,"totalMinimumStock",total),Map.of());
    return product;
  }

  @Override
  @Transactional
  public void delProduct(Principal request, String id) {
    Principal actor = requireStaff(request, AccessRoles::isInventoryManager);
    var row = db.queryForList("SELECT id FROM products WHERE id=? FOR UPDATE",id);
    if (row.isEmpty()) return;
    var product = adminProduct(id);
    productPricing.assertCanDelete(id);
    if (!db.queryForList("SELECT id FROM sale_items WHERE product_id=?",id).isEmpty())
      throw new ResponseStatusException(HttpStatus.CONFLICT,"Product has sales history; set it inactive instead");
    if (!db.queryForList("SELECT 1 FROM back_office_location_stock WHERE product_id=? UNION ALL " +
        "SELECT 1 FROM back_office_stock WHERE product_id=? AND cartons>0 LIMIT 1",id,id).isEmpty())
      throw new ResponseStatusException(HttpStatus.CONFLICT,"The product still has back-office stock. Reconcile its stock before deleting it.");
    var stock = db.queryForList("SELECT location_id AS \"locationId\", stock FROM product_location_stock WHERE product_id=? AND stock>0 ORDER BY location_id FOR UPDATE",id);
    for (var balance : stock) InventoryMovements.record(db, id, balance.get("locationId").toString(),
        InventoryMovements.Kind.ADJUSTMENT, -((Number) balance.get("stock")).longValue());
    db.update("DELETE FROM products WHERE id=?",id);
    audit.change(actor,DELETE,PRODUCT,id,product.get("name").toString(),productFields(product),Map.of(),
        stock.isEmpty() ? Map.of() : Map.of("removedStock",stock));
  }
}
