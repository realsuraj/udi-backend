package com.kiosk.backend;

import java.util.*;

interface IssueAccessFileUseCase {
  Map<String, Object> issue(String promoterId, String password, List<String> productIds);
}
