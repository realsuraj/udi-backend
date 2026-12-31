package com.kiosk.backend;

import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;
import java.util.Objects;
import java.util.Arrays;
import java.util.stream.Collectors;

@org.springframework.stereotype.Service
class NotificationSettingsService implements NotificationSettingsUseCase {
  private final JdbcTemplate db;
  private final MailPort mail;
  private final AuditPort audit;

  NotificationSettingsService(JdbcTemplate db, MailPort mail, AuditPort audit) {
    this.db = db;
    this.mail = mail;
    this.audit = audit;
  }

  @Override
  public Settings read(Principal request) {
    requireSuperAdmin(request);
    return new Settings(preferences(db, false), mail.configured());
  }

  @Override
  @Transactional
  public Settings update(Principal request, Update update) {
    Principal actor = requireSuperAdmin(request);
    if (update.dailySales() == null || update.weeklySales() == null || update.monthlySales() == null
        || update.stockAlerts() == null || update.revision() == null) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Provide all notification options and the settings revision.");
    }
    String salesEmail = recipient(update.salesEmail(), update.dailySales() || update.weeklySales() || update.monthlySales(), "sales reports");
    String stockEmail = recipient(update.stockEmail(), update.stockAlerts(), "stock alerts");
    var before = preferences(db, true);
    var after = new Preferences(salesEmail, update.dailySales(), update.weeklySales(), update.monthlySales(),
        stockEmail, update.stockAlerts(), update.revision());
    if (before.equals(after)) return new Settings(before, mail.configured());
    if (before.revision() != update.revision()) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "Settings changed. Reload the page and try again.");
    }
    db.update("""
        UPDATE notification_settings SET sales_email=?,daily_sales=?,weekly_sales=?,monthly_sales=?,
          stock_email=?,stock_alerts=?,revision=revision+1 WHERE id=1
        """, salesEmail, after.dailySales(), after.weeklySales(), after.monthlySales(), stockEmail, after.stockAlerts());
    if (before.stockAlerts() != after.stockAlerts() || !before.stockEmail().equals(stockEmail)) {
      db.update("DELETE FROM notification_low_stock");
    }
    audit.change(actor, AuditEvents.Action.UPDATE, AuditEvents.Resource.SETTINGS, null, "Email notifications",
        before.auditFields(), after.auditFields(), Map.of());
    return new Settings(preferences(db, false), mail.configured());
  }

  static Preferences preferences(JdbcTemplate db, boolean lock) {
    return db.queryForObject("SELECT * FROM notification_settings WHERE id=1" + (lock ? " FOR UPDATE" : ""),
        (row, index) -> new Preferences(row.getString("sales_email"), row.getBoolean("daily_sales"),
            row.getBoolean("weekly_sales"), row.getBoolean("monthly_sales"), row.getString("stock_email"),
            row.getBoolean("stock_alerts"), row.getInt("revision")));
  }

  private static String recipient(String value, boolean required, String purpose) {
    String list = Objects.toString(value, "").strip();
    if (list.isEmpty() && !required) return "";
    try {
      return Arrays.stream(NotificationMail.recipientAddresses(list))
          .map(InternetAddress::getAddress)
          .collect(Collectors.joining(", "));
    } catch (AddressException invalid) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
          "Enter valid email addresses for " + purpose + ", separated by commas.");
    }
  }

  static Principal requireSuperAdmin(Principal request) {
    Principal user = request;
    if (user != null && "SUPER_ADMIN".equals(user.role())) return user;
    throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Super admin access is required.");
  }
}
