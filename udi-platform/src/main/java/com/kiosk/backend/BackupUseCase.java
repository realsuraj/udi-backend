package com.kiosk.backend;

import java.util.*;
import java.io.IOException;

interface BackupUseCase {
  BackupService.Status status(String userId);
  BackupService.Status start(String userId);
  BackupService.Download open(String userId, UUID id) throws IOException;
  void release();
  void requireIdleForRestore();
  void invalidateAfterRestore();
}
