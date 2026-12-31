package com.kiosk.backend;

import java.io.*;
import java.util.*;

interface FinanceImportUseCase {
  int MAX_BATCH_BYTES = 512 * 1024;
  List<Map<String, Object>> history();
  void begin(UUID id, String filename, String digest, long rowCount, Principal actor);
  void append(UUID id, int index, InputStream input, Principal actor) throws IOException;
  void complete(UUID id, Principal actor);
  void cancel(UUID id, Principal actor);
}
