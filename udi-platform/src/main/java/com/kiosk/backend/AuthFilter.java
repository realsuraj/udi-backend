package com.kiosk.backend;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.filter.OncePerRequestFilter;

import java.util.*;

class AuthFilter extends OncePerRequestFilter {
  private final SessionPort tokens; AuthFilter(SessionPort t){tokens=t;}
  @Override protected boolean shouldNotFilter(HttpServletRequest request) {
    String path = request.getRequestURI();
    boolean get = "GET".equals(request.getMethod());
    return !path.startsWith("/api/v1/") || path.matches("/api/v1/auth/(admin/)?(login|refresh|logout)")
        || ("POST".equals(request.getMethod()) && "/api/v1/auth/tnv-account-requests".equals(path))
        || "OPTIONS".equals(request.getMethod())
        || (get && (path.matches("/api/v1/auth/admin/backup-download/[a-f0-9-]{36}")
            || SessionRoutes.FINANCE_EXPORT.equals(path) || UploadedBackupController.DOWNLOAD_PATH.equals(path) || UploadedBackupController.SAFETY_DOWNLOAD_PATH.equals(path)))
        || ((get || "POST".equals(request.getMethod())) && UploadedBackupController.PATH.equals(path))
        || ("POST".equals(request.getMethod()) && UploadedBackupController.RESTORE_PATH.equals(path));
  }
  @Override protected void doFilterInternal(HttpServletRequest req,HttpServletResponse res,FilterChain chain)throws ServletException,java.io.IOException {
    boolean locationPost = req.getMethod().equals("POST") && Set.of(
        "/api/v1/promoter/location-events/batch","/api/v1/promoter/location-status").contains(req.getRequestURI());
    String auth=req.getHeader("Authorization");
    Principal p=auth!=null&&auth.startsWith("Bearer ") ?
        (locationPost ? tokens.verifyLocationToken(auth.substring(7)) : tokens.verify(auth.substring(7))) : null;
    if(p==null){res.setStatus(401);res.setContentType("application/json");res.getWriter().write("{\"error\":\"Authentication required\"}");return;}
    String path = req.getRequestURI();
    if (AccessRoles.isFieldRole(p.role()) && !path.startsWith("/api/v1/admin/trackers/")
        && !"/api/v1/auth/change-password".equals(path)) {
      res.sendError(403,"Tracker access only");
      return;
    }
    if (AccessRoles.FINANCE.equals(p.role()) && !path.startsWith("/api/v1/admin/finance/")
        && !"/api/v1/auth/change-password".equals(path)) {
      res.setStatus(403);
      res.setContentType("application/json");
      res.getWriter().write("{\"error\":\"This account only has finance access\"}");
      return;
    }
    req.setAttribute("principal",p);chain.doFilter(req,res);
  }
}
