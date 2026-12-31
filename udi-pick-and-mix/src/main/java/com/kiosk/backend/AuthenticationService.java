package com.kiosk.backend;

import org.springframework.transaction.annotation.Transactional;

import java.util.*;

import static com.kiosk.backend.AuditEvents.Action.*;
import static com.kiosk.backend.AuditEvents.Resource.*;

@org.springframework.stereotype.Service
class AuthenticationService implements AuthenticationUseCase {
  private final SessionPort tokens;
  private final AuditPort audit;

  AuthenticationService(SessionPort tokens,
      AuditPort audit) {
    this.tokens = tokens;
    this.audit = audit;
  }

  @Override
  public Map<String,Object> login(Map<String,String> body) {return tokens.login(body.getOrDefault("login",body.get("username")),body.get("password"),body.get("role"));}

  @Override
  public Map<String,Object> refresh(Map<String,String> b) {return tokens.refresh(b.get("refreshToken"));}

  @Override
  public Map<String,Object> logout(Map<String,String> b) {if(b!=null)tokens.logout(b.get("refreshToken"));return Map.of("ok",true);}

  @Override
  @Transactional
  public Map<String,Object> change(Principal r, Map<String,String> b) {
    Principal p=r;
    tokens.changePassword(p,b.get("currentPassword"),b.get("newPassword"));
    if (AccessRoles.canUseAdminSession(p.role())) audit.record(p,CHANGE_PASSWORD,ADMIN,p.id(),p.name(),Map.of());
    return tokens.login(p.login(),b.get("newPassword"));
  }
}
