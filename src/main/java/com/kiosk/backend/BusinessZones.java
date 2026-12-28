package com.kiosk.backend;

import java.util.Set;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

final class BusinessZones {
  private static final List<String> WEST = List.of("MH", "GJ", "GA", "DH", "MP");
  private static final List<String> SOUTH = List.of("AP", "KA", "KL", "TN", "TG", "PY", "LD", "AN");
  private static final List<String> EAST = List.of("BR", "CT", "JH", "OR", "WB", "AR", "AS", "MN", "ML", "MZ", "NL", "SK", "TR");
  private static final List<String> NORTH = List.of("CH", "DL", "HR", "HP", "JK", "LA", "PB", "RJ", "UP", "UK");
  static final Map<String, List<String>> STATES = Map.of(
      "WEST01", WEST, "REST OF WEST07", WEST,
      "SOUTH02", SOUTH, "REST OF SOUTH12", SOUTH,
      "EAST03", EAST, "REST OF EAST10", EAST,
      "NORTH04", NORTH, "REST OF NORTH13", NORTH);
  private static final Set<String> ZONES = Set.of(
      "WEST01", "SOUTH02", "EAST03", "NORTH04",
      "REST OF WEST07", "REST OF EAST10", "REST OF SOUTH12", "REST OF NORTH13");

  private BusinessZones() {}

  static String optional(Object raw) {
    if (raw == null || raw.toString().isBlank()) return null;
    if (!(raw instanceof String zone) || !ZONES.contains(zone))
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose a valid zone.");
    return zone;
  }
}
