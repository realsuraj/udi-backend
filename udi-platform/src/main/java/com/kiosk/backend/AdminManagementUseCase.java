package com.kiosk.backend;

import java.util.*;

interface AdminManagementUseCase {
  record CreateAdmin(String login,String name,String password,String role) {}
  record EditAdmin(String login, String name, String role) {}
  record PasswordReset(String password) {}

  List<Map<String,Object>> list(Principal request);
  List<Map<String,Object>> mobileUsers(Principal request);
  List<Map<String,Object>> fieldUsers(Principal request);
  void resetMobilePassword(Principal request, String id, PasswordReset body);
  Map<String,Object> create(Principal request, CreateAdmin body);
  Map<String, Object> edit(Principal request, String id, EditAdmin body);
}
