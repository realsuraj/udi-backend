package com.kiosk.backend;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.io.*;
import java.time.LocalDate;
import java.util.*;
import java.util.zip.GZIPOutputStream;

import com.kiosk.backend.FinanceQueryUseCase.*;

@RestController
@RequestMapping("/api/v1")
final class FinanceController {
  static final String DOWNLOAD_PATH = SessionRoutes.FINANCE_EXPORT;
  private final FinanceQueryUseCase queries;
  private final FinanceImportUseCase imports;
  private final SessionPort tokens;

  FinanceController(FinanceQueryUseCase queries, FinanceImportUseCase imports, SessionPort tokens) {
    this.queries = queries;
    this.imports = imports;
    this.tokens = tokens;
  }

  @GetMapping("/admin/finance/imports")
  ResponseEntity<List<Map<String, Object>>> history(HttpServletRequest request) {
    authorize((Principal) request.getAttribute("principal"));
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(imports.history());
  }

  record BrowserImport(String filename, String digest, long rowCount) {}

  @PutMapping(value = "/admin/finance/row-imports/{id}", consumes = MediaType.APPLICATION_JSON_VALUE)
  ResponseEntity<Void> beginImport(HttpServletRequest request, @PathVariable UUID id, @RequestBody BrowserImport upload) {
    var actor = authorize((Principal) request.getAttribute("principal"));
    imports.begin(id, upload.filename(), upload.digest(), upload.rowCount(), actor);
    return ResponseEntity.noContent().build();
  }

  @PutMapping(value = "/admin/finance/row-imports/{id}/batches/{index}", consumes = MediaType.APPLICATION_JSON_VALUE)
  ResponseEntity<Void> importBatch(HttpServletRequest request, @PathVariable UUID id, @PathVariable int index)
      throws IOException {
    var actor = authorize((Principal) request.getAttribute("principal"));
    if (request.getContentLengthLong() > FinanceImportUseCase.MAX_BATCH_BYTES)
      throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "Finance row batches must be 512 KiB or smaller.");
    imports.append(id, index, request.getInputStream(), actor);
    return ResponseEntity.noContent().build();
  }

  @PostMapping("/admin/finance/row-imports/{id}/complete")
  ResponseEntity<Void> completeImport(HttpServletRequest request, @PathVariable UUID id) {
    imports.complete(id, authorize((Principal) request.getAttribute("principal")));
    return ResponseEntity.accepted().cacheControl(CacheControl.noStore()).build();
  }

  @DeleteMapping("/admin/finance/row-imports/{id}")
  ResponseEntity<Void> cancelImport(HttpServletRequest request, @PathVariable UUID id) {
    imports.cancel(id, authorize((Principal) request.getAttribute("principal")));
    return ResponseEntity.noContent().build();
  }

  record Filters(@DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                 @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                 String brand, String city, String region, String state) {
    Criteria criteria() { return new Criteria(from, to, brand, city, region, state); }
  }

  @GetMapping("/admin/finance/entries")
  ResponseEntity<Entries> entries(HttpServletRequest request, @ModelAttribute Filters filters,
                                  @RequestParam Map<String, String> params,
                                  @RequestParam(required = false) String cursor,
                                  @RequestParam(defaultValue = "25") int size) {
    authorize((Principal) request.getAttribute("principal"));
    return ResponseEntity.ok().cacheControl(CacheControl.noStore())
        .body(queries.entries(filters.criteria(), params, cursor, size));
  }

  @GetMapping("/admin/finance/dashboard")
  ResponseEntity<Dashboard> dashboard(HttpServletRequest request, @ModelAttribute Filters filters,
                                     @RequestParam(defaultValue = "brand") String group) {
    authorize((Principal) request.getAttribute("principal"));
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(queries.dashboard(filters.criteria(), group));
  }

  @GetMapping("/auth/admin/finance-export")
  void export(HttpServletRequest request, HttpServletResponse response, @ModelAttribute Filters filters,
              @RequestParam Map<String, String> params,
              @RequestParam(defaultValue = "true") boolean compressed,
              @CookieValue(name = SessionRoutes.COOKIE, required = false) String session) throws IOException {
    if ("cross-site".equalsIgnoreCase(request.getHeader("Sec-Fetch-Site")))
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Cross-site downloads are unavailable.");
    authorize(tokens.backupDownloadUser(session));
    queries.export(filters.criteria(), params, () -> {
      response.setContentType(compressed ? "application/gzip" : "text/csv;charset=UTF-8");
      response.setHeader(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
          .filename(compressed ? "finance-export.csv.gz" : "finance-export.csv").build().toString());
      response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
      response.setHeader("X-Accel-Buffering", "no");
      response.setHeader("X-Content-Type-Options", "nosniff");
      var destination = new BufferedOutputStream(response.getOutputStream(), 128 * 1024);
      return compressed ? new GZIPOutputStream(destination, 128 * 1024) : destination;
    });
  }

  private static Principal authorize(Principal principal) {
    if (principal == null || !AccessRoles.canUseFinance(principal.role()))
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Finance access required.");
    return principal;
  }
}
