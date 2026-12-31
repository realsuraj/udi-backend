package com.kiosk.backend;

import java.time.LocalDate;
import java.util.*;

interface IncentiveUseCase {
  record Rule(String name,String type,String productId,Integer target,java.math.BigDecimal reward,
              java.math.BigDecimal rate,LocalDate start,LocalDate end,List<String> promoterIds) {}
  record Activation(boolean active) {}

  Map<String,Object> list(Principal request);
  Map<String,String> create(Principal request, Rule rule);
  Map<String,String> edit(Principal request, String id, Rule rule);
  void status(Principal request, String id, Activation activation);
  void end(Principal request, String id, Map<String,LocalDate> body);
  void payment(Principal request, String assignment, LocalDate period, Map<String,String> body);
  void payAdjustment(Principal request, long id);
  List<Map<String,Object>> promoter(Principal request);
  Map<String,Object> promoterSummary(Principal request);
}
