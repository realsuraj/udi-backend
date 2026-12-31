package com.kiosk.backend;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import javax.imageio.ImageIO;
import java.io.*;
import java.util.*;

import com.kiosk.backend.TrackerUseCase.*;

@RestController
@RequestMapping("/api/v1/admin/trackers/{tracker}")
class FieldTrackerController {
  private final TrackerUseCase trackerService;
  private final PhotoStoragePort images;

  FieldTrackerController(TrackerUseCase trackerService, PhotoStoragePort images) {
    this.trackerService = trackerService;
    this.images = images;
  }

  private boolean personal(HttpServletRequest request) {
    var actor = (Principal) request.getAttribute("principal");
    return "true".equals(request.getParameter("mobile")) && actor != null && AccessRoles.isFieldRole(actor.role());
  }

  @GetMapping
  Map<String,Object> list(HttpServletRequest request, @PathVariable String tracker, @RequestParam int year) {
    return trackerService.list((Principal) request.getAttribute("principal"), tracker, year, personal(request));
  }

  @GetMapping("/masters")
  Map<String,Object> listMasters(HttpServletRequest request,@PathVariable String tracker) {
    return trackerService.listMasters((Principal) request.getAttribute("principal"), tracker);
  }

  @PostMapping(value="/masters",consumes=MediaType.APPLICATION_JSON_VALUE)
  Map<String,Object> addMaster(HttpServletRequest request,@PathVariable String tracker,@RequestBody Master input) {
    return trackerService.addMaster((Principal) request.getAttribute("principal"), tracker, input);
  }

  @PutMapping(value="/masters",consumes=MediaType.APPLICATION_JSON_VALUE)
  Map<String,Object> editMaster(HttpServletRequest request,@PathVariable String tracker,@RequestBody Master input) {
    return trackerService.editMaster((Principal) request.getAttribute("principal"), tracker, input);
  }

  @DeleteMapping("/masters")
  Map<String,Object> deleteMaster(HttpServletRequest request,@PathVariable String tracker,@RequestBody Master input) {
    return trackerService.deleteMaster((Principal) request.getAttribute("principal"), tracker, input);
  }

  @DeleteMapping("/{serial}")
  ResponseEntity<Void> delete(HttpServletRequest request,@PathVariable String tracker,@PathVariable int serial,
                              @RequestParam int revision, @RequestParam(required=false) UUID operationId) {
    trackerService.delete((Principal) request.getAttribute("principal"), tracker, serial, revision, personal(request), operationId);
    return ResponseEntity.noContent().build();
  }

  @GetMapping("/{serial}/photo")
  ResponseEntity<byte[]> photo(HttpServletRequest request, @PathVariable String tracker,@PathVariable int serial) {
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.IMAGE_JPEG)
        .body(trackerService.photo((Principal) request.getAttribute("principal"), tracker, serial, personal(request)));
  }

  @PostMapping(consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
  Map<String,Integer> save(HttpServletRequest request,@PathVariable String tracker,
      @RequestParam(required=false) UUID operationId, @RequestPart("activity") Activity input,@RequestPart(value="photo",required=false) MultipartFile photo) {
    return trackerService.save((Principal) request.getAttribute("principal"), tracker, input, photo == null ? null : () -> jpeg(photo), personal(request), operationId);
  }

  private byte[] jpeg(MultipartFile photo) {
    var output = new ByteArrayOutputStream();
    try {
      if (!ImageIO.write(PromoterPhotoFiles.resized(images.read(photo),1600),"jpeg",output))
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Could not convert photo.");
    } catch (IOException error) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Could not read photo."); }
    return output.toByteArray();
  }
}
