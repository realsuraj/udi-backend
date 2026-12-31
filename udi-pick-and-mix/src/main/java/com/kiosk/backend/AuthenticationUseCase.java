package com.kiosk.backend;

import java.util.*;

interface AuthenticationUseCase {
  Map<String,Object> login(Map<String,String> body);
  Map<String,Object> refresh(Map<String,String> b);
  Map<String,Object> logout(Map<String,String> b);
  Map<String,Object> change(Principal r, Map<String,String> b);
}
