package com.kiosk.backend;

import com.fasterxml.jackson.annotation.JsonAlias;
import java.time.LocalDate;
import java.util.*;

interface TrackerUseCase {
  record Activity(Integer serial, Integer revision, @JsonAlias("asmId") String userId,
                  @JsonAlias("asmName") String userName, String city,
                  LocalDate start, LocalDate end, String status, String purpose, String brand,
                  String store, String displayType, String location, String allocatedBy, boolean removePhoto,
                  boolean createOutlet, String channel, String zone, boolean zoneLinkedCity) {}

  record Master(String type, String name, String city, String previousName) {}

  interface PhotoSource { List<byte[]> read(); }

  Map<String,Object> list(Principal request, String tracker, int year, boolean personal);
  Map<String,Object> listMasters(Principal request, String tracker);
  Map<String,Object> addMaster(Principal request, String tracker, Master input);
  Map<String,Object> editMaster(Principal request, String tracker, Master input);
  Map<String,Object> deleteMaster(Principal request, String tracker, Master input);
  void delete(Principal request, String tracker, int serial, int revision, boolean personal, UUID operationId);
  byte[] photo(Principal request, String tracker, int serial, String id, boolean personal);
  List<Map<String,Object>> history(Principal actor, String tracker, int serial, boolean personal);
  PhotoPolicy photoPolicy(Principal actor, String tracker, PhotoPolicy policy);
  Map<String,Integer> save(Principal request, String tracker, Activity input, PhotoSource photo, boolean personal, UUID operationId);
}
