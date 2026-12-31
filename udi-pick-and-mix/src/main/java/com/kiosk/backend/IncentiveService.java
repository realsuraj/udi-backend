package com.kiosk.backend;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@org.springframework.stereotype.Service
class IncentiveService implements IncentiveUseCase {
  private final JdbcTemplate db;
  IncentiveService(JdbcTemplate db) { this.db = db; }

  private Principal require(Principal request, String role) {
    Principal principal = request;
    if (principal == null || !role.equals(principal.role()))
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Insufficient role");
    return principal;
  }

  @Scheduled(initialDelay=10000, fixedDelay=60000)
  @Transactional
  public void settle() {
    db.execute("SELECT pg_advisory_xact_lock(73951261)");
    db.update("""
      INSERT INTO pick_and_mix.incentive_earnings(assignment_id,period_start,period_end,target_quantity,actual_quantity,fixed_reward,rate_per_packet,earned_amount)
      SELECT assignment_id,period_start,period_end,target_quantity,actual_quantity,fixed_reward,rate_per_packet,earned_amount
      FROM pick_and_mix.incentive_progress WHERE completed
      ON CONFLICT (assignment_id,period_start) DO UPDATE SET actual_quantity=excluded.actual_quantity,
        earned_amount=excluded.earned_amount,payment_status='PENDING',calculated_at=CURRENT_TIMESTAMP
      WHERE incentive_earnings.payment_status IN ('PENDING','APPROVED') AND
        (incentive_earnings.actual_quantity IS DISTINCT FROM excluded.actual_quantity OR incentive_earnings.earned_amount IS DISTINCT FROM excluded.earned_amount)
      """);
    db.update("""
      INSERT INTO pick_and_mix.incentive_adjustments(assignment_id,period_start,amount)
      SELECT e.assignment_id,e.period_start,v.earned_amount-e.earned_amount-coalesce(a.paid,0)
      FROM pick_and_mix.incentive_earnings e JOIN pick_and_mix.incentive_progress v USING(assignment_id,period_start)
      LEFT JOIN LATERAL (SELECT sum(amount) AS paid FROM pick_and_mix.incentive_adjustments x
        WHERE x.assignment_id=e.assignment_id AND x.period_start=e.period_start AND x.payment_status='PAID') a ON true
      WHERE e.payment_status='PAID' AND (v.earned_amount-e.earned_amount-coalesce(a.paid,0)<>0 OR EXISTS (
        SELECT 1 FROM pick_and_mix.incentive_adjustments x WHERE x.assignment_id=e.assignment_id AND x.period_start=e.period_start AND x.payment_status='PENDING'))
      ON CONFLICT (assignment_id,period_start) WHERE payment_status='PENDING' DO UPDATE SET amount=excluded.amount,calculated_at=CURRENT_TIMESTAMP
      WHERE incentive_adjustments.amount IS DISTINCT FROM excluded.amount
      """);
  }

