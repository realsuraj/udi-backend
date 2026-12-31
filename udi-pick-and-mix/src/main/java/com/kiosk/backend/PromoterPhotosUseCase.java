package com.kiosk.backend;

import java.time.Instant;
import java.util.*;

interface PromoterPhotosUseCase {
  record Submission(String uploadId, String kind, String source, String capturedAt, Double latitude,
                    Double longitude, Double accuracyMeters, String locationAt, String note, String punchId) {}
  record Photo(String id, String kind, String source, String imageUrl, String promoterId, String promoterName,
               String employeeCode, String locationId, String locationName, String timezone, Instant capturedAt,
               Instant uploadedAt, Double latitude, Double longitude, Double accuracyMeters, Instant locationAt,
               String note, String punchId) {}
  record GalleryPage(List<Photo> items, String nextBefore) {}
  record Issue(Photo photo, String mobile, String email, Instant resolvedAt, String resolvedBy, String resolution) {}
  record Resolution(String note) {}

  interface ImageSource { java.awt.image.BufferedImage read(); }

  Photo upload(Principal request, ImageSource file, Submission submission);
  void delete(Principal request, UUID id);
  List<Issue> issues(Principal request, boolean resolved, UUID before);
  Map<String,Boolean> resolve(Principal request, UUID id, Resolution resolution);
  GalleryPage gallery(Principal request, String kind, UUID before);
  GalleryPage ownGallery(Principal request, String kind, UUID before);
  java.nio.file.Path image(Principal request, UUID id, boolean thumbnail);
}
