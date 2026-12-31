package com.kiosk.backend;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.List;
import java.util.Objects;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** Uses the same Indian city snapshot as the existing mobile city API fallback. */
final class IndiaCityCatalog {
  private static final Map<String, String> STATE_NAMES = new HashMap<>();
  private static final Map<String, String> CITIES = load();

  private static Map<String, String> load() {
    try (var input = IndiaCityCatalog.class.getResourceAsStream("/india-locations.json")) {
      var data = new ObjectMapper().readTree(input);
      Map<String, String> cities = new HashMap<>();
      for (var state : data.get("states")) {
        STATE_NAMES.put(state.get("iso2").asText(), state.get("name").asText());
        for (var city : data.get("cities").path(state.get("iso2").asText())) {
          cities.put(city.asText() + ", " + state.get("name").asText(), state.get("iso2").asText());
        }
      }
      return Map.copyOf(cities);
    } catch (IOException error) {
      throw new IllegalStateException("Could not load Indian city catalog", error);
    }
  }

  static String require(Object value) {
    String city = Objects.toString(value, "").strip();
    if (!CITIES.containsKey(city)) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Select a valid Indian city and state from the city list.");
    }
    return city;
  }

  static String resolveZoneCity(String city, String zone) {
    List<String> states = zone == null ? null : BusinessZones.STATES.get(zone);
    if (states == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose a valid zone.");
    var matches = CITIES.entrySet().stream()
        .filter(entry -> entry.getKey().equalsIgnoreCase(city)
            || entry.getKey().substring(0, entry.getKey().indexOf(',')).equalsIgnoreCase(city))
        .toList();
    if (matches.isEmpty()) {
      if (city.contains(",")) {
        String name = city.substring(0,city.indexOf(',')).strip();
        String state = city.substring(city.indexOf(',')+1).strip();
        var matchingState = states.stream().map(STATE_NAMES::get).filter(value -> value.equalsIgnoreCase(state)).findFirst();
        boolean knownName = CITIES.keySet().stream().anyMatch(value -> value.substring(0,value.indexOf(',')).equalsIgnoreCase(name));
        if (!name.isEmpty() && !knownName && matchingState.isPresent()) return name + ", " + matchingState.get();
      }
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose a city suggestion to link its state.");
    }
    var regional = matches.stream().filter(entry -> states.contains(entry.getValue())).toList();
    if (regional.size() == 1) return regional.get(0).getKey();
    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, regional.isEmpty()
        ? "Choose a city in the selected zone." : "Choose the matching city suggestion.");
  }
}
