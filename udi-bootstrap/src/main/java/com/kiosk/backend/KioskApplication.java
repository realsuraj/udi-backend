package com.kiosk.backend;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class KioskApplication {
  public static void main(String[] args) throws Exception {
    if (args.length > 0 && "restore-backup".equals(args[0])) {
      BackupRestore.run(args);
      return;
    }
    SpringApplication.run(KioskApplication.class, args);
  }
}
