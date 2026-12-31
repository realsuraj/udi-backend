package com.kiosk.backend;

import java.util.*;

interface CoordinateRequestUseCase {
  Map<String, String> submit(Principal actor, PromoterCoordinateRequests.Submission submission);
  Map<String, String> review(Principal actor, String promoterId, String id, PromoterCoordinateRequests.Review review);
  String latestStatus(String promoterId, Object locationId);
  Map<String, Map<String, Object>> pendingByPromoter();
  void cancelPending(Principal actor, String promoterId);
}