  @Override
  public Map<String,Object> list(Principal request) {
    require(request,"SUPER_ADMIN");
    return Map.of("rules",db.queryForList("SELECT r.*,NOT EXISTS (SELECT 1 FROM pick_and_mix.incentive_rule_pauses p WHERE p.incentive_id=r.id AND p.resumed_at IS NULL) AS active FROM pick_and_mix.incentive_rules r ORDER BY start_date DESC,incentive_name"),
      "assignments",db.queryForList("SELECT a.*,p.name AS promoter_name FROM pick_and_mix.incentive_assignments a JOIN pick_and_mix.promoters p ON p.id=a.promoter_id ORDER BY p.name"),
      "adjustments",db.queryForList("""
        SELECT x.*,p.name AS promoter_name,r.incentive_name FROM pick_and_mix.incentive_adjustments x
        JOIN pick_and_mix.incentive_assignments a ON a.id=x.assignment_id
        JOIN pick_and_mix.promoters p ON p.id=a.promoter_id JOIN pick_and_mix.incentive_rules r ON r.id=a.incentive_id
        WHERE x.amount<>0 ORDER BY x.period_start DESC
        """),
      "earnings",db.queryForList("""
        SELECT v.*,p.name AS promoter_name,coalesce(e.payment_status,'IN_PROGRESS') AS payment_status,
          coalesce(e.earned_amount,v.earned_amount) AS settled_amount,
          CASE WHEN v.incentive_type='PER_PACKET' AND d.today BETWEEN v.period_start AND v.period_end
            AND d.today BETWEEN greatest(a.assigned_from,r.start_date)
              AND least(coalesce(a.assigned_to,'infinity'::date),coalesce(r.end_date,'infinity'::date))
          THEN (
            SELECT coalesce(sum(i.quantity),0)
            FROM pick_and_mix.sales s JOIN pick_and_mix.sale_items i ON i.sale_id=s.id
            WHERE s.promoter_id=v.promoter_id AND s.status='CONFIRMED' AND s.deleted_at IS NULL
              AND s.created_at >= (d.today::timestamp AT TIME ZONE 'Asia/Kolkata' AT TIME ZONE 'UTC')
              AND s.created_at < ((d.today+1)::timestamp AT TIME ZONE 'Asia/Kolkata' AT TIME ZONE 'UTC')
              AND (v.product_id IS NULL OR i.product_id=v.product_id)
              AND NOT EXISTS (SELECT 1 FROM pick_and_mix.incentive_rule_pauses pause
                WHERE pause.incentive_id=r.id AND s.created_at>=pause.paused_at
                  AND (pause.resumed_at IS NULL OR s.created_at<pause.resumed_at))
          ) END AS today_quantity
        FROM pick_and_mix.incentive_progress v JOIN pick_and_mix.promoters p ON p.id=v.promoter_id
        LEFT JOIN pick_and_mix.incentive_earnings e USING(assignment_id,period_start)
        JOIN pick_and_mix.incentive_assignments a ON a.id=v.assignment_id
        JOIN pick_and_mix.incentive_rules r ON r.id=a.incentive_id
        CROSS JOIN (SELECT (CURRENT_TIMESTAMP AT TIME ZONE 'Asia/Kolkata')::date AS today) d
        ORDER BY v.period_start DESC,p.name,v.incentive_name
        """));
  }

  @Override
  @Transactional
  public Map<String,String> create(Principal request, Rule rule) {
    require(request,"SUPER_ADMIN");
    validateRule(rule);
    return Map.of("id",insertRule(rule));
  }

  private String insertRule(Rule rule) {
    String id=UUID.randomUUID().toString();
    db.update("INSERT INTO pick_and_mix.incentive_rules(id,incentive_name,incentive_type,product_id,target_quantity,fixed_reward,rate_per_packet,start_date,end_date) VALUES(?,?,?,?,?,?,?,?,?)",
      id,rule.name(),rule.type(),rule.productId(),rule.target(),rule.reward(),rule.rate(),rule.start(),rule.end());
    for (String promoterId : new LinkedHashSet<>(rule.promoterIds())) {
      db.update("INSERT INTO pick_and_mix.incentive_assignments(id,incentive_id,promoter_id,assigned_from) VALUES(?,?,?,?)",UUID.randomUUID().toString(),id,promoterId,rule.start());
    }
    return id;
  }

