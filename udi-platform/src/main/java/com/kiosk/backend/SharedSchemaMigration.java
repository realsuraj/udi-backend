package com.kiosk.backend;

import org.flywaydb.core.Flyway;
import org.springframework.boot.autoconfigure.flyway.FlywayMigrationStrategy;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;

@Configuration
class SharedSchemaMigration {
  private static final List<String> TABLES = List.of(
      "app_users", "super_admins", "auth_sessions", "audit_events", "uploaded_backup",
      "inventory_update_policy", "notification_settings", "notification_sender",
      "notification_sales_periods", "notification_low_stock", "flyway_schema_history");

  @Bean
  FlywayMigrationStrategy sharedSchemaMigrationStrategy() {
    return SharedSchemaMigration::migrate;
  }

  static void migrate(Flyway flyway) {
    flyway.repair();
    if (!"public".equals(flyway.getConfiguration().getDefaultSchema())) {
      flyway.migrate();
      return;
    }
    try {
      try (var connection = flyway.getConfiguration().getDataSource().getConnection();
           var statement = connection.createStatement()) {
        if (historyExists(connection, "public"))
          statement.executeUpdate("DELETE FROM public.flyway_schema_history WHERE version='68'");
      }
      String legacy = null;
      try (var connection = flyway.getConfiguration().getDataSource().getConnection()) {
        for (String candidate : List.of("kiosk_management", "udi_management")) {
          if (historyExists(connection, candidate)) {
            if (legacy != null || historyExists(connection, "public"))
              throw new IllegalStateException("Multiple UDI migration histories exist. Resolve the shared schema before upgrading.");
            legacy = candidate;
          }
        }
      }
      if (legacy != null) {
        Flyway.configure().dataSource(flyway.getConfiguration().getDataSource())
            .locations(flyway.getConfiguration().getLocations())
            .schemas(legacy).defaultSchema(legacy).cleanDisabled(true).load().migrate();
        try (var connection = flyway.getConfiguration().getDataSource().getConnection()) {
          connection.setAutoCommit(false);
          try (var statement = connection.createStatement()) {
            for (String table : TABLES)
              statement.execute("ALTER TABLE " + BackupDatabase.name(legacy, table) + " SET SCHEMA public");
            statement.execute("ALTER VIEW " + BackupDatabase.name(legacy, "authenticated_users") + " SET SCHEMA public");
            statement.execute("DROP SCHEMA " + BackupDatabase.quote(legacy) + " RESTRICT");
            connection.commit();
          } catch (SQLException | RuntimeException failure) {
            connection.rollback();
            throw failure;
          }
        }
      }
      flyway.migrate();
    } catch (SQLException failure) {
      throw new IllegalStateException("Could not relocate the shared database schema.", failure);
    }
  }

  private static boolean historyExists(Connection connection, String schema) throws SQLException {
    try (var query = connection.prepareStatement("SELECT to_regclass(?) IS NOT NULL")) {
      query.setString(1, BackupDatabase.name(schema, "flyway_schema_history"));
      try (var rows = query.executeQuery()) {
        rows.next();
        return rows.getBoolean(1);
      }
    }
  }
}
