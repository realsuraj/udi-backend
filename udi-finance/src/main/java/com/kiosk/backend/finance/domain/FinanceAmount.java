package com.kiosk.backend.finance.domain;

import java.math.BigDecimal;

public final class FinanceAmount {
  private FinanceAmount() {}

  public static BigDecimal parseFilter(String value) {
    if (value == null || value.isBlank()) return null;
    try {
      if (value.length() > 128) throw new NumberFormatException();
      var number = new BigDecimal(value.strip());
      if (number.precision() > 38 || number.scale() > 18 || (long) number.precision() - number.scale() > 38)
        throw new NumberFormatException();
      return number;
    } catch (NumberFormatException error) {
      throw new IllegalArgumentException("Invalid finance number filter.");
    }
  }
}
