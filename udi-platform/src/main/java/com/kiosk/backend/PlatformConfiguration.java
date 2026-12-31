package com.kiosk.backend;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.*;

@org.springframework.context.annotation.Configuration
class PlatformConfiguration {
  @Bean BCryptPasswordEncoder passwordEncoder() { return new BCryptPasswordEncoder(); }
  @Bean WebMvcConfigurer cors() { return new WebMvcConfigurer() { public void addCorsMappings(CorsRegistry r) { r.addMapping("/api/**").allowedOriginPatterns("*").allowedMethods("GET","POST","PUT","PATCH","DELETE","OPTIONS").allowedHeaders("*"); } }; }
  @Bean CommandLineRunner initializeAdmin(JdbcTemplate db, BCryptPasswordEncoder encoder,
      @Value("${kiosk.admin-username:}") String adminLogin,
      @Value("${kiosk.admin-password:}") String adminPassword) { return args -> {
    if (!adminLogin.isBlank() || !adminPassword.isBlank()) {
      if (adminLogin.isBlank() || adminPassword.length() < 12)
        throw new IllegalStateException("Set both ADMIN_USERNAME and an ADMIN_PASSWORD of at least 12 characters.");
      if (db.queryForObject("SELECT COUNT(*) FROM app_users WHERE LOWER(login)=LOWER(?)", Integer.class, adminLogin) == 0)
        db.update("INSERT INTO app_users(id,login,password_hash,role,display_name,promoter_id) VALUES(?,?,?,?,?,?)", UUID.randomUUID().toString(), adminLogin.trim(), encoder.encode(adminPassword), "ADMIN", "Administrator", null);
    }
  }; }
  @Bean TokenService tokenService(@Value("${kiosk.jwt-secret}") String secret,
      @Value("${kiosk.jwt-secret-file}") String secretFile, JdbcTemplate db, BCryptPasswordEncoder enc) throws java.io.IOException {
    return new TokenService(JwtSigningKey.load(secret,java.nio.file.Path.of(secretFile)),db,enc);
  }
  @Bean AuthFilter authFilter(SessionPort tokens) { return new AuthFilter(tokens); }
}
