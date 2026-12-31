package com.kiosk.backend;

interface EditSaleUseCase {
  void save(Principal actor,String saleId,SaleEdits.Draft draft);
}
