package com.kiosk.backend;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.nio.charset.StandardCharsets;
import java.util.*;

@org.springframework.stereotype.Service
class AdminManagementService implements AdminManagementUseCase {
  private static final Set<String> MANAGER_ROLES = Set.of(AccessRoles.PROMOTER_MANAGER, AccessRoles.INVENTORY_MANAGER);
  private static final Set<String> ASSIGNABLE_ROLES = Set.of(AccessRoles.PROMOTER_MANAGER, AccessRoles.INVENTORY_MANAGER, AccessRoles.FINANCE, AccessRoles.ASM, AccessRoles.HO, AccessRoles.BRAND_MANAGER);
  private final JdbcTemplate database;
  private final BCryptPasswordEncoder encoder;
  private final AuditPort audit;
  private final SessionPort tokens;

  AdminManagementService(JdbcTemplate database,BCryptPasswordEncoder encoder,AuditPort audit,SessionPort tokens) {
    this.database=database;
    this.encoder=encoder;
    this.audit=audit;
    this.tokens=tokens;
  }

  private Principal requireSuperAdmin(Principal request) {
    Principal user = request;
    if (user == null || !"SUPER_ADMIN".equals(user.role()))
      throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Only the super admin can manage administrators.");
    return user;
  }

  @Override
  public List<Map<String,Object>> list(Principal request) {
    requireSuperAdmin(request);
    return database.queryForList("""
        SELECT id,login,display_name AS name,role FROM authenticated_users
        WHERE role IN ('ADMIN','SUPER_ADMIN','PROMOTER_MANAGER','INVENTORY_MANAGER','FINANCE','ASM','HO','BRAND_MANAGER') ORDER BY LOWER(display_name),LOWER(login),id
        """);
  }

  @Override
  public List<Map<String,Object>> mobileUsers(Principal request) {
    requireSuperAdmin(request);
    return database.queryForList("""
        SELECT u.id,u.login,u.display_name AS name,u.role,
          CASE WHEN u.role='PROMOTER' THEN p.status ELSE 'Active' END AS status
        FROM authenticated_users u LEFT JOIN promoters p ON p.id=u.promoter_id
        WHERE u.role IN ('PROMOTER','ASM','HO','BRAND_MANAGER')
        ORDER BY LOWER(u.display_name),LOWER(u.login),u.id
        """);
  }

  @Override
  public List<Map<String,Object>> fieldUsers(Principal request) {
    requireSuperAdmin(request);
    return database.queryForList("""
        SELECT id,login,display_name AS name,role,'Active' AS status FROM authenticated_users
        WHERE role IN ('HO','BRAND_MANAGER','ASM')
        ORDER BY LOWER(display_name),LOWER(login),id
        """);
  }

  @Override
  @Transactional
  public void resetMobilePassword(Principal request, String id, PasswordReset body) {
    var actor = requireSuperAdmin(request);
    var rows = database.queryForList("""
        SELECT id,display_name,role,promoter_id FROM app_users
        WHERE id=? AND role IN ('PROMOTER','ASM','HO','BRAND_MANAGER','FINANCE','PROMOTER_MANAGER','INVENTORY_MANAGER') FOR UPDATE
        """,id);
    if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Account not found.");
    var account = rows.get(0);
    boolean promoter = "PROMOTER".equals(account.get("role"));
    String password = Objects.toString(body.password(),"");
    int minimum = promoter ? 8 : 12;
    if (password.isBlank() || password.length()<minimum || password.getBytes(StandardCharsets.UTF_8).length>72)
      throw invalid("Use a password of at least "+minimum+" characters and at most 72 bytes.");
    database.update("UPDATE app_users SET password_hash=? WHERE id=?",encoder.encode(password),id);
    tokens.revokeSessions(id);
    audit.record(actor,AuditEvents.Action.CHANGE_PASSWORD,
        promoter ? AuditEvents.Resource.PROMOTER : AuditEvents.Resource.ADMIN,
        promoter ? account.get("promoter_id").toString() : id,account.get("display_name").toString(),Map.of());
  }

