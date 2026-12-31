package com.kiosk.backend;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.transaction.annotation.Transactional;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.*;
import java.util.*;

class TokenService implements SessionPort {
  private final String secret; private final JdbcTemplate db; private final BCryptPasswordEncoder encoder;
  TokenService(String secret,JdbcTemplate db,BCryptPasswordEncoder encoder){this.secret=secret;this.db=db;this.encoder=encoder;}
  @Transactional
  @Override
  public Map<String,Object> login(String login,String password) {
    return login(login,password,null);
  }
  @Transactional
  @Override
  public Map<String,Object> login(String login,String password,String role) {
    var accountIds = db.queryForList("SELECT id FROM app_users WHERE LOWER(login)=LOWER(?) FOR UPDATE", String.class, login);
    if (accountIds.isEmpty() || password == null)
      throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Invalid login or password");
    var rows=db.queryForList("SELECT u.* FROM authenticated_users u LEFT JOIN promoters p ON p.id=u.promoter_id WHERE u.id=? AND (u.role IN ('ADMIN','SUPER_ADMIN','PROMOTER_MANAGER','INVENTORY_MANAGER','FINANCE','ASM','HO','BRAND_MANAGER') OR p.status='Active')",accountIds.get(0));
    if(rows.isEmpty() || !encoder.matches(password,Objects.toString(rows.get(0).get("password_hash")))) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Invalid login or password");
    var row=rows.get(0); Principal p=new Principal(Objects.toString(row.get("id")),Objects.toString(row.get("login")),Objects.toString(row.get("role")),Objects.toString(row.get("display_name")),(String)row.get("promoter_id"));
    if (role != null && !("EMPLOYEE".equals(role) ? AccessRoles.isEmployee(p.role()) : role.equals(p.role())))
      throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Invalid login or password");
    return tokens(p);
  }
  @Override
  public Map<String,Object> tokens(Principal p) {
    String sessionId=UUID.randomUUID().toString(), refreshToken=UUID.randomUUID().toString();
    Instant refreshExpiry=Instant.now().plus(Duration.ofDays(30));
    db.update("INSERT INTO auth_sessions(id,user_id,refresh_token_hash,expires_at_epoch_ms) VALUES(?,?,?,?)",sessionId,p.id(),hash(refreshToken),refreshExpiry.toEpochMilli());
    return tokenResponse(p,sessionId,refreshToken);
  }
  private Map<String,Object> tokenResponse(Principal p,String sessionId,String refreshToken) {
    Instant expiry=Instant.now().plus(Duration.ofMinutes(15));
    return Map.of("accessToken",jwt(p,sessionId,expiry),"refreshToken",refreshToken,"accessExpiresAt",expiry.toString(),"user",Map.of("id",p.id(),"name",p.name(),"login",p.login(),"role",p.role()));
  }
  private String jwt(Principal p,String sessionId,Instant expiry) {
    try { ObjectMapper mapper=new ObjectMapper(); String head=b64(mapper.writeValueAsBytes(Map.of("alg","HS256","typ","JWT"))); String body=b64(mapper.writeValueAsBytes(Map.of("sub",p.id(),"sid",sessionId,"login",p.login(),"role",p.role(),"name",p.name(),"promoterId",p.promoterId()==null?"":p.promoterId(),"exp",expiry.getEpochSecond(),"password_change_required",false))); String raw=head+"."+body; return raw+"."+Base64.getUrlEncoder().withoutPadding().encodeToString(hmac(raw)); }catch(Exception e){throw new IllegalStateException(e);}
  }
  @Override
  public synchronized Principal verify(String token) { return verify(token,false); }
  @Override
  public synchronized Principal verifyLocationToken(String token) { return verify(token,true); }
  private Principal verify(String token,boolean locationOnly) {
    try { String[] p=token.split("\\."); if(p.length!=3)return null; String raw=p[0]+"."+p[1]; byte[] signature=Base64.getUrlDecoder().decode(p[2]); if(!MessageDigest.isEqual(signature,hmac(raw)))return null;
      Map<?,?> claims=new ObjectMapper().readValue(Base64.getUrlDecoder().decode(p[1]),Map.class); if(((Number)claims.get("exp")).longValue()<=Instant.now().getEpochSecond())return null;
      if (claims.get("scope")!=null && (!locationOnly || !"LOCATION_UPLOAD".equals(claims.get("scope")) || !"PROMOTER".equals(claims.get("role")))) return null;
      if (claims.get("nbf") instanceof Number n && Instant.now().getEpochSecond()<n.longValue()) return null;
      String userId=Objects.toString(claims.get("sub"),""), sessionId=Objects.toString(claims.get("sid"),"");
      if(sessionId.isBlank()||db.queryForList("SELECT id FROM auth_sessions WHERE id=? AND user_id=? AND revoked_at_epoch_ms IS NULL AND expires_at_epoch_ms>?",sessionId,userId,System.currentTimeMillis()).isEmpty())return null;
      var users=db.queryForList("SELECT u.id,u.login,u.role,u.display_name,u.promoter_id FROM authenticated_users u LEFT JOIN promoters p ON p.id=u.promoter_id WHERE u.id=? AND u.role=? AND (u.role<>'PROMOTER' OR p.status='Active')",userId,Objects.toString(claims.get("role"),""));
      if(users.isEmpty())return null; var user=users.get(0);
      return new Principal(Objects.toString(user.get("id")),Objects.toString(user.get("login")),Objects.toString(user.get("role")),Objects.toString(user.get("display_name")),(String)user.get("promoter_id"));
    }catch(Exception e){return null;}
  }
  @Override
  public synchronized String locationUploadToken(String access,Instant from,Instant until) {
    Principal p=verify(access);
    if(p==null || !"PROMOTER".equals(p.role())) throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Promoter session required.");
    try {
      Map<String,Object> claims=new ObjectMapper().readValue(Base64.getUrlDecoder().decode(access.split("\\.")[1]),Map.class);
      claims.put("scope","LOCATION_UPLOAD");claims.put("nbf",from.getEpochSecond());claims.put("exp",until.getEpochSecond());
      String head=b64(new ObjectMapper().writeValueAsBytes(Map.of("alg","HS256","typ","JWT")));
      String raw=head+"."+b64(new ObjectMapper().writeValueAsBytes(claims));
      return raw+"."+Base64.getUrlEncoder().withoutPadding().encodeToString(hmac(raw));
    } catch(Exception error) { throw new IllegalStateException("Could not authorize background location upload.",error); }
  }

