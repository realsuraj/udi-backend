package com.kiosk.backend;

import java.util.*;

interface CreateSaleUseCase {
  record Command(String promoterId, String key, Object createdAt, Object items) {}

  Map<String,Object> execute(Command command);
}
