package com.kiosk.backend;

final class SaleConflict extends RuntimeException {
  SaleConflict(String message) { super(message); }
}
