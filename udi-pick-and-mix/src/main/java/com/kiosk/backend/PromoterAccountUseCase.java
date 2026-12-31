package com.kiosk.backend;

import java.util.*;

interface PromoterAccountUseCase {
  record ProfileEdit(String fullName,String mobile,String email) {}
  Map<String,Object> profile(Principal r, String authorization);
  Map<String,String> requestKioskCoordinates(Principal request, PromoterCoordinateRequests.Submission submission);
  Map<String,Object> editOwnProfile(Principal request, ProfileEdit edit, String authorization);
  List<Map<String,Object>> promoters(Principal request);
  Map<String,Object> addPromoter(Principal request, Map<String,Object> body);
  Map<String,Object> editPromoter(Principal request, String id, Map<String,Object> body);
  Map<String,String> reviewKioskCoordinates(Principal request, String id, String requestId, PromoterCoordinateRequests.Review review);
  void setPromoterPassword(Principal request, String id, Map<String,Object> body);
  void delPromoter(Principal request, String id);
}
