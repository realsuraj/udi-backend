package com.kiosk.backend;

import java.time.Instant;
import java.util.Map;

interface SessionPort {
  Map<String,Object> login(String login,String password);
  Map<String,Object> login(String login,String password,String role);
  Map<String,Object> tokens(Principal p);
  Principal verify(String token);
  Principal verifyLocationToken(String token);
  String locationUploadToken(String access,Instant from,Instant until);
  Map<String,Object> refresh(String value);
  void logout(String value);
  Principal backupDownloadUser(String refreshToken);
  void changePassword(Principal p,String current,String next);
  void revokeSessions(String userId);
}
