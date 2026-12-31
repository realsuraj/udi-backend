package com.kiosk.backend;

import java.io.IOException;

interface DownloadBackupUseCase {
  UploadedBackup.Archive download(Principal actor) throws IOException;
}
