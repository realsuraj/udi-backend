package com.kiosk.backend;

import com.kiosk.backend.TrackerUseCase.*;
import java.util.*;

interface TrackerRepository {
  enum Scope {
    ALL, ASSIGNED, PERSONAL;

    String managerId(Principal actor) {
      return this == ASSIGNED ? actor.id() : null;
    }
  }

  record ActivityWrite(String tracker, int serial, String asmId, String name, String city, Activity input,
      String purpose, String brand, String store, String display, String location, String allocatedBy,
      byte[] jpeg, Principal actor, String channel, String zone, Scope scope, boolean travel) {}

  List<Map<String,Object>> activities(String tracker, int year, Scope scope, Principal actor);
  List<Map<String,Object>> people(boolean allEmployees, Principal actor);
  List<String> brands();
  List<Map<String,Object>> stores();
  void lockMasters();
  int addBrand(String name);
  int addStore(String name, String city);
  List<String> lockBrand(String previousName);
  Integer duplicates(String name, String current);
  void renameBrand(String name, String current);
  int removeBrand(String name);
  int removeStore(String name, String city);
  int delete(Principal actor, String tracker, int serial, int revision, Scope scope);
  List<byte[]> photo(String tracker, int serial, Scope scope, Principal actor);
  List<String> asmNames(String asmId);
  Integer brandCount(String brand);
  List<Map<String,Object>> matchingStores(String store, String city);
  void registerStore(String store, String city);
  Integer storeCount(String store, String city);
  Integer lockUpload(String owner, String tracker, UUID operationId);
  void acknowledge(String owner, String tracker, UUID operationId, int serial);
  void increment(String tracker);
  Integer serial(String tracker);
  void insert(ActivityWrite data);
  int update(ActivityWrite data);
}
