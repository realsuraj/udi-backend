package com.kiosk.backend;

import java.time.ZoneOffset;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import java.time.LocalDateTime;
import java.util.*;

@org.springframework.stereotype.Repository
class JdbcSaleRepository implements SaleRepository, SaleHistory {
  private final JdbcTemplate db;
  private final ObjectMapper mapper = new ObjectMapper();
  JdbcSaleRepository(JdbcTemplate db) { this.db = db; }

  private static final String HISTORY = """
      SELECT i.sale_id,i.id AS "itemId",i.product_id AS "productId",i.product_name AS "productName",i.sku,i.quantity,
             i.unit_price AS "unitPrice",i.quantity*i.unit_price AS "totalAmount",i.children_json
      FROM sale_items i
      """;

  @Override
  public List<Map<String,Object>> historyItems(String saleId) {
    return groupItems(db.queryForList(HISTORY + " WHERE i.sale_id=? ORDER BY i.id",saleId)).getOrDefault(saleId,List.of());
  }

  @Override
  public Map<String,List<Map<String,Object>>> visibleItems(String promoterId) {
    String query = HISTORY + " JOIN sales s ON s.id=i.sale_id WHERE s.deleted_at IS NULL";
    return groupItems(promoterId == null ? db.queryForList(query+" ORDER BY i.id")
        : db.queryForList(query+" AND s.promoter_id=? ORDER BY i.id",promoterId));
  }

  @Override
  public Map<String,List<Map<String,Object>>> confirmedItems(String location, LocalDateTime startUtc, LocalDateTime endUtc) {
    return groupItems(db.queryForList(HISTORY + """
        JOIN sales s ON s.id=i.sale_id
        WHERE s.location_id=? AND s.status='CONFIRMED' AND s.deleted_at IS NULL
          AND s.created_at>=? AND s.created_at<?
        ORDER BY s.created_at,s.id,i.id
        """,location,startUtc,endUtc));
  }

  private Map<String,List<Map<String,Object>>> groupItems(List<Map<String,Object>> items) {
    var result = new HashMap<String,List<Map<String,Object>>>();
    for (var item : items) {
      try { item.put("children",mapper.readValue(Objects.toString(item.remove("children_json"),"[]"),List.class)); }
      catch (JsonProcessingException error) { throw new IllegalStateException("Invalid stored pack contents.",error); }
      result.computeIfAbsent(item.remove("sale_id").toString(), key -> new ArrayList<>()).add(item);
    }
    return result;
  }

  @Override
  public Optional<Existing> findByKey(String key) {
    return db.query("SELECT transaction_id, COALESCE(original_promoter_id,promoter_id) FROM sales WHERE idempotency_key=?",
        (row, index) -> new Existing(row.getString(2), row.getString(1)), key).stream().findFirst();
  }

  @Override
  public String locationFor(String promoterId) {
    return Objects.toString(db.queryForMap("SELECT location_id FROM promoters WHERE id=?",promoterId).get("location_id"), "");
  }

  @Override
  public boolean deductStock(String product, String location, int quantity) {
    if (db.update("UPDATE product_location_stock SET stock=stock-? WHERE product_id=? AND location_id=? AND stock>=?",
        quantity, product, location, quantity) != 1) return false;
    InventoryMovements.record(db, product, location, InventoryMovements.Kind.SALE, -quantity);
    return true;
  }

  @Override
  public void save(Sale sale) {
    db.update("INSERT INTO sales(id,transaction_id,promoter_id,created_at,total_amount,status,idempotency_key,location_id) VALUES(?,?,?,?,?,?,?,?)",
        sale.id(),sale.transactionId(),sale.promoterId(),sale.createdAt(),sale.total(),"CONFIRMED",sale.key(),sale.location());
    for (var item : sale.items()) db.update("INSERT INTO sale_items(id,sale_id,product_id,product_name,sku,quantity,unit_price,children_json) VALUES(?,?,?,?,?,?,?,?)",
        UUID.randomUUID().toString(),sale.id(),item.productId(),item.name(),item.sku(),
        item.quantity(),item.unitPrice(),json(item.children()));
  }

  @Override
  public String json(Object value) {
    try { return mapper.writeValueAsString(value); }
    catch (JsonProcessingException error) { throw new IllegalArgumentException("Invalid pack contents."); }
  }

  @Override
  public Map<String,Object> dashboard(String promoterId) {
    return JdbcRows.one(db, """
        SELECT COALESCE(SUM(s.total_amount),0) AS revenue, COALESCE(SUM((SELECT COALESCE(SUM(quantity),0) FROM sale_items i WHERE i.sale_id=s.id)),0) AS units
        FROM sales s JOIN promoters p ON p.id=s.promoter_id WHERE s.promoter_id=? AND s.status='CONFIRMED' AND s.deleted_at IS NULL
        AND CAST((s.created_at AT TIME ZONE 'UTC' AT TIME ZONE p.shift_timezone) AS DATE)=CAST((CURRENT_TIMESTAMP AT TIME ZONE p.shift_timezone) AS DATE)
        """, promoterId);
  }

  @Override
  public List<Map<String,Object>> visibleSales(String promoterId) {
    String query = """
        SELECT s.id,s.transaction_id AS "transactionId",s.created_at AS "createdAt",s.total_amount AS "totalAmount",
               s.status,s.location_id AS "locationId",s.promoter_id AS "promoterId",s.edit_version AS "editVersion",
               p.name AS promoter,p.location,l.name AS "saleLocation"
        FROM sales s JOIN promoter_details p ON p.id=s.promoter_id
        LEFT JOIN locations l ON l.id=s.location_id
        WHERE s.deleted_at IS NULL
        """;
    var sales = promoterId == null ? db.queryForList(query+" ORDER BY s.created_at DESC")
        : db.queryForList(query+" AND s.promoter_id=? ORDER BY s.created_at DESC",promoterId);
    for (var sale : sales) {
      var timestamp = (java.sql.Timestamp) sale.get("createdAt");
      sale.put("createdAt", timestamp.toLocalDateTime().toInstant(ZoneOffset.UTC).toString());
    }
    return sales;
  }

  @Override
  public Map<String,Object> lockSale(String id) {
    return JdbcRows.one(db, """
        SELECT transaction_id AS "transactionId",status,location_id AS "locationId",
          total_amount AS "totalAmount",deleted_at AS "deletedAt"
        FROM sales WHERE id=? FOR UPDATE
        """,id);
  }

  @Override
  public boolean restoreStock(String product, String location, int quantity) {
    if (db.queryForList("SELECT id FROM products WHERE id=?", product).isEmpty()) return false;
    db.update("""
        INSERT INTO product_location_stock(product_id,location_id,stock) VALUES(?,?,?)
        ON CONFLICT(product_id,location_id) DO UPDATE SET stock=product_location_stock.stock+EXCLUDED.stock
        """,product,location,quantity);
    InventoryMovements.record(db, product, location, InventoryMovements.Kind.SALE_REVERSAL, quantity);
    return true;
  }

  @Override
  public boolean markDeleted(String id, String login, LocalDateTime at) {
    return db.update("UPDATE sales SET deleted_at=?,deleted_by=? WHERE id=? AND deleted_at IS NULL",
        at, login, id) == 1;
  }
}
