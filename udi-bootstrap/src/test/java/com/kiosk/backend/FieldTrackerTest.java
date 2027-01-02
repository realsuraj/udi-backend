package com.kiosk.backend;

import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.*;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import java.util.UUID;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import javax.imageio.ImageIO;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class FieldTrackerTest {
  private MockMvc mvc;
  private String admin,asm,other,finance,owner,brandManager,ho;
  private final String path="/api/v1/admin/trackers/";
  private final String travel="""
      {"asmName":"Other","city":"Pune","start":"2026-12-28","end":"2027-01-09","purpose":"Visit","status":"Planned"}
      """.trim();

  @BeforeEach void setup() throws Exception {
    var source = new JdbcDataSource();
    source.setURL("jdbc:h2:mem:"+UUID.randomUUID()+";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");
    TestDatabaseSchema.populate(source);
    TestDatabaseSchema.populateInventoryAudit(source);
    // H2 resolves references relative to the new table rather than the connection search path.
    var migration=new ClassPathResource("db/migration/V38__field_operations.sql")
        .getContentAsString(java.nio.charset.StandardCharsets.UTF_8).replace("REFERENCES app_users","REFERENCES public.app_users");
    new ResourceDatabasePopulator(new org.springframework.core.io.ByteArrayResource(migration.getBytes())).execute(source);
    new ResourceDatabasePopulator(new ClassPathResource("db/migration/V39__field_masters_and_deletion.sql"), new ClassPathResource("db/migration/V41__mobile_tracker_accounts.sql"), new ClassPathResource("db/migration/V46__field_profiles.sql"), new ClassPathResource("db/migration/V47__visibility_allocation_details.sql"),
        new ClassPathResource("db/migration/V56__field_activity_channels_and_zones.sql"),
        new ClassPathResource("db/migration/V61__field_business_zones.sql")).execute(source);
    var db = new JdbcTemplate(source);
    db.execute("ALTER SCHEMA field_ops RENAME TO tnv_trackers");
    new ResourceDatabasePopulator(new ClassPathResource("db/migration/V67__cascade_brand_master_renames.sql")).execute(source);
    new ResourceDatabasePopulator(new ClassPathResource("db/migration/V68__tnv_account_requests.sql")).execute(source);
    new ResourceDatabasePopulator(new ClassPathResource("db/migration/V70__tnv_account_request_email.sql")).execute(source);
    new ResourceDatabasePopulator(new ClassPathResource("db/migration/V69__tracker_upload_receipts.sql")).execute(source);
    var split=new ClassPathResource("db/migration/V71__split_tracker_and_photo_history.sql")
        .getContentAsString(java.nio.charset.StandardCharsets.UTF_8).replace("REFERENCES app_users","REFERENCES public.app_users");
    new ResourceDatabasePopulator(new org.springframework.core.io.ByteArrayResource(split.getBytes())).execute(source);
    new ResourceDatabasePopulator(new ClassPathResource("db/migration/V72__store_photo_expiry_schedule.sql")).execute(source);
    prepare(db);
  }

  private TokenService sessions;
  private JdbcTemplate database;

  private void prepare(JdbcTemplate db) {
    database=db;
    var encoder=new BCryptPasswordEncoder(4);
    var tokens=new TokenService("tracker-tests-stable-signing-key-32-characters",db,encoder);
    sessions=tokens;
    var hash=encoder.encode("test-password");
    for (var id : new String[]{"owner","admin","one","two","finance","brand-manager","ho"})
      db.update("INSERT INTO app_users(id,login,password_hash,role,display_name) VALUES(?,?,?,?,?)",
        id,id,hash,(id.equals("admin")||id.equals("owner"))?"ADMIN":id.equals("finance")?"FINANCE":id.equals("brand-manager")?"BRAND_MANAGER":id.equals("ho")?"HO":"ASM",id);
    db.update("INSERT INTO super_admins(user_id) VALUES('owner')");
    owner="Bearer "+tokens.login("owner","test-password").get("accessToken");
    ho="Bearer "+tokens.login("ho","test-password","HO").get("accessToken");
    admin="Bearer "+tokens.login("admin","test-password").get("accessToken");
    asm="Bearer "+tokens.login("one","test-password").get("accessToken");
    other="Bearer "+tokens.login("two","test-password").get("accessToken");
    finance="Bearer "+tokens.login("finance","test-password").get("accessToken");
    brandManager="Bearer "+tokens.login("brand-manager","test-password","BRAND_MANAGER").get("accessToken");
    for (var account : new String[]{"owner","admin","one","brand-manager","ho"})
      Assertions.assertNotNull(tokens.login(account,"test-password","EMPLOYEE").get("accessToken"));
    Assertions.assertThrows(org.springframework.web.server.ResponseStatusException.class, () -> tokens.login("finance","test-password","EMPLOYEE"));
    Assertions.assertThrows(org.springframework.web.server.ResponseStatusException.class, () -> tokens.login("brand-manager","test-password","ASM"));
    var management=new AdminManagementService(db,encoder,org.mockito.Mockito.mock(AuditEvents.class),tokens);
    mvc=MockMvcBuilders.standaloneSetup(new TnvAccountController(management),new FieldTrackerController(new TrackerService(new JdbcTrackerRepository(db)),new PromoterPhotoFiles(".")),
        new AdminManagementController(management))
        .addFilters(new AuthFilter(tokens)).build();
  }

  @Test
  @org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable(named="KIOSK_RESTORE_TEST_JDBC_URL", matches=".+")
  void verifyOnPostgres() throws Exception {
    try (var pg = new PostgresTestDatabase("tracker_test")) {
      var migrations=org.flywaydb.core.Flyway.configure().dataSource(pg.dataSource()).schemas("tracker_test")
          .defaultSchema("tracker_test");
      migrations.target("38").load().migrate();
      var db=new JdbcTemplate(pg.dataSource());
      db.update("""
        INSERT INTO field_ops.activities(tracker,serial_no,asm_name,city,start_date,end_date,status,brand,store_name,display_type,updated_by)
        VALUES('visibility',99,'Historical','Mumbai','2024-01-01','2024-01-03','Completed','Prior','Original','FSU','owner')
        """);
      db.update("INSERT INTO locations(id,name) VALUES('prior-location','Prior store')");
      db.update("INSERT INTO promoters(id,employee_code,name,location_id) VALUES('prior-promoter','PRIOR','Prior promoter','prior-location')");
      db.update("INSERT INTO products(id,sku,name,price) VALUES('prior-product','PRIOR','Prior product',10)");
      db.update("INSERT INTO product_location_stock(product_id,location_id,stock) VALUES('prior-product','prior-location',5)");
      migrations.target("latest").load().migrate();
      Assertions.assertEquals("Prior store", db.queryForObject("SELECT name FROM pick_and_mix.locations WHERE id='prior-location'",String.class));
      Assertions.assertEquals(5, db.queryForObject("SELECT stock FROM pick_and_mix.product_location_stock WHERE product_id='prior-product'",Integer.class));
      db.update("UPDATE pick_and_mix.product_location_stock SET stock=9 WHERE product_id='prior-product'");
      Assertions.assertEquals(9,db.queryForObject("SELECT closing_stock FROM pick_and_mix.kiosk_daily_stock WHERE product_id='prior-product' ORDER BY business_date DESC LIMIT 1",Integer.class));
      Assertions.assertEquals("tracker_test",db.queryForObject("SELECT table_schema FROM information_schema.tables WHERE table_name='app_users'",String.class));
      // A previously configured JDBC URL may name only the identity schema.
      var hikari = new com.zaxxer.hikari.HikariConfig();
      hikari.setJdbcUrl(pg.dataSource().getUrl().replace(",pick_and_mix,operations",""));
      hikari.setUsername(pg.dataSource().getUsername());
      hikari.setPassword(pg.dataSource().getPassword());
      var settings = new java.util.Properties();
      try (var input = new ClassPathResource("application.properties").getInputStream()) {
        settings.load(input);
      }
      hikari.setConnectionInitSql(settings.getProperty("spring.datasource.hikari.connection-init-sql"));
      try (var pool = new com.zaxxer.hikari.HikariDataSource(hikari)) {
        var runtime = new JdbcTemplate(pool);
        Assertions.assertEquals("Prior store",runtime.queryForObject("SELECT name FROM locations WHERE id='prior-location'",String.class));
        Assertions.assertEquals("tracker_test",runtime.queryForObject("SELECT current_schema()",String.class));
      }
      Assertions.assertEquals("Prior",db.queryForObject("SELECT name FROM tnv_trackers.brands",String.class));
      Assertions.assertEquals("Original",db.queryForObject("SELECT name FROM tnv_trackers.stores",String.class));
      Assertions.assertEquals("Historical",db.queryForObject("SELECT user_name FROM tnv_trackers.store_visibility WHERE serial_no=99",String.class));
      prepare(db);
      scopedRecordsOverlapBothYearsAndRejectStaleChanges();
      storePhotosAreProtectedAndRemainOnEdit();
    }
  }

  private MockMultipartFile data(String json) {
    return new MockMultipartFile("activity","activity.json","application/json",json.getBytes());
  }

  @Test void brandManagerCanReadBothTrackersButCannotEditTravelOrAccessOtherModules() throws Exception {
    mvc.perform(get(path+"visibility").param("year","2026").header("Authorization",brandManager))
      .andExpect(status().isOk()).andExpect(jsonPath("$.people.length()").value(4));
    mvc.perform(get(path+"travel").param("year","2026").header("Authorization",brandManager))
      .andExpect(status().isOk()).andExpect(jsonPath("$.people.length()").value(4));
    mvc.perform(multipart(path+"travel").file(data(travel)).header("Authorization",brandManager))
      .andExpect(status().isForbidden());
    mvc.perform(get("/api/v1/promoter/profile").header("Authorization",brandManager))
      .andExpect(status().isForbidden());
  }

  @Test void superAdminCanListAndResetMobileUsers() throws Exception {
    var url="/api/v1/admin/admins/field-users";
    mvc.perform(get(url).header("Authorization",owner))
      .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(4))
      .andExpect(jsonPath("$[*].password_hash").doesNotExist());
    mvc.perform(get(url).header("Authorization",admin)).andExpect(status().isForbidden());
    mvc.perform(patch("/api/v1/admin/admins/brand-manager/mobile-password")
      .header("Authorization",owner).contentType("application/json")
      .content("{\"password\":\"new-mobile-password\"}")).andExpect(status().isNoContent());
    mvc.perform(get(path+"visibility").param("year","2026").header("Authorization",brandManager))
      .andExpect(status().isUnauthorized());
  }

  @Test void photoSchedulesUseIndianMidnightAndClampShortMonths() throws Exception {
    var now = java.time.Instant.parse("2028-02-29T18:29:59Z");
    var daily = new PhotoPolicy("DAILY",null,null,null);
    var weekly = new PhotoPolicy("WEEKLY",1,null,null);
    var monthly = new PhotoPolicy("MONTHLY",null,31,null);
    Assertions.assertEquals("2028-02-29T18:30:00Z",daily.nextExpiry(now).toString());
    Assertions.assertEquals("2028-02-27T18:30:00Z",weekly.cutoff(now).toString());
    Assertions.assertEquals("2028-03-05T18:30:00Z",weekly.nextExpiry(now).toString());
    Assertions.assertEquals("2028-02-28T18:30:00Z",monthly.cutoff(now).toString());
    Assertions.assertEquals("2028-03-30T18:30:00Z",monthly.nextExpiry(now).toString());
    String url=path+"visibility/photo-policy";
    mvc.perform(put(url).header("Authorization",admin).contentType("application/json")
        .content("{\"frequency\":\"WEEKLY\",\"weekday\":8}")).andExpect(status().isBadRequest());
    mvc.perform(put(url).header("Authorization",admin).contentType("application/json")
        .content("{\"frequency\":\"MONTHLY\",\"monthDay\":31}")).andExpect(status().isOk());
    mvc.perform(get(url).header("Authorization",admin)).andExpect(jsonPath("$.frequency").value("MONTHLY"))
        .andExpect(jsonPath("$.monthDay").value(31));
  }

  @Test void fieldRegistration() throws Exception {
    String submit="/api/v1/auth/tnv-account-requests", queue="/api/v1/admin/tnv-account-requests";
    String body="""
        {"name":"Test User","login":"candidate","email":" test@example.com ","role":"ASM","password":"test-password","confirmPassword":"test-password"}
        """;
    mvc.perform(post(submit).contentType("application/json").content(body.replace("test@example.com","bad"))).andExpect(status().isBadRequest());
    mvc.perform(post(submit).contentType("application/json").content(body.replace("\"email\":\" test@example.com \",",""))).andExpect(status().isBadRequest());
    mvc.perform(post(submit).contentType("application/json").content(body.replace("ASM","ADMIN"))).andExpect(status().isBadRequest());
    mvc.perform(post(submit).contentType("application/json").content(body.replaceFirst("test-password","wrong-password"))).andExpect(status().isBadRequest());
    mvc.perform(post(submit).contentType("application/json").content(body)).andExpect(jsonPath("$.status").value("PENDING"));
    mvc.perform(post(submit).contentType("application/json").content(body.replace("candidate","CANDIDATE"))).andExpect(status().isConflict());
    Assertions.assertThrows(org.springframework.web.server.ResponseStatusException.class, () -> sessions.login("candidate","test-password","EMPLOYEE"));
    mvc.perform(get(queue)).andExpect(status().isUnauthorized());
    mvc.perform(get(queue).header("Authorization",ho)).andExpect(status().isForbidden());
    var response=mvc.perform(get(queue).header("Authorization",owner)).andExpect(status().isOk())
        .andExpect(jsonPath("$.autoApprove").value(false)).andExpect(jsonPath("$.requests[0].password_hash").doesNotExist())
        .andExpect(jsonPath("$.requests[0].email").value("test@example.com"))
        .andReturn().getResponse().getContentAsString();
    String id=new com.fasterxml.jackson.databind.ObjectMapper().readTree(response).at("/requests/0/id").asText();
    String action=queue+"/"+id+"/approve";
    mvc.perform(post(action).header("Authorization",admin)).andExpect(status().isForbidden());
    mvc.perform(post(action).header("Authorization",owner)).andExpect(status().isOk());
    mvc.perform(post(action).header("Authorization",owner)).andExpect(status().isConflict());
    Assertions.assertNotNull(sessions.login("candidate","test-password","EMPLOYEE").get("accessToken"));
    String retry=body.replace("candidate","retry");
    mvc.perform(post(submit).contentType("application/json").content(retry)).andExpect(jsonPath("$.status").value("PENDING"));
    String json=mvc.perform(get(queue).header("Authorization",owner)).andReturn().getResponse().getContentAsString();
    String pending=new com.fasterxml.jackson.databind.ObjectMapper().readTree(json).at("/requests/0/id").asText();
    mvc.perform(post(queue+"/"+pending+"/reject").header("Authorization",owner)).andExpect(status().isOk());
    Assertions.assertThrows(org.springframework.web.server.ResponseStatusException.class, () -> sessions.login("retry","test-password","EMPLOYEE"));
    mvc.perform(post(submit).contentType("application/json").content(retry)).andExpect(jsonPath("$.status").value("PENDING"));
    mvc.perform(put(queue+"/policy").header("Authorization",admin).contentType("application/json")
        .content("{\"autoApprove\":true}")).andExpect(status().isForbidden());
    mvc.perform(put(queue+"/policy").header("Authorization",owner).contentType("application/json")
        .content("{\"autoApprove\":true}")).andExpect(status().isOk());
    Assertions.assertThrows(org.springframework.web.server.ResponseStatusException.class, () -> sessions.login("retry","test-password","EMPLOYEE"));
    for (String role : new String[]{"HO","BRAND_MANAGER"}) {
      mvc.perform(post(submit).contentType("application/json").content(body.replace("candidate","new"+role).replace("ASM",role)))
          .andExpect(jsonPath("$.status").value("APPROVED"));
      Assertions.assertNotNull(sessions.login("new"+role,"test-password",role).get("accessToken"));
    }
  }

  @Test void mobileRetriesApplyOncePerAccount() throws Exception {
    String url=path+"travel?mobile=true&operationId="+UUID.randomUUID();
    for (String token : new String[]{asm,asm,ho,ho}) {
      mvc.perform(multipart(url).file(data(travel)).header("Authorization",token))
          .andExpect(status().isOk()).andExpect(jsonPath("$.serial").value(token.equals(asm) ? 1 : 2));
    }
    String update=path+"travel?mobile=true&operationId="+UUID.randomUUID();
    String edit=travel.replace("{","{\"serial\":1,\"revision\":1,");
    for (int i=0;i<2;i++) mvc.perform(multipart(update).file(data(edit)).header("Authorization",asm)).andExpect(status().isOk());
    String remove=path+"travel/1?revision=2&mobile=true&operationId="+UUID.randomUUID();
    for (int i=0;i<2;i++) mvc.perform(delete(remove).header("Authorization",asm)).andExpect(status().isNoContent());
    mvc.perform(get(path+"travel?mobile=true&year=2026").header("Authorization",asm))
        .andExpect(jsonPath("$.rows.length()").value(0));
  }

  @Test void mobileFieldAccountsPlanOnlyForThemselves() throws Exception {
    String url=path+"travel?mobile=true";
    for (var token : new String[]{brandManager,ho,asm}) {
      mvc.perform(multipart(url).file(data(travel.replace("{","{\"asmId\":\"two\","))).header("Authorization",token))
          .andExpect(status().isOk());
    }
    for (var token : new String[]{brandManager,ho,asm}) {
      mvc.perform(get(url).param("year","2026").header("Authorization",token))
          .andExpect(status().isOk()).andExpect(jsonPath("$.rows.length()").value(1))
          .andExpect(jsonPath("$.people.length()").value(1))
          .andExpect(jsonPath("$.rows[0].canEdit").value(true));
    }
    String edit=travel.replace("{","{\"serial\":1,\"revision\":1,");
    mvc.perform(multipart(url).file(data(edit)).header("Authorization",ho)).andExpect(status().isConflict());
    mvc.perform(delete(path+"travel/1?mobile=true&revision=1").header("Authorization",ho)).andExpect(status().isConflict());
    mvc.perform(multipart(url).file(data(edit)).header("Authorization",brandManager)).andExpect(status().isOk());
    String hoEdit=travel.replace("{","{\"serial\":2,\"revision\":1,\"userId\":\"ho\",").replace("Planned","Completed");
    mvc.perform(multipart(path+"travel").file(data(hoEdit)).header("Authorization",admin)).andExpect(status().isOk());
    mvc.perform(get(path+"travel?year=2026").header("Authorization",admin))
        .andExpect(status().isOk()).andExpect(jsonPath("$.rows[1].asmId").value("ho"))
        .andExpect(jsonPath("$.rows[1].userId").value("ho")).andExpect(jsonPath("$.rows[1].userName").value("ho"))
        .andExpect(jsonPath("$.rows[1].status").value("Completed"));
  }

  @Test void scopedRecordsOverlapBothYearsAndRejectStaleChanges() throws Exception {
    String url=path+"travel";
    mvc.perform(multipart(url).file(data(travel.replace("{","{\"zone\":\"REST OF WEST07\","))).header("Authorization",asm))
      .andExpect(status().isOk()).andExpect(jsonPath("$.serial").value(1));
    mvc.perform(get(path+"travel").param("year","2026").header("Authorization",ho)).andExpect(status().isOk()).andExpect(jsonPath("$.rows[0].asmName").value("one"));
    mvc.perform(get("/api/v1/admin/finance/dashboard").header("Authorization",ho)).andExpect(status().isForbidden());
    for (String year : new String[]{"2026","2027"})
      mvc.perform(get(url).param("year",year).header("Authorization",admin))
        .andExpect(status().isOk()).andExpect(jsonPath("$.rows[0].asmName").value("one"))
        .andExpect(jsonPath("$.rows[0].serial").value(1))
        .andExpect(jsonPath("$.rows[0].city").value("Pune"))
        .andExpect(jsonPath("$.rows[0].zone").value("REST OF WEST07"));
    mvc.perform(get(url).param("year","2026").header("Authorization",other))
      .andExpect(status().isOk()).andExpect(jsonPath("$.rows[0].asmName").value("one"))
      .andExpect(jsonPath("$.rows[0].canEdit").value(false))
      .andExpect(jsonPath("$.rows[0].canDelete").value(false))
      .andExpect(jsonPath("$.people.length()").value(4));
    mvc.perform(get(url).param("year","2026").header("Authorization",finance)).andExpect(status().isForbidden());
    mvc.perform(get("/api/v1/admin/finance/dashboard").header("Authorization",asm)).andExpect(status().isForbidden());
    String edit=travel.replace("{","{\"serial\":1,\"revision\":1,").replace("Planned","Completed");
    mvc.perform(multipart(url).file(data(edit)).header("Authorization",other)).andExpect(status().isConflict());
    mvc.perform(multipart(url).file(data(edit)).header("Authorization",asm)).andExpect(status().isOk());
    mvc.perform(multipart(url).file(data(edit)).header("Authorization",asm)).andExpect(status().isConflict());
    mvc.perform(multipart(url).file(data(travel.replace("2027","2025"))).header("Authorization",asm)).andExpect(status().isBadRequest());
    mvc.perform(delete(url+"/1?revision=2").header("Authorization",admin)).andExpect(status().isForbidden());
    mvc.perform(delete(url+"/1?revision=2").header("Authorization",other)).andExpect(status().isConflict());
    mvc.perform(delete(url+"/1?revision=1").header("Authorization",owner)).andExpect(status().isConflict());
    mvc.perform(get(url).param("year","2026").header("Authorization",asm))
      .andExpect(jsonPath("$.rows[0].canEdit").value(true))
      .andExpect(jsonPath("$.rows[0].canDelete").value(true));
    mvc.perform(delete(url+"/1?revision=2").header("Authorization",asm)).andExpect(status().isNoContent());
    mvc.perform(get(url).param("year","2027").header("Authorization",owner)).andExpect(jsonPath("$.rows").isEmpty());
    mvc.perform(multipart(url).file(data(travel)).header("Authorization",asm)).andExpect(jsonPath("$.serial").value(2));
  }

  @Test void mobileDisplaysAndImagesArePersonal() throws Exception {
    String url=path+"visibility";
    mvc.perform(post(url+"/masters").contentType("application/json")
        .content("{\"type\":\"brand\",\"name\":\"Barilla\"}").header("Authorization",admin))
        .andExpect(status().isOk());
    String row="""
        {"city":"Mumbai","start":"2026-01-01","end":"2026-01-31","brand":"Barilla",
         "store":"Food Square","displayType":"FSU","status":"Planned","createOutlet":true}
        """;
    var image=new ByteArrayOutputStream();
    ImageIO.write(new BufferedImage(10,10,BufferedImage.TYPE_INT_RGB),"png",image);
    for (var token : new String[]{brandManager,ho,asm}) {
      mvc.perform(multipart(url+"?mobile=true").file(data(row)).file("photo",image.toByteArray())
          .header("Authorization",token)).andExpect(status().isOk());
    }
    mvc.perform(get(url+"?mobile=true&year=2026").header("Authorization",ho))
        .andExpect(status().isOk()).andExpect(jsonPath("$.rows.length()").value(1))
        .andExpect(jsonPath("$.rows[0].asmId").value("ho"));
    mvc.perform(get(url+"/1/photo?mobile=true").header("Authorization",ho)).andExpect(status().isNotFound());
    mvc.perform(get(url+"/1/photo?mobile=true").header("Authorization",brandManager)).andExpect(status().isOk());
    mvc.perform(get(url+"/1/photo").header("Authorization",ho)).andExpect(status().isOk());
    String bmEdit=row.replace("{","{\"serial\":1,\"revision\":1,\"asmId\":\"brand-manager\",")
        .replace("Planned","Live");
    mvc.perform(multipart(url).file(data(bmEdit)).header("Authorization",admin)).andExpect(status().isOk());
  }

  @Test void storePhotosAreProtectedAndRemainOnEdit() throws Exception {
    String url=path+"visibility";
    String row="""
        {"asmId":"one","city":"Delhi, Delhi","start":"2026-01-02","end":"2026-01-11","brand":"Barilla",
        "store":"Food Square","displayType":"FSU","status":"Live"}
        """;
    var image=new ByteArrayOutputStream();
    String brand="{\"type\":\"brand\",\"name\":\"Barilla\"}";
    String store="{\"type\":\"store\",\"name\":\"Food Square\",\"city\":\"Delhi, Delhi\"}";
    mvc.perform(post(url+"/masters").contentType("application/json").content(brand).header("Authorization",asm)).andExpect(status().isForbidden());
    for (String entry : new String[]{brand,store,store.replace("Delhi, Delhi","Baga, Goa")})
      mvc.perform(post(url+"/masters").contentType("application/json").content(entry).header("Authorization",admin)).andExpect(status().isOk());
    mvc.perform(post(url+"/masters").contentType("application/json").content(brand.replace("Barilla","barilla")).header("Authorization",admin)).andExpect(status().isConflict());
    mvc.perform(delete(url+"/masters").contentType("application/json").content(store).header("Authorization",admin)).andExpect(status().isForbidden());
    mvc.perform(delete(url+"/masters").contentType("application/json").content(store.replace("Delhi, Delhi","Baga, Goa")).header("Authorization",owner)).andExpect(status().isOk());
    mvc.perform(multipart(url).file(data(row.replace("Delhi, Delhi","Baga, Goa"))).header("Authorization",asm)).andExpect(status().isBadRequest());
    ImageIO.write(new BufferedImage(10,10,BufferedImage.TYPE_INT_RGB),"png",image);
    mvc.perform(multipart(url).file(data(row)).header("Authorization",admin)).andExpect(status().isBadRequest());
    mvc.perform(multipart(url).file(data(row)).file("photo",new byte[]{1,2}).header("Authorization",admin))
      .andExpect(status().isBadRequest());
    mvc.perform(multipart(url).file(data(row.replace("{","{\"zone\":\"NORTH04\",\"channel\":\"MT\",\"location\":\"South Extension\",\"allocatedBy\":\"Allocator\","))).file("photo",image.toByteArray()).header("Authorization",admin))
      .andExpect(status().isOk()).andExpect(jsonPath("$.serial").value(1));
    mvc.perform(multipart(url).file(data(row.replace("{","{\"serial\":1,\"revision\":1,"))).header("Authorization",asm))
      .andExpect(status().isOk());
    mvc.perform(get(url).param("year","2026").header("Authorization",admin))
      .andExpect(status().isOk()).andExpect(jsonPath("$.rows[0].location").value("South Extension"))
      .andExpect(jsonPath("$.rows[0].zone").value("NORTH04"))
      .andExpect(jsonPath("$.rows[0].channel").value("MT"))
      .andExpect(jsonPath("$.rows[0].allocatedBy").value("Allocator"));
    mvc.perform(get(url+"/1/photo").header("Authorization",other)).andExpect(status().isNotFound());
    mvc.perform(get(url+"/1/photo").header("Authorization",asm)).andExpect(status().isOk()).andExpect(content().contentType("image/jpeg"));
    mvc.perform(delete(url+"/masters").contentType("application/json").content(brand).header("Authorization",owner)).andExpect(status().isConflict());
    mvc.perform(multipart(url).file(data(row)).file("photo",image.toByteArray()).header("Authorization",admin)).andExpect(status().isOk());
    mvc.perform(delete(url+"/2?revision=1").header("Authorization",owner)).andExpect(status().isNoContent());
    mvc.perform(get(url+"/2/photo").header("Authorization",owner)).andExpect(status().isNotFound());
    mvc.perform(multipart(url).file(data(row.replace("{","{\"serial\":1,\"revision\":2,\"removePhoto\":true,"))).header("Authorization",asm))
      .andExpect(status().isBadRequest());
    mvc.perform(multipart(url).file(data(row.replace("{","{\"serial\":1,\"revision\":2,"))).file(displayPhoto()).file(displayPhoto())
        .header("Authorization",asm)).andExpect(status().isOk());
    mvc.perform(get(url+"/1/photos").header("Authorization",asm)).andExpect(jsonPath("$.length()").value(3))
        .andExpect(jsonPath("$[0].current").value(true)).andExpect(jsonPath("$[2].current").value(false));
    mvc.perform(put(url+"/photo-policy").contentType("application/json").content("{\"days\":7}").header("Authorization",asm))
        .andExpect(status().isForbidden());
    database.update("UPDATE tnv_trackers.store_photo_history SET uploaded_at=? WHERE display_serial=1",
        java.sql.Timestamp.from(java.time.Instant.now().minus(8,java.time.temporal.ChronoUnit.DAYS)));
    mvc.perform(put(url+"/photo-policy").contentType("application/json").content("{\"days\":7}").header("Authorization",admin))
        .andExpect(status().isOk()).andExpect(jsonPath("$.days").value(7));
    mvc.perform(get(url+"/1/photo").header("Authorization",asm)).andExpect(status().isNotFound());
    var list=mvc.perform(get(url+"/1/photos").header("Authorization",asm)).andExpect(jsonPath("$[0].current").value(false))
        .andReturn().getResponse().getContentAsString();
    var imageId=new com.fasterxml.jackson.databind.ObjectMapper().readTree(list).get(0).get("id").asText();
    mvc.perform(get(url+"/1/photo").param("id",imageId).header("Authorization",asm)).andExpect(status().isOk());
    mvc.perform(get(url+"/1/photo").param("id",imageId).header("Authorization",other)).andExpect(status().isNotFound());
    mvc.perform(delete(url+"/1?revision=3").header("Authorization",other)).andExpect(status().isConflict());
    mvc.perform(delete(url+"/1?revision=2").header("Authorization",asm)).andExpect(status().isConflict());
    mvc.perform(delete(url+"/1?revision=3").header("Authorization",asm)).andExpect(status().isNoContent());
    mvc.perform(get(url).param("year","2026").header("Authorization",asm)).andExpect(jsonPath("$.rows").isEmpty());
  }

  private MockMultipartFile displayPhoto() throws Exception {
    var out=new ByteArrayOutputStream();
    ImageIO.write(new BufferedImage(10,10,BufferedImage.TYPE_INT_RGB),"png",out);
    return new MockMultipartFile("photo",out.toByteArray());
  }

  @Test void typedOutletIsRegisteredAndReusedWithoutCaseDuplicates() throws Exception {
    String url=path+"visibility";
    mvc.perform(post(url+"/masters").contentType("application/json").content("{\"type\":\"brand\",\"name\":\"Barilla\"}")
      .header("Authorization",admin)).andExpect(status().isOk());
    mvc.perform(get(url+"/masters").header("Authorization",admin))
      .andExpect(status().isOk()).andExpect(jsonPath("$.brands[0]").value("Barilla"));
    String row="""
        {"asmId":"one","city":"New Township, Maharashtra","zone":"WEST01","zoneLinkedCity":true,"start":"2026-12-01","end":"2027-01-31",
        "brand":"Barilla","store":"New Outlet","displayType":"FSU","status":"Planned","createOutlet":true}
        """;
    mvc.perform(multipart(url).file(displayPhoto()).file(data(row)).header("Authorization",asm)).andExpect(status().isOk());
    mvc.perform(multipart(url).file(displayPhoto()).file(data(row.replace("New Outlet","new outlet"))).header("Authorization",asm)).andExpect(status().isOk());
    mvc.perform(get(url).param("year","2027").header("Authorization",admin)).andExpect(status().isOk())
      .andExpect(jsonPath("$.masters.stores.length()").value(1))
      .andExpect(jsonPath("$.rows[0].city").value("New Township, Maharashtra"))
      .andExpect(jsonPath("$.rows[0].zone").value("WEST01"))
      .andExpect(jsonPath("$.rows[0].store").value("New Outlet"))
      .andExpect(jsonPath("$.rows[1].store").value("New Outlet"));
    String linked = row.replace("New Township, Maharashtra", "Mumbai");
    mvc.perform(multipart(url).file(displayPhoto()).file(data(linked)).header("Authorization",asm)).andExpect(status().isOk());
    mvc.perform(multipart(url).file(displayPhoto()).file(data(linked.replace("WEST01", "NORTH04"))).header("Authorization",asm))
      .andExpect(status().isBadRequest());
    mvc.perform(get(url).param("year","2027").header("Authorization",admin)).andExpect(status().isOk())
      .andExpect(jsonPath("$.rows[2].city").value("Mumbai, Maharashtra"));
  }

  @Test void superAdminCanRenameBrandAndKeepExistingDisplaysLinked() throws Exception {
    String url=path+"visibility";
    mvc.perform(post(url+"/masters").contentType("application/json")
      .content("{\"type\":\"brand\",\"name\":\"Old Brand\"}").header("Authorization",admin))
      .andExpect(status().isOk());
    mvc.perform(post(url+"/masters").contentType("application/json")
      .content("{\"type\":\"store\",\"name\":\"Rename Test Store\",\"city\":\"Delhi, Delhi\"}").header("Authorization",admin))
      .andExpect(status().isOk());
    String row="""
        {"asmId":"one","city":"Delhi, Delhi","start":"2026-12-01","end":"2026-12-02","brand":"Old Brand",
        "store":"Rename Test Store","displayType":"FSU","status":"Planned"}
        """;
    mvc.perform(multipart(url).file(displayPhoto()).file(data(row)).header("Authorization",admin)).andExpect(status().isOk());
    mvc.perform(post(url+"/masters").contentType("application/json")
      .content("{\"type\":\"brand\",\"name\":\"Existing Brand\"}").header("Authorization",admin))
      .andExpect(status().isOk());
    String rename="{\"type\":\"brand\",\"previousName\":\"Old Brand\",\"name\":\"New Brand\"}";
    mvc.perform(put(url+"/masters").contentType("application/json").content(rename).header("Authorization",admin))
      .andExpect(status().isForbidden());
    mvc.perform(put(url+"/masters").contentType("application/json")
      .content(rename.replace("New Brand","Existing Brand")).header("Authorization",owner))
      .andExpect(status().isConflict());
    mvc.perform(put(url+"/masters").contentType("application/json").content(rename).header("Authorization",owner))
      .andExpect(status().isOk()).andExpect(jsonPath("$.brands[1]").value("New Brand"));
    mvc.perform(get(url).param("year","2026").header("Authorization",owner))
      .andExpect(status().isOk()).andExpect(jsonPath("$.rows[0].brand").value("New Brand"));
  }
}
