package com.kiosk.backend;

import java.util.*;

interface SavePunchUseCase {
  boolean save(String promoter,Map<String,String> punch);
}