  @Override
  @Transactional
  public Map<String,Object> create(Principal request, CreateAdmin body) {
    Principal actor = requireSuperAdmin(request);
    String login=validLogin(body.login());
    String name=validName(body.name());
    String password=Objects.toString(body.password(),"");
    if (password.isBlank() || password.length()<12 || password.getBytes(StandardCharsets.UTF_8).length>72)
      throw invalid("Use an initial password of at least 12 characters and at most 72 bytes.");
    String role = Objects.toString(body.role(), "");
    if (!ASSIGNABLE_ROLES.contains(role))
      throw invalid("Select Promoter Manager, Inventory Manager, Finance, HO, Brand Manager, or Area Sales Manager.");
    String id=UUID.randomUUID().toString();
    try {
      database.update("""
          INSERT INTO app_users(id,login,password_hash,role,display_name,promoter_id)
          VALUES(?,?,?,?,?,NULL)
          """,id,login,encoder.encode(password),role,name);
    } catch (DuplicateKeyException conflict) {
      throw new ResponseStatusException(HttpStatus.CONFLICT,"This username already exists.");
    }
    var fields = Map.<String,Object>of("login",login,"name",name,"role",role);
    audit.change(actor,AuditEvents.Action.CREATE,AuditEvents.Resource.ADMIN,id,name,Map.of(),fields,Map.of());
    return Map.of("id",id,"login",login,"name",name,"role",role);
  }

  @Override
  @Transactional
  public Map<String, Object> edit(Principal request, String id, EditAdmin body) {
    Principal actor = requireSuperAdmin(request);
    var rows = database.queryForList("""
        SELECT u.login, u.display_name AS name, u.role AS stored_role,
               CASE WHEN s.user_id IS NULL THEN u.role ELSE 'SUPER_ADMIN' END AS role
        FROM app_users u LEFT JOIN super_admins s ON s.user_id = u.id
        WHERE u.id = ? AND u.role IN ('ADMIN', 'PROMOTER_MANAGER', 'INVENTORY_MANAGER', 'FINANCE','ASM','HO','BRAND_MANAGER')
        FOR UPDATE OF u
        """, id);
    if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Admin account not found.");
    var current = rows.get(0);
    String currentRole = current.get("role").toString();
    String role = Objects.toString(body.role(), currentRole);
    boolean roleChanged = !currentRole.equals(role);
    if (roleChanged) {
      if ("SUPER_ADMIN".equals(role))
        throw invalid("The super admin is fixed and cannot be transferred.");
      if (!(MANAGER_ROLES.contains(currentRole) && MANAGER_ROLES.contains(role))
          && !(AccessRoles.isFieldRole(currentRole) && AccessRoles.isFieldRole(role))
          && !(("ADMIN".equals(currentRole) || "SUPER_ADMIN".equals(currentRole)) && "ADMIN".equals(role))) {
        throw invalid("Choose a role within the current account workspace.");
      }
    }
    String login = validLogin(body.login());
    String name = validName(body.name());
    var before = Map.of("login", current.get("login"), "name", current.get("name"), "role", currentRole);
    var after = Map.of("login", login, "name", name, "role", role);
    if (!before.equals(after)) {
      try {
        database.update("UPDATE app_users SET login = ?, display_name = ?, role = ? WHERE id = ?",
            login, name, "SUPER_ADMIN".equals(role) ? "ADMIN" : role, id);
      } catch (DuplicateKeyException conflict) {
        throw new ResponseStatusException(HttpStatus.CONFLICT, "This username already exists.");
      }
      if (roleChanged) tokens.revokeSessions(id);
      audit.change(actor, AuditEvents.Action.UPDATE, AuditEvents.Resource.ADMIN, id, name, before, after, Map.of());
    }
    return Map.of("id", id, "login", login, "name", name, "role", role);
  }

