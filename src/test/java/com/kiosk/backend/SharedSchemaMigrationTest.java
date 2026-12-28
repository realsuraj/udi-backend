package com.kiosk.backend;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "KIOSK_RESTORE_TEST_JDBC_URL", matches = ".+")
class SharedSchemaMigrationTest {
  @Test void relocatesExistingAccountsAndHistoryWithoutCreatingDuplicateTables() {
    try (var pg = new PostgresTestDatabase("kiosk_management")) {
      var old = pg.dataSource();
      Flyway.configure().dataSource(old).schemas("kiosk_management").defaultSchema("kiosk_management")
          .target("65").load().migrate();
      var db = new JdbcTemplate(old);
      db.update("INSERT INTO app_users(id,login,password_hash,role,display_name) VALUES('owner','owner','hash','ADMIN','Owner')");
      db.update("INSERT INTO super_admins(user_id) VALUES('owner')");
      var source = new DriverManagerDataSource(old.getUrl().replace("currentSchema=kiosk_management", "currentSchema=public"),
          old.getUsername(), old.getPassword());
      var flyway = Flyway.configure().dataSource(source).schemas("public").defaultSchema("public").load();
      SharedSchemaMigration.migrate(flyway);
      SharedSchemaMigration.migrate(flyway);
      var current = new JdbcTemplate(source);
      assertEquals("Owner", current.queryForObject("SELECT display_name FROM public.app_users WHERE id='owner'", String.class));
      assertEquals(1, current.queryForObject("SELECT count(*) FROM public.super_admins", Integer.class));
      assertEquals("66", current.queryForObject("SELECT version FROM public.flyway_schema_history WHERE success AND version IS NOT NULL ORDER BY installed_rank DESC LIMIT 1", String.class));
      assertEquals(1, current.queryForObject("SELECT count(*) FROM public.notification_settings", Integer.class));
      assertEquals(0, current.queryForObject("SELECT count(*) FROM pg_namespace WHERE nspname='kiosk_management'", Integer.class));
      assertEquals(0, current.queryForObject("SELECT count(*) FROM information_schema.tables WHERE table_schema='pick_and_mix' AND table_name='notification_settings'", Integer.class));
    }
  }

}
