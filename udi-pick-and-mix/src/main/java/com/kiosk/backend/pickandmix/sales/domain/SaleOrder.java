package com.kiosk.backend.pickandmix.sales.domain;

import java.math.BigDecimal;
import java.util.*;

public record SaleOrder(List<Line> lines, BigDecimal total, SortedMap<String,Integer> stock) {
  public record Line(String productId, String name, String sku, int quantity, BigDecimal unitPrice,
                     List<Map<String,Object>> children) {}

  public SaleOrder {
    lines = List.copyOf(lines);
    stock = Collections.unmodifiableSortedMap(new TreeMap<>(stock));
  }

  public static SaleOrder price(List<?> items, Map<String,Map<String,Object>> catalog) {
    var resolved = new ArrayList<Line>();
    var seen = new HashSet<String>();
    BigDecimal total = BigDecimal.ZERO;
    for (var value : items) {
      if (!(value instanceof Map<?,?> item)) throw new IllegalArgumentException("Invalid sale item.");
      String id = Objects.toString(item.get("productId"), "");
      if (!seen.add(id)) throw new IllegalArgumentException("Combine quantities for the same parent.");
      int quantity = PackContents.quantity(item.get("quantity"));
      var children = PackContents.resolve(id,quantity,item.get("children"),catalog);
      var parent = catalog.get(id);
      BigDecimal price = new BigDecimal(parent.get("sellingPrice").toString());
      if (price.signum()<=0) throw new IllegalArgumentException("Set a selling price before recording this parent.");
      BigDecimal amount = price.multiply(BigDecimal.valueOf(quantity));
      total = total.add(amount);
      resolved.add(new Line(id, parent.get("name").toString(), parent.get("sku").toString(),
          quantity, price, List.copyOf(children)));
    }
    if (total.compareTo(new BigDecimal("9999999999.99"))>0) throw new IllegalArgumentException("Sale total is too large.");
    var stock = new TreeMap<String,Integer>();
    try {
      for (var line : resolved) {
        stock.merge(line.productId(), line.quantity(), Math::addExact);
        for (var child : line.children()) {
          stock.merge(child.get("productId").toString(), PackContents.quantity(child.get("quantity")), Math::addExact);
        }
      }
    } catch (ArithmeticException overflow) {
      throw new IllegalArgumentException("Total product quantity is too large.");
    }
    return new SaleOrder(resolved, total, stock);
  }
}
