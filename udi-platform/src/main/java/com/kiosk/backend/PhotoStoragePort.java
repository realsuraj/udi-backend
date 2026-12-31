package com.kiosk.backend;

import java.util.*;
import java.nio.file.Path;
import java.awt.image.BufferedImage;
import org.springframework.web.multipart.MultipartFile;

interface PhotoStoragePort {
  BufferedImage read(MultipartFile file);
  Path path(String kind, UUID id, boolean thumbnail);
  void save(String kind, UUID id, BufferedImage photo);
  void discard(String kind, UUID id);
}