  @Override
  @Transactional
  public Map<String,String> requestFieldAccount(FieldRequest input) {
    String login = validLogin(input.login());
    String name = validName(input.name());
    String email = Objects.toString(input.email(), "").strip();
    if (email.length() > 254 || !email.matches("[^\\s@]+@[^\\s@.]+(?:\\.[^\\s@.]+)+"))
      throw invalid("Enter a valid email address.");
    if (!AccessRoles.isFieldRole(input.role())) throw invalid("Choose a TNV role.");
    String password = Objects.toString(input.password(), "");
    if (password.isBlank() || password.length() < 12 || password.getBytes(StandardCharsets.UTF_8).length > 72)
      throw invalid("Use at least 12 characters and at most 72 bytes.");
    if (!password.equals(input.confirmPassword())) throw invalid("Passwords do not match.");
    String hash = encoder.encode(password);
    boolean auto = database.queryForObject(
        "SELECT auto_approve FROM tnv_trackers.account_policy WHERE id=1 FOR UPDATE", Boolean.class);
    if (database.queryForObject("SELECT count(*) FROM app_users WHERE lower(login)=lower(?)", Integer.class,login)>0)
      throw unavailable();
    String id = UUID.randomUUID().toString();
    try {
      database.update("""
          INSERT INTO tnv_trackers.account_requests(id,login,pending_login,display_name,email,role,password_hash,status)
          VALUES (?,?,?,?,?,?,?,'PENDING')
          """, id,login,login.toLowerCase(Locale.ROOT),name,email,input.role(),hash);
    } catch (DuplicateKeyException duplicate) {
      throw unavailable();
    }
    if (auto) resolveRequest(id, "AUTO_APPROVED", null);
    return Map.of("status", auto ? "APPROVED" : "PENDING");
  }

  private ResponseStatusException unavailable() {
    return new ResponseStatusException(HttpStatus.CONFLICT,"Username already registered or awaiting approval.");
  }

  @Override
  public Map<String,Object> fieldRequests(Principal actor) {
    requireSuperAdmin(actor);
    return Map.of("autoApprove",database.queryForObject(
        "SELECT auto_approve FROM tnv_trackers.account_policy WHERE id=1", Boolean.class),
        "requests",database.queryForList("""
          SELECT id,login,display_name AS name,email,role,status,requested_at
          FROM tnv_trackers.account_requests
          ORDER BY CASE WHEN status='PENDING' THEN 0 ELSE 1 END, requested_at DESC
          """));
  }

  @Override
  @Transactional
  public void fieldPolicy(Principal actor, boolean enabled) {
    requireSuperAdmin(actor);
    database.update("UPDATE tnv_trackers.account_policy SET auto_approve=?,changed_by=? WHERE id=1",enabled,actor.id());
  }

  @Override
  @Transactional
  public void decideFieldRequest(Principal actor, String id, boolean approve) {
    requireSuperAdmin(actor);
    resolveRequest(id, approve ? "APPROVED" : "REJECTED", actor.id());
  }

  private void resolveRequest(String id, String status, String actorId) {
    var pending = database.queryForList("""
        SELECT login,display_name,role,password_hash FROM tnv_trackers.account_requests
        WHERE id=? AND status='PENDING' FOR UPDATE
        """,id);
    if (pending.isEmpty())
      throw new ResponseStatusException(HttpStatus.CONFLICT,"Request is no longer pending.");
    var row = pending.get(0);
    if (!status.equals("REJECTED")) {
      try {
        database.update("""
            INSERT INTO app_users(id,login,display_name,role,password_hash) VALUES(?,?,?,?,?)
            """, id,row.get("login"),row.get("display_name"),row.get("role"),row.get("password_hash"));
      } catch (DuplicateKeyException duplicate) {
        throw unavailable();
      }
    }
    database.update("""
        UPDATE tnv_trackers.account_requests SET status=?,decided_by=?,decided_at=CURRENT_TIMESTAMP,
          password_hash=NULL,pending_login=NULL WHERE id=?
        """,status,actorId,id);
  }

  private static String validLogin(String value) {
    String login = Objects.toString(value, "").trim();
    if (login.length() > 120 || !login.matches("[A-Za-z0-9][A-Za-z0-9._@-]*"))
      throw invalid("Use a username of up to 120 letters, numbers, dots, underscores, @ or hyphens.");
    return login;
  }

  private static String validName(String value) {
    String name = Objects.toString(value, "").trim();
    if (name.isBlank() || name.length() > 160)
      throw invalid("Enter a full name of up to 160 characters.");
    return name;
  }

  private static ResponseStatusException invalid(String message) {
    return new ResponseStatusException(HttpStatus.BAD_REQUEST,message);
  }
}
