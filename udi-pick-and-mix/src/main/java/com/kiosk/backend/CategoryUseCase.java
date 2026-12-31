package com.kiosk.backend;

import java.util.*;

interface CategoryUseCase {
  List<Map<String, Object>> list();
  Map<String, Object> create(String value);
  Map<String, Object> resolve(Object categoryId);
}
