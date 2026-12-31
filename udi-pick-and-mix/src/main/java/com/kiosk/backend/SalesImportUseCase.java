package com.kiosk.backend;

import java.util.*;

interface SalesImportUseCase {
  Map<String, Integer> importBackup(Map<String, List<Map<String, String>>> backup);
  Map<String, Integer> importBackup(Map<String, List<Map<String, String>>> backup, SalesImportService.Changes changes);
}
