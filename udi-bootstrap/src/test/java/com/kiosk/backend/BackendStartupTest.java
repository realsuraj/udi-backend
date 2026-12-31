package com.kiosk.backend;

import java.nio.file.Path;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

@EnabledIfEnvironmentVariable(named = "KIOSK_RESTORE_TEST_JDBC_URL", matches = ".+")
class BackendStartupTest {
  @Test
  void startsAllModulesOnEmptyDatabase(@TempDir Path state) throws Exception {
    try (var pg = new PostgresTestDatabase("public");
         var context = new SpringApplicationBuilder(KioskApplication.class).run(
             "--server.address=127.0.0.1", "--server.port=0",
             "--spring.datasource.url=" + pg.dataSource().getUrl(),
             "--spring.datasource.username=" + pg.dataSource().getUsername(),
             "--spring.datasource.password=" + pg.dataSource().getPassword(),
             "--kiosk.admin-username=", "--kiosk.admin-password=", "--kiosk.jwt-secret=",
             "--kiosk.jwt-secret-file=" + state.resolve("jwt"),
             "--kiosk.web-backup-dir=" + state.resolve("backups"),
             "--kiosk.finance-import-dir=" + state.resolve("finance"),
             "--kiosk.promoter-images-dir=" + state.resolve("images"))) {
      assertNotNull(context.getBean(CreateSaleUseCase.class));
      assertNotNull(context.getBean(TrackerUseCase.class));
      assertNotNull(context.getBean(FinanceQueryUseCase.class));
      int port = ((ServletWebServerApplicationContext) context).getWebServer().getPort();
      var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/healthz")).build();
      assertEquals(200, HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.discarding()).statusCode());
    }
  }
}
