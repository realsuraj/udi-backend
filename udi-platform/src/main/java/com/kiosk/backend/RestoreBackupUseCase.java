package com.kiosk.backend;

import java.io.IOException;
import java.nio.file.Path;
import java.sql.SQLException;
import org.springframework.web.multipart.MultipartFile;

interface RestoreBackupUseCase {
  UploadedBackupRestore.Result restore(Principal actor, MultipartFile archive) throws IOException, SQLException, InterruptedException;
  String latestSafetyBackup();
  Path safetyDownload(Principal actor, String filename) throws IOException;
}
