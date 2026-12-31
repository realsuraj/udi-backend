package com.kiosk.backend;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import java.util.Map;

final class TestWiring {
  static ApiController api(JdbcTemplate db, SessionPort sessions, BCryptPasswordEncoder encoder,
      LocationEvidenceUseCase evidence, AuditEvents audit) {
    var pricing = new ProductPricingService(db, new CategoryMasterService(db));
    var sales = new JdbcSaleRepository(db);
    var days = new AttendanceDayRepository(db);
    return new ApiController(
        new AuthenticationService(sessions, audit),
        new PromoterAccountService(db, sessions, encoder, new PromoterCoordinateRequests(db, audit), audit, days),
        new SalesService(sales, sales, new CreateSaleService(sales, pricing), new SaleEdits(db, audit, sales, pricing), audit),
        new AttendanceService(days, evidence, new AttendanceDayService(db), new PromoterPunches(db, days), audit),
        new CatalogService(db, pricing, audit),
        new LocationService(new JdbcLocationRepository(db), audit));
  }

  static class Sales extends JdbcSaleRepository {
    private final CreateSaleService service;
    Sales(JdbcTemplate db) {
      super(db);
      service = new CreateSaleService(this, new ProductPricingService(db, new CategoryMasterService(db)));
    }
    Map<String,Object> create(String promoter, String key, Map<String,Object> payload) {
      return service.execute(new CreateSaleUseCase.Command(promoter, key, payload.get("createdAt"), payload.get("items")));
    }
  }
}