  private void validateRule(Rule rule) {
    if (rule.name()==null || rule.name().isBlank() || rule.name().length()>160 || rule.start()==null || rule.promoterIds()==null || rule.promoterIds().isEmpty())
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Name, start date and promoters are required");
    if (rule.end()!=null && rule.end().isBefore(rule.start()))
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"End date must be on or after the start date");
    boolean packet="PER_PACKET".equals(rule.type());
    if (packet ? rule.rate()==null || rule.rate().signum()<=0 || rule.target()!=null || rule.reward()!=null
        : !("DAILY_TARGET".equals(rule.type()) || "MONTHLY_TARGET".equals(rule.type())) || rule.target()==null || rule.target()<=0 || rule.reward()==null || rule.reward().signum()<=0 || rule.rate()!=null)
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Enter valid target and reward amounts");
  }

  private Map<String,Object> lockedRule(String id) {
    db.execute("SELECT pg_advisory_xact_lock(73951261)");
    var rows=db.queryForList("SELECT * FROM pick_and_mix.incentive_rules WHERE id=? FOR UPDATE",id);
    if(rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Incentive not found");
    return rows.get(0);
  }

  private LocalDate date(Object value) {
    return value==null?null:LocalDate.parse(value.toString());
  }

  @Override
  @Transactional
  public Map<String,String> edit(Principal request, String id, Rule rule) {
    require(request,"SUPER_ADMIN");
    validateRule(rule);
    var old=lockedRule(id);
    LocalDate today=LocalDate.now(ZoneId.of("Asia/Kolkata"));
    LocalDate start=date(old.get("start_date")), end=date(old.get("end_date"));
    if (end!=null && end.isBefore(today)) throw new ResponseStatusException(HttpStatus.CONFLICT,"This incentive has ended");
    LocalDate boundary="DAILY_TARGET".equals(old.get("incentive_type"))?today:today.withDayOfMonth(1);
    if (start.isBefore(boundary)) {
      if (!rule.start().equals(boundary)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Changes must start at the beginning of the current incentive period");
      db.update("UPDATE pick_and_mix.incentive_rules SET end_date=? WHERE id=?",boundary.minusDays(1),id);
      String replacement=insertRule(rule);
      db.update("INSERT INTO pick_and_mix.incentive_rule_pauses(incentive_id,paused_at,resumed_at) SELECT ?,paused_at,resumed_at FROM pick_and_mix.incentive_rule_pauses WHERE incentive_id=?",replacement,id);
      return Map.of("id",replacement);
    }
    db.update("UPDATE pick_and_mix.incentive_rules SET incentive_name=?,incentive_type=?,product_id=?,target_quantity=?,fixed_reward=?,rate_per_packet=?,start_date=?,end_date=? WHERE id=?",
      rule.name(),rule.type(),rule.productId(),rule.target(),rule.reward(),rule.rate(),rule.start(),rule.end(),id);
    db.update("DELETE FROM pick_and_mix.incentive_assignments WHERE incentive_id=?",id);
    for(String promoter : new LinkedHashSet<>(rule.promoterIds()))
      db.update("INSERT INTO pick_and_mix.incentive_assignments(id,incentive_id,promoter_id,assigned_from) VALUES(?,?,?,?)",UUID.randomUUID().toString(),id,promoter,rule.start());
    return Map.of("id",id);
  }

  @Override
  @Transactional
  public void status(Principal request, String id, Activation activation) {
    require(request,"SUPER_ADMIN");
    var rule=lockedRule(id);
    LocalDate end=date(rule.get("end_date"));
    if(end!=null && end.isBefore(LocalDate.now(ZoneId.of("Asia/Kolkata"))))
      throw new ResponseStatusException(HttpStatus.CONFLICT,"This incentive has ended");
    if(activation.active()) {
      db.update("UPDATE pick_and_mix.incentive_rule_pauses SET resumed_at=CURRENT_TIMESTAMP AT TIME ZONE 'UTC' WHERE incentive_id=? AND resumed_at IS NULL",id);
    } else {
      db.update("INSERT INTO pick_and_mix.incentive_rule_pauses(incentive_id) VALUES(?) ON CONFLICT (incentive_id) WHERE resumed_at IS NULL DO NOTHING",id);
    }
  }

  @Override
  @Transactional
  public void end(Principal request, String id, Map<String,LocalDate> body) {
    require(request,"SUPER_ADMIN");
    LocalDate end=body.get("end");
    if (end==null || end.isBefore(LocalDate.now(ZoneId.of("Asia/Kolkata"))))
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Choose today or a future end date");
    db.update("UPDATE pick_and_mix.incentive_rules SET end_date=? WHERE id=?",end,id);
  }

  @Override
  @Transactional
  public void payment(Principal request, String assignment, LocalDate period, Map<String,String> body) {
    require(request,"SUPER_ADMIN");
    settle();
    String status=body.get("status");
    if (!Set.of("APPROVED","PAID").contains(status)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid payment status");
    String previous=status.equals("PAID")?"APPROVED":"PENDING";
    if(db.update("UPDATE pick_and_mix.incentive_earnings SET payment_status=?,paid_at=CASE WHEN ?='PAID' THEN CURRENT_TIMESTAMP ELSE NULL END WHERE assignment_id=? AND period_start=? AND payment_status=?",status,status,assignment,period,previous)!=1)
      throw new ResponseStatusException(HttpStatus.CONFLICT,"Earnings are not ready for this action");
  }

  @Override
  @Transactional
  public void payAdjustment(Principal request, long id) {
    require(request,"SUPER_ADMIN");
    settle();
    if (db.update("UPDATE pick_and_mix.incentive_adjustments SET payment_status='PAID',paid_at=CURRENT_TIMESTAMP WHERE id=? AND payment_status='PENDING' AND amount<>0",id)!=1)
      throw new ResponseStatusException(HttpStatus.CONFLICT,"Adjustment is not ready for payment");
  }

  @Override
  public List<Map<String,Object>> promoter(Principal request) {
    String promoterId=require(request,"PROMOTER").promoterId();
    return db.queryForList("SELECT * FROM pick_and_mix.incentive_progress WHERE promoter_id=? AND NOT completed ORDER BY incentive_type,incentive_name",promoterId);
  }

  @Override
  public Map<String,Object> promoterSummary(Principal request) {
    String promoterId=require(request,"PROMOTER").promoterId();
    var totalObj=db.queryForObject(
        "SELECT COALESCE(SUM(earned_amount),0) FROM pick_and_mix.incentive_progress WHERE promoter_id=?",
        java.math.BigDecimal.class,promoterId);
    double total=totalObj==null?0:totalObj.doubleValue();
    double today=0;
    var active=db.queryForList(
        "SELECT p.*, r.incentive_type AS rule_type FROM pick_and_mix.incentive_progress p " +
        "JOIN pick_and_mix.incentive_assignments a ON a.id=p.assignment_id " +
        "JOIN pick_and_mix.incentive_rules r ON r.id=a.incentive_id " +
        "WHERE p.promoter_id=? AND NOT p.completed",
        promoterId);
    for (var row : active) {
      String type=String.valueOf(row.get("incentive_type"));
      Object start=row.get("period_start");
      Object end=row.get("period_end");
      double earned=row.get("earned_amount") instanceof Number n?n.doubleValue():0;
      if ("DAILY_TARGET".equals(type) || (start!=null && start.equals(end))) {
        today+=earned;
      } else if ("PER_PACKET".equals(type)) {
        double rate=row.get("rate_per_packet") instanceof Number n?n.doubleValue():0;
        String productId=row.get("product_id")==null?null:String.valueOf(row.get("product_id"));
        String assignmentId=String.valueOf(row.get("assignment_id"));
        var qtyObj=db.queryForObject("""
            SELECT COALESCE(SUM(i.quantity),0)
            FROM pick_and_mix.sales s
            JOIN pick_and_mix.sale_items i ON i.sale_id=s.id
            JOIN pick_and_mix.incentive_assignments a ON a.id=?
            JOIN pick_and_mix.incentive_rules r ON r.id=a.incentive_id
            WHERE s.promoter_id=? AND s.status='CONFIRMED' AND s.deleted_at IS NULL
              AND s.created_at >= (((CURRENT_TIMESTAMP AT TIME ZONE 'Asia/Kolkata')::date)::timestamp AT TIME ZONE 'Asia/Kolkata' AT TIME ZONE 'UTC')
              AND s.created_at < ((((CURRENT_TIMESTAMP AT TIME ZONE 'Asia/Kolkata')::date + 1)::timestamp) AT TIME ZONE 'Asia/Kolkata' AT TIME ZONE 'UTC')
              AND (?::text IS NULL OR i.product_id=?)
              AND NOT EXISTS (
                SELECT 1 FROM pick_and_mix.incentive_rule_pauses pause
                WHERE pause.incentive_id=r.id AND s.created_at>=pause.paused_at
                  AND (pause.resumed_at IS NULL OR s.created_at<pause.resumed_at)
              )
            """,java.math.BigDecimal.class,assignmentId,promoterId,productId,productId);
        today+=(qtyObj==null?0:qtyObj.doubleValue())*rate;
      }
    }
    double previous=Math.max(0,total-today);
    return Map.of("total",total,"today",today,"previous",previous);
  }
}
