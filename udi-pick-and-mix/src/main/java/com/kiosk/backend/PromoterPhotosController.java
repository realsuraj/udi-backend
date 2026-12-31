package com.kiosk.backend;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.core.io.Resource;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.*;

import com.kiosk.backend.PromoterPhotosUseCase.*;

@RestController
@RequestMapping("/api/v1")
class PromoterPhotosController {
  private final PromoterPhotosUseCase operations;

  private final PhotoStoragePort files;

  PromoterPhotosController(PromoterPhotosUseCase operations, PhotoStoragePort files) {
    this.files = files;
    this.operations = operations;
  }

  @PostMapping(value = "/promoter/photos", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  Photo upload(HttpServletRequest request, @RequestParam("file") MultipartFile file, @ModelAttribute Submission submission) {
    return operations.upload((Principal) request.getAttribute("principal"), () -> files.read(file), submission);
  }

  @DeleteMapping("/admin/promoter-photos/{id}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void delete(HttpServletRequest request, @PathVariable UUID id) {
    operations.delete((Principal) request.getAttribute("principal"), id);
  }

  @GetMapping("/admin/promoter-issues")
  List<Issue> issues(HttpServletRequest request, @RequestParam(defaultValue="false") boolean resolved,
                     @RequestParam(required=false) UUID before) {
    return operations.issues((Principal) request.getAttribute("principal"), resolved, before);
  }

  @PostMapping("/admin/promoter-issues/{id}/resolve")
  Map<String,Boolean> resolve(HttpServletRequest request, @PathVariable UUID id, @RequestBody Resolution resolution) {
    return operations.resolve((Principal) request.getAttribute("principal"), id, resolution);
  }

  @GetMapping("/admin/promoter-photos")
  GalleryPage gallery(HttpServletRequest request, @RequestParam(required = false) String kind,
                      @RequestParam(required = false) UUID before) {
    return operations.gallery((Principal) request.getAttribute("principal"), kind, before);
  }

  @GetMapping("/promoter/photos")
  GalleryPage ownGallery(HttpServletRequest request, @RequestParam(required = false) String kind,
                         @RequestParam(required = false) UUID before) {
    return operations.ownGallery((Principal) request.getAttribute("principal"), kind, before);
  }

  @GetMapping("/photos/{id}")
  ResponseEntity<Resource> image(HttpServletRequest request, @PathVariable UUID id,
                                 @RequestParam(defaultValue = "false") boolean thumbnail) {
    var path = operations.image((Principal) request.getAttribute("principal"), id, thumbnail);
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.IMAGE_JPEG)
        .header("X-Content-Type-Options", "nosniff").body(new org.springframework.core.io.FileSystemResource(path));
  }
}