  private byte[] hmac(String s)throws Exception{Mac mac=Mac.getInstance("HmacSHA256");mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8),"HmacSHA256"));return mac.doFinal(s.getBytes(StandardCharsets.UTF_8));}
  private String b64(byte[] b){return Base64.getUrlEncoder().withoutPadding().encodeToString(b);}
  @Override
  public synchronized Map<String,Object> refresh(String value) {
    if(value==null||value.isBlank())throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Refresh token expired");
    String next=UUID.randomUUID().toString();long now=System.currentTimeMillis(),expiry=Instant.now().plus(Duration.ofDays(30)).toEpochMilli();
    var rows=db.queryForList("SELECT s.id,u.id AS user_id,u.login,u.role,u.display_name,u.promoter_id FROM auth_sessions s JOIN authenticated_users u ON u.id=s.user_id LEFT JOIN promoters p ON p.id=u.promoter_id WHERE s.refresh_token_hash=? AND s.revoked_at_epoch_ms IS NULL AND s.expires_at_epoch_ms>? AND (u.role<>'PROMOTER' OR p.status='Active')",hash(value),now);
    if(rows.isEmpty())throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Refresh token expired");var row=rows.get(0);
    if(db.update("UPDATE auth_sessions SET refresh_token_hash=?,expires_at_epoch_ms=? WHERE id=? AND refresh_token_hash=? AND revoked_at_epoch_ms IS NULL",hash(next),expiry,row.get("id"),hash(value))!=1)throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Refresh token expired");
    Principal principal=new Principal(Objects.toString(row.get("user_id")),Objects.toString(row.get("login")),Objects.toString(row.get("role")),Objects.toString(row.get("display_name")),(String)row.get("promoter_id"));
    return tokenResponse(principal,Objects.toString(row.get("id")),next);
  }
  @Override
  public synchronized void logout(String value) {if(value!=null&&!value.isBlank())db.update("UPDATE auth_sessions SET revoked_at_epoch_ms=? WHERE refresh_token_hash=? AND revoked_at_epoch_ms IS NULL",System.currentTimeMillis(),hash(value));}
  @Override
  public Principal backupDownloadUser(String refreshToken) {
    if (refreshToken == null || refreshToken.isBlank())
      throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Administrator sign-in required.");
    var users = db.query("""
        SELECT u.id,u.login,u.role,u.display_name FROM auth_sessions s
        JOIN authenticated_users u ON u.id=s.user_id
        WHERE s.refresh_token_hash=? AND s.revoked_at_epoch_ms IS NULL AND s.expires_at_epoch_ms>?
        """, (row, index) -> new Principal(row.getString("id"), row.getString("login"),
        row.getString("role"), row.getString("display_name"), null), hash(refreshToken), System.currentTimeMillis());
    return users.stream().findFirst().orElseThrow(() ->
        new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Administrator sign-in required."));
  }
  @Override
  public synchronized void changePassword(Principal p,String current,String next) {String currentHash=db.queryForObject("SELECT password_hash FROM app_users WHERE id=? FOR UPDATE",String.class,p.id());if(!encoder.matches(current,currentHash))throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Current password is incorrect");if(next==null||next.length()<8)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"New password must contain at least 8 characters");db.update("UPDATE app_users SET password_hash=? WHERE id=?",encoder.encode(next),p.id());revokeSessions(p.id());}

  @Override
  public void revokeSessions(String userId) {
    db.update("UPDATE auth_sessions SET revoked_at_epoch_ms=? WHERE user_id=? AND revoked_at_epoch_ms IS NULL",
        System.currentTimeMillis(),userId);
  }
  private String hash(String value){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));}catch(Exception error){throw new IllegalStateException(error);}}
}
