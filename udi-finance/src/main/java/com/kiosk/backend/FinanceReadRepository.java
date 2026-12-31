package com.kiosk.backend;

import java.io.*;
import java.util.*;

import com.kiosk.backend.FinanceQueryUseCase.*;

interface FinanceReadRepository {
  List<Map<String, Object>> entries(Criteria filters, Map<String, String> params, Cursor cursor, int limit);
  List<Map<String, Object>> aggregates(Criteria filters, Dimension dimension);
  void export(Criteria filters, Map<String, String> params, ExportTarget target) throws IOException;
}
