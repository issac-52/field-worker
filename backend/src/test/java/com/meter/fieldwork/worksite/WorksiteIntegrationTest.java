package com.meter.fieldwork.worksite;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.meter.fieldwork.PostgresIntegrationTest;
import com.meter.fieldwork.auth.SessionUser;
import com.meter.fieldwork.user.repository.UserRepository;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

@AutoConfigureMockMvc
class WorksiteIntegrationTest extends PostgresIntegrationTest {
  @Autowired MockMvc mvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired UserRepository users;
  SessionUser actor;
  long site;
  String number;

  @Test
  void closedSurveyUsesOverviewAndFiltersClustersAndMarkersBeforePagination() throws Exception {
    String bounds = "?south=37.41&north=37.43&west=127.41&east=127.43&zoom=16";
    String markers = "/api/map-sites" + bounds + "&closedSurvey=true";
    String clusters = "/api/map-clusters" + bounds + "&closedSurvey=true";
    jdbc.update(
        "update worksites set latitude=37.42,longitude=127.42,special_condition='HOPE' where id=?",
        site);
    jdbc.update(
        """
        insert into worksites(consumer_number,source_cells,source_sheet,source_row,import_job_id,latitude,longitude)
        select ?,'{}','Test',3,import_job_id,37.42,127.42 from worksites where id=?
        """,
        UUID.randomUUID().toString(),
        site);
    mvc.perform(get(markers).with(user(actor)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.items.length()").value(1))
        .andExpect(jsonPath("$.data.items[0].closedSurveyStatus").value("PENDING"));
    jdbc.update(
        """
        insert into photos(site_id,slot,object_key,content_type,size_bytes,uploaded_by)
        values(?,'OVERVIEW',?,'image/jpeg',1,?)
        """,
        site,
        UUID.randomUUID().toString(),
        actor.id());
    mvc.perform(get(markers).with(user(actor)))
        .andExpect(jsonPath("$.data.items[0].closedSurveyStatus").value("FIRST_VISIT"));
    String endpoint = "/api/sites/" + site + "/closed-survey";
    mvc.perform(
            put(endpoint)
                .with(user(actor))
                .contentType("application/json")
                .content("{\"checked\":true}"))
        .andExpect(status().isForbidden());
    mvc.perform(
            put(endpoint)
                .with(user(actor))
                .with(csrf())
                .contentType("application/json")
                .content("{\"checked\":true}"))
        .andExpect(status().isOk());
    mvc.perform(get(markers).with(user(actor)))
        .andExpect(jsonPath("$.data.items[0].closedSurveyStatus").value("DONE"));
    mvc.perform(get("/api/sites/" + site).with(user(actor)))
        .andExpect(jsonPath("$.data.closedSurveyChecked").value(true));
    mvc.perform(
            put(endpoint)
                .with(user(actor))
                .with(csrf())
                .contentType("application/json")
                .content("{\"checked\":false}"))
        .andExpect(status().isOk());
    mvc.perform(get(markers).with(user(actor)))
        .andExpect(jsonPath("$.data.items[0].closedSurveyStatus").value("FIRST_VISIT"));
    mvc.perform(get(clusters).with(user(actor))).andExpect(jsonPath("$.data.total").value(1));
    jdbc.update(
        """
        insert into inspections(site_id,phase,inspection_date,reading,worker_id,fee)
        values(?,'START','2026-12-13',1,?,0)
        """,
        site,
        actor.id());
    jdbc.update(
        """
        insert into photos(site_id,slot,object_key,content_type,size_bytes,uploaded_by)
        values(?,'START_CLOSEUP',?,'image/jpeg',1,?)
        """,
        site,
        UUID.randomUUID().toString(),
        actor.id());
    mvc.perform(get(markers).with(user(actor))).andExpect(jsonPath("$.data.items").isEmpty());
    mvc.perform(get(clusters).with(user(actor))).andExpect(jsonPath("$.data.total").value(0));
    mvc.perform(get("/api/map-sites" + bounds).with(user(actor)))
        .andExpect(jsonPath("$.data.items.length()").value(2));
  }

  @Test
  void fieldRevisitUploadAndCheckRemainIndependentOfCompletedStartInspection() throws Exception {
    long adminId =
        jdbc.queryForObject(
            "insert into users(login_id,nickname,password,role,must_change_password)"
                + " values(?,'Test admin','unused','ADMIN',false) returning id",
            Long.class,
            UUID.randomUUID().toString());
    var admin = new SessionUser(users.findById(adminId).orElseThrow());
    String consumer = "0" + String.format("%011d", site);
    jdbc.update(
        "update worksites set consumer_number=?,latitude=38.12,longitude=128.14,"
            + "map_grade_three=true where id=?",
        consumer,
        site);
    jdbc.update(
        """
        insert into inspections(site_id,phase,inspection_date,reading,worker_id,fee)
        values(?,'START','2026-01-01',1,?,0)
        """,
        site,
        actor.id());
    for (String slot : java.util.List.of("OVERVIEW", "START_CLOSEUP")) {
      jdbc.update(
          """
          insert into photos(site_id,slot,object_key,content_type,size_bytes,uploaded_by)
          values(?,?,?,'image/jpeg',1,?)
          """,
          site,
          slot,
          UUID.randomUUID().toString(),
          actor.id());
    }
    jdbc.update(
        """
        insert into worksites(consumer_number,address,source_cells,source_sheet,source_row,
          import_job_id,latitude,longitude)
        select '000000000000','Fictional road','{}','Test',1,import_job_id,38.12,128.14
        from worksites where id=?
        """,
        site);

    String upload = "/api/admin/field-revisits";
    String detail = "/api/sites/" + site;
    String check = detail + "/field-revisit-check";
    String bounds = "?south=38.1&north=38.15&west=128.1&east=128.15&revisitOnly=true";
    jdbc.update(
        """
        insert into field_revisits(site_id,reason)
        select id,'Old entry' from worksites where consumer_number='000000000000'
        """);
    var file = revisitFile(consumer, "근경 다시 찍기 · 계량기번호 대조");
    mvc.perform(multipart(upload).file(file).with(user(actor)).with(csrf()))
        .andExpect(status().isForbidden());
    mvc.perform(multipart(upload).file(file).with(user(admin))).andExpect(status().isForbidden());
    mvc.perform(multipart(upload).file(file).with(user(admin)).with(csrf()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.requested").value(2))
        .andExpect(jsonPath("$.data.graySkipped").value(1))
        .andExpect(jsonPath("$.data.matched").value(1))
        .andExpect(jsonPath("$.data.removed").value(1))
        .andExpect(jsonPath("$.data.missingRows[0]").value(4))
        .andExpect(jsonPath("$.data.withoutCoordinates").value(0));
    mvc.perform(get(detail).with(user(actor)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.fieldRevisit.reason").value("근경 다시 찍기 · 계량기번호 대조"))
        .andExpect(jsonPath("$.data.fieldRevisit.checked").value(false));
    mvc.perform(get("/api/map-sites" + bounds + "&zoom=16").with(user(actor)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.items.length()").value(1))
        .andExpect(jsonPath("$.data.items[0].status").value("IN_PROGRESS"))
        .andExpect(jsonPath("$.data.items[0].revisitStatus").value("PENDING"))
        .andExpect(jsonPath("$.data.items[0].reason").doesNotExist());
    mvc.perform(get("/api/map-clusters" + bounds + "&zoom=10").with(user(actor)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.total").value(1));

    mvc.perform(
            put(check)
                .with(user(actor))
                .contentType("application/json")
                .content("{\"checked\":true}"))
        .andExpect(status().isForbidden());
    mvc.perform(
            put(check).with(user(actor)).with(csrf()).contentType("application/json").content("{}"))
        .andExpect(status().isBadRequest());
    mvc.perform(
            put(check)
                .with(user(actor))
                .with(csrf())
                .contentType("application/json")
                .content("{\"checked\":true}"))
        .andExpect(status().isOk());
    mvc.perform(
            multipart(upload).file(revisitFile(consumer, "봉인 확인")).with(user(admin)).with(csrf()))
        .andExpect(status().isOk());
    mvc.perform(get(detail).with(user(actor)))
        .andExpect(jsonPath("$.data.fieldRevisit.reason").value("봉인 확인"))
        .andExpect(jsonPath("$.data.fieldRevisit.checked").value(true));
    mvc.perform(get("/api/map-sites" + bounds + "&zoom=16").with(user(actor)))
        .andExpect(jsonPath("$.data.items[0].revisitStatus").value("CHECKED"));
    mvc.perform(
            put(check)
                .with(user(actor))
                .with(csrf())
                .contentType("application/json")
                .content("{\"checked\":false}"))
        .andExpect(status().isOk());
    mvc.perform(get(detail).with(user(actor)))
        .andExpect(jsonPath("$.data.fieldRevisit.checked").value(false))
        .andExpect(jsonPath("$.data.inspections.START.reading").value(1))
        .andExpect(jsonPath("$.data.gradeThreeChecked").value(false));
    mvc.perform(
            multipart(upload)
                .file(revisitFile("000000000098", "근경 확인"))
                .with(user(admin))
                .with(csrf()))
        .andExpect(status().isBadRequest());
    mvc.perform(get(detail).with(user(actor)))
        .andExpect(jsonPath("$.data.fieldRevisit.reason").value("봉인 확인"));
    mvc.perform(multipart(upload).file(revisitFile(null, null)).with(user(admin)).with(csrf()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.requested").value(0))
        .andExpect(jsonPath("$.data.removed").value(1));
    mvc.perform(get(detail).with(user(actor)))
        .andExpect(jsonPath("$.data.fieldRevisit").doesNotExist())
        .andExpect(jsonPath("$.data.inspections.START.reading").value(1));
  }

  private org.springframework.mock.web.MockMultipartFile revisitFile(String consumer, String reason)
      throws Exception {
    try (var book = new org.apache.poi.xssf.usermodel.XSSFWorkbook();
        var out = new java.io.ByteArrayOutputStream()) {
      var gray = book.createCellStyle();
      gray.setFillForegroundColor(
          new org.apache.poi.xssf.usermodel.XSSFColor(
              new byte[] {(byte) 217, (byte) 217, (byte) 217}));
      gray.setFillPattern(org.apache.poi.ss.usermodel.FillPatternType.SOLID_FOREGROUND);
      var sheet = book.createSheet("전체");
      String[][] rows = {
        {"종류", "사유", "수용가번호"},
        {"현장재방문", reason, consumer},
        {"현장재방문", "", "000000000000"},
        {"현장재방문", "근경 확인", "000000000099"},
        {"호폐", "가상 사유", "000000000000"}
      };
      for (int i = 0; i < rows.length; i++) {
        if (consumer == null && (i == 1 || i == 3)) continue;
        var row = sheet.createRow(i);
        for (int j = 0; j < rows[i].length; j++) {
          var cell = row.createCell(7 + j);
          cell.setCellValue(rows[i][j]);
          if (i == 2) cell.setCellStyle(gray);
        }
      }
      book.createSheet("블록별").createRow(1).createCell(7).setCellValue("현장재방문");
      book.write(out);
      return new org.springframework.mock.web.MockMultipartFile(
          "file",
          "test.xlsx",
          "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
          out.toByteArray());
    }
  }

  @Test
  void workerCanCheckAndUncheckAGradeThreeSiteWithoutRecordingAnInspection() throws Exception {
    String endpoint = "/api/sites/" + site + "/map-grade-three-check";
    String checked = "{\"checked\":true}";
    mvc.perform(
            put(endpoint)
                .with(user(actor))
                .with(csrf())
                .contentType("application/json")
                .content(checked))
        .andExpect(status().isConflict());
    jdbc.update(
        "update worksites set map_grade_three=true,latitude=37.12,longitude=129.14 where id=?",
        site);
    mvc.perform(put(endpoint).with(user(actor)).contentType("application/json").content(checked))
        .andExpect(status().isForbidden());
    mvc.perform(
            put(endpoint)
                .with(user(actor))
                .with(csrf())
                .contentType("application/json")
                .content("{}"))
        .andExpect(status().isBadRequest());
    mvc.perform(
            put(endpoint)
                .with(user(actor))
                .with(csrf())
                .contentType("application/json")
                .content(checked))
        .andExpect(status().isOk());
    mvc.perform(get("/api/sites/" + site).with(user(actor)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.gradeThree").value(true))
        .andExpect(jsonPath("$.data.gradeThreeChecked").value(true))
        .andExpect(jsonPath("$.data.inspections").isEmpty());
    mvc.perform(
            get("/api/map-sites")
                .with(user(actor))
                .param("south", "37.11")
                .param("north", "37.13")
                .param("west", "129.13")
                .param("east", "129.15")
                .param("zoom", "16"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.items[0].gradeThreeChecked").value(true));
    mvc.perform(
            put(endpoint)
                .with(user(actor))
                .with(csrf())
                .contentType("application/json")
                .content("{\"checked\":false}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.checked").value(false));
    mvc.perform(get("/api/sites/" + site).with(user(actor)))
        .andExpect(jsonPath("$.data.gradeThreeChecked").value(false));
  }

  @Test
  void mapGradeUploadIsAdminOnlyAndReplacesOnlyGradeThreeMarkers() throws Exception {
    long adminId =
        jdbc.queryForObject(
            """
            insert into users(login_id,nickname,password,role,must_change_password)
            values(?,'Fictional map administrator','unused','ADMIN',false) returning id
            """,
            Long.class,
            UUID.randomUUID().toString());
    var admin = new SessionUser(users.findById(adminId).orElseThrow());
    String consumer = "9" + String.format("%011d", site);
    jdbc.update(
        "update worksites set"
            + " latitude=36.82,longitude=129.74,consumer_number=?,special_condition='HOPE' where"
            + " id=?",
        consumer,
        site);
    String endpoint = "/api/admin/map-grade-three";
    var file = mapRankFile(consumer);
    mvc.perform(multipart(endpoint).file(file).with(user(actor)).with(csrf()))
        .andExpect(status().isForbidden());
    mvc.perform(multipart(endpoint).file(file).with(user(admin))).andExpect(status().isForbidden());
    mvc.perform(multipart(endpoint).file(file).with(user(admin)).with(csrf()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.requested").value(2))
        .andExpect(jsonPath("$.data.matched").value(1))
        .andExpect(jsonPath("$.data.unmatched").value(1))
        .andExpect(jsonPath("$.data.withCoordinates").value(1));
    mvc.perform(
            get("/api/map-sites")
                .with(user(actor))
                .param("south", "36.81")
                .param("north", "36.83")
                .param("west", "129.73")
                .param("east", "129.75")
                .param("zoom", "16"))
        .andExpect(status().isOk())
        .andExpect(
            jsonPath("$.data.items[?(@.id == " + site + ")].gradeThree")
                .value(org.hamcrest.Matchers.contains(true)))
        .andExpect(
            jsonPath("$.data.items[?(@.id == " + site + ")].conditionCode")
                .value(org.hamcrest.Matchers.contains("HOPE")));
    mvc.perform(
            multipart(endpoint).file(mapRankFile("888888888888")).with(user(admin)).with(csrf()))
        .andExpect(status().isBadRequest());
    assertThat(
            jdbc.queryForObject(
                "select map_grade_three from worksites where id=?", Boolean.class, site))
        .isTrue();
    jdbc.update("update worksites set consumer_number='888888888888' where id=?", site);
    long old =
        jdbc.queryForObject(
            """
            insert into worksites(consumer_number,address,source_cells,source_sheet,source_row,import_job_id,map_grade_three)
            select '777777777777',address,'{}','Test',1,import_job_id,true from worksites where id=?
            returning id
            """,
            Long.class,
            site);
    mvc.perform(
            multipart(endpoint).file(mapRankFile("888888888888")).with(user(admin)).with(csrf()))
        .andExpect(status().isOk());
    assertThat(
            jdbc.queryForObject(
                "select map_grade_three from worksites where id=?", Boolean.class, old))
        .isFalse();
  }

  private org.springframework.mock.web.MockMultipartFile mapRankFile(String consumer)
      throws Exception {
    try (var book = new org.apache.poi.xssf.usermodel.XSSFWorkbook();
        var out = new java.io.ByteArrayOutputStream()) {
      var sheet = book.createSheet("전체 순위");
      var header = sheet.createRow(3);
      header.createCell(3).setCellValue("등급");
      header.createCell(9).setCellValue("수용가번호");
      String[][] data = {
        {"③ 30 이상", consumer},
        {"③ 30 이상", consumer},
        {"② 거의 무조건", "000000000001"},
        {"③ 30 이상", "000000000002"}
      };
      for (int i = 0; i < data.length; i++) {
        var row = sheet.createRow(i + 4);
        row.createCell(3).setCellValue(data[i][0]);
        row.createCell(9).setCellValue(data[i][1]);
      }
      book.createSheet("블록별 요약");
      book.write(out);
      return new org.springframework.mock.web.MockMultipartFile(
          "file",
          "test.xlsx",
          "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
          out.toByteArray());
    }
  }

  @Test
  void fieldExceptionsHaveExclusiveDashboardCountsAndListFilters() throws Exception {
    jdbc.update("update worksites set middle_block=? where id=?", number, site);
    jdbc.update(
        """
        insert into worksites(consumer_number,middle_block,address,source_cells,source_sheet,source_row,import_job_id,special_condition)
        select consumer_number || '-' || code,middle_block,address,'{}','Test',1,import_job_id,code
        from worksites cross join unnest(array['HOPE','HOPE_REVISIT','LOCATION_UNKNOWN','SURVEY_EXCLUDED']) code
        where id=?
        """,
        site);
    jdbc.update(
        """
        insert into inspections(site_id,phase,inspection_date,reading,worker_id,fee)
        select id,'END','2026-12-09',100,?,0 from worksites where middle_block=? and special_condition='SURVEY_EXCLUDED'
        """,
        actor.id(),
        number);
    mvc.perform(
            get("/api/site-summary")
                .param("middleBlockId", number)
                .param("countDate", "2026-12-09")
                .with(user(actor)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.total").value(5))
        .andExpect(jsonPath("$.data.todo").value(1))
        .andExpect(jsonPath("$.data.done").value(0))
        .andExpect(jsonPath("$.data.endCount").value(1))
        .andExpect(jsonPath("$.data.exceptions.HOPE").value(1))
        .andExpect(jsonPath("$.data.exceptions.HOPE_REVISIT").value(1))
        .andExpect(jsonPath("$.data.exceptions.LOCATION_UNKNOWN").value(1))
        .andExpect(jsonPath("$.data.exceptions.SURVEY_EXCLUDED").value(1));
    for (String state : java.util.List.of("TODO", "DONE", "IN_PROGRESS")) {
      mvc.perform(
              get("/api/sites")
                  .param("middleBlockId", number)
                  .param("status", state)
                  .with(user(actor)))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.data.total").value(state.equals("TODO") ? 1 : 0));
    }
    mvc.perform(
            get("/api/sites")
                .param("middleBlockId", number)
                .param("specialCondition", "SURVEY_EXCLUDED")
                .with(user(actor)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.total").value(1))
        .andExpect(jsonPath("$.data.items[0].inspections.END.reading").value(100));
  }

  @Test
  void adminRegistersSingleSiteUsingImportIdentityRules() throws Exception {
    long adminId =
        jdbc.queryForObject(
            """
            insert into users(login_id,nickname,password,role,must_change_password)
            values(?,'Fictional registrar','unused','ADMIN',false) returning id
            """,
            Long.class,
            UUID.randomUUID().toString());
    var admin = new SessionUser(users.findById(adminId).orElseThrow());
    String url = "/api/admin/sites";
    String address = "Fictional new address " + UUID.randomUUID();
    String body =
        "{\"address\":\""
            + address
            + "\",\"consumerNumber\":\" "
            + number
            + "-new \",\"meterNumber\":\"000123\"}";
    mvc.perform(
            post(url).with(user(actor)).with(csrf()).contentType("application/json").content(body))
        .andExpect(status().isForbidden());
    mvc.perform(post(url).with(user(admin)).contentType("application/json").content(body))
        .andExpect(status().isForbidden());
    mvc.perform(
            post(url).with(user(admin)).with(csrf()).contentType("application/json").content("{}"))
        .andExpect(status().isBadRequest());
    var result =
        mvc.perform(
                post(url)
                    .with(user(admin))
                    .with(csrf())
                    .contentType("application/json")
                    .content(body))
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsByteArray();
    long id =
        new com.fasterxml.jackson.databind.ObjectMapper().readTree(result).at("/data/id").asLong();
    mvc.perform(get("/api/sites/" + id).with(user(actor)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.consumerNumber").value(number + "-new"))
        .andExpect(jsonPath("$.data.meterNo").value("000123"));
    mvc.perform(
            post(url).with(user(admin)).with(csrf()).contentType("application/json").content(body))
        .andExpect(status().isConflict());
    mvc.perform(
            post(url)
                .with(user(admin))
                .with(csrf())
                .contentType("application/json")
                .content(
                    "{\"address\":\"  " + address.replace("new address", "new  address") + "  \"}"))
        .andExpect(status().isConflict());
    mvc.perform(
            post(url)
                .with(user(admin))
                .with(csrf())
                .contentType("application/json")
                .content("{\"address\":\"" + address + " annex\"}"))
        .andExpect(status().isCreated());
    assertThat(
            jdbc.queryForObject(
                "select j.created_by from worksites s join import_jobs j on s.import_job_id=j.id"
                    + " where s.id=?",
                Long.class,
                id))
        .isEqualTo(adminId);
  }

  @Test
  void resetsOnlyTheSelectedOpenInspectionAndPreservesHistory() throws Exception {
    jdbc.update(
        "insert into"
            + " inspections(site_id,phase,inspection_date,reading,worker_id,fee,settlement_status)"
            + " values(?,'START','2026-11-24',1,?,1000,'OPEN'),"
            + "(?,'END','2027-11-24',2,?,2000,'CONFIRMED')",
        site,
        actor.id(),
        site,
        actor.id());
    String url = "/api/sites/" + site + "/measurements/";
    for (String phase : java.util.List.of("END", "START")) {
      var version =
          jdbc.queryForObject(
                  "select updated_at from inspections where site_id=? and phase=?",
                  java.sql.Timestamp.class,
                  site,
                  phase)
              .toInstant();
      mvc.perform(
              delete(url + phase)
                  .with(user(actor))
                  .with(csrf())
                  .contentType("application/json")
                  .content("{\"expectedUpdatedAt\":\"" + version + "\"}"))
          .andExpect(phase.equals("END") ? status().isConflict() : status().isOk());
    }
    assertThat(
            jdbc.queryForList("select phase from inspections where site_id=?", String.class, site))
        .containsExactly("END");
    assertThat(
            jdbc.queryForObject(
                "select before_value->>'reading' from inspection_edits where site_id=? and"
                    + " phase='START' and after_value->>'reset'='true'",
                String.class,
                site))
        .isEqualTo("1");
  }

  @Test
  void settlementGroupPreviewsThenConfirmsAndPaysOnlyMatchingRecords() throws Exception {
    long adminId =
        jdbc.queryForObject(
            "insert into users(login_id,nickname,password,role,must_change_password)"
                + " values(?,'Test Admin','unused','ADMIN',false) returning id",
            Long.class,
            UUID.randomUUID().toString());
    var admin = new SessionUser(users.findById(adminId).orElseThrow());
    jdbc.update(
        "insert into inspections(site_id,phase,inspection_date,reading,worker_id,fee)"
            + " values(?,'START','2026-11-24',1,?,1000),(?,'END','2027-11-24',1,?,2000)",
        site,
        actor.id(),
        site,
        actor.id());
    String filter =
        "{\"startDate\":\"2026-11-24\",\"endDate\":\"2026-11-24\",\"workerId\":" + actor.id() + "}";
    var json = new com.fasterxml.jackson.databind.ObjectMapper();
    for (boolean pay : new boolean[] {false, true}) {
      String body = "{\"filter\":" + filter + ",\"pay\":" + pay;
      var preview =
          mvc.perform(
                  post("/api/admin/settlements/group")
                      .with(user(admin))
                      .with(csrf())
                      .contentType("application/json")
                      .content(body + "}"))
              .andExpect(status().isOk())
              .andExpect(jsonPath("$.data.count").value(1))
              .andExpect(jsonPath("$.data.fee").value(1000))
              .andReturn()
              .getResponse()
              .getContentAsString();
      String token = json.readTree(preview).at("/data/token").asText();
      String commit = body + ",\"token\":\"" + token + "\"}";
      mvc.perform(
              post("/api/admin/settlements/group")
                  .with(user(admin))
                  .with(csrf())
                  .contentType("application/json")
                  .content(commit))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.data.updatedCount").value(1));
      mvc.perform(
              post("/api/admin/settlements/group")
                  .with(user(admin))
                  .with(csrf())
                  .contentType("application/json")
                  .content(commit))
          .andExpect(status().isConflict());
    }
    assertThat(
            jdbc.queryForList(
                "select settlement_status from inspections where site_id=? order by phase",
                String.class,
                site))
        .containsExactly("OPEN", "PAID");
  }

  @Test
  void dailyWorkMatchesTheSameInspectionAndFiltersBySpecialCondition() throws Exception {
    jdbc.update(
        "update worksites set middle_block=?, special_condition='HOPE' where id=?", number, site);
    for (String[] step : new String[][] {{"START", "2026-11-24"}, {"END", "2027-11-24"}}) {
      jdbc.update(
          "insert into inspections(site_id,phase,inspection_date,reading,worker_id,fee)"
              + " values(?,?,cast(? as date),1,?,0)",
          site,
          step[0],
          step[1],
          actor.id());
    }
    mvc.perform(
            get("/api/site-summary")
                .with(user(actor))
                .param("middleBlockId", number)
                .param("workDate", "2026-11-24")
                .param("specialCondition", "HOPE"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.total").value(1))
        .andExpect(jsonPath("$.data.ownStartCount").value(1))
        .andExpect(jsonPath("$.data.ownEndCount").value(0));
    for (String[] filter :
        new String[][] {{"START", "HOPE", "1"}, {"END", "HOPE", "0"}, {"START", "STACKED", "0"}}) {
      mvc.perform(
              get("/api/sites")
                  .with(user(actor))
                  .param("middleBlockId", number)
                  .param("workDate", "2026-11-24")
                  .param("ownWork", filter[0])
                  .param("specialCondition", filter[1]))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.data.total").value(Integer.parseInt(filter[2])));
    }
  }

  @Test
  void savedStartReadingBecomesCompleteOnlyWhenBothPhotoSlotsExist() throws Exception {
    jdbc.update("update worksites set middle_block=? where id=?", number, site);
    mvc.perform(
            post("/api/sites/" + site + "/measurements")
                .with(user(actor))
                .with(csrf())
                .contentType("application/json")
                .content(
                    "{\"phase\":\"START\",\"date\":\"2026-11-05\",\"reading\":12,\"workerId\":"
                        + actor.id()
                        + "}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.inspections.START.reading").value(12));
    for (String slot : java.util.List.of("END_CLOSEUP", "START_CLOSEUP", "OVERVIEW")) {
      jdbc.update(
          "insert into photos(site_id,slot,object_key,content_type,size_bytes,uploaded_by)"
              + " values(?,?,?,'image/jpeg',1,?)",
          site,
          slot,
          UUID.randomUUID().toString(),
          actor.id());
      boolean complete = slot.equals("OVERVIEW");
      mvc.perform(
              get("/api/sites")
                  .with(user(actor))
                  .param("middleBlockId", number)
                  .param("status", complete ? "IN_PROGRESS" : "TODO"))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.data.total").value(1))
          .andExpect(jsonPath("$.data.items[0].hasStartPhotos").value(complete));
      mvc.perform(get("/api/site-summary").with(user(actor)).param("middleBlockId", number))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.data.progress").value(complete ? 1 : 0));
    }
  }

  @Test
  void mapUsesBoundsInsteadOfListFiltersAndRejectsWideQueries() throws Exception {
    jdbc.update(
        "update worksites set latitude=35.82,longitude=128.74,special_condition='HOPE' where id=?",
        site);
    mvc.perform(
            get("/api/map-sites")
                .with(user(actor))
                .param("south", "35.81")
                .param("north", "35.89")
                .param("west", "128.73")
                .param("east", "128.81")
                .param("zoom", "15")
                .param("q", "does-not-match"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.items[0].id").value(site))
        .andExpect(jsonPath("$.data.items[0].status").value("TODO"))
        .andExpect(jsonPath("$.data.items[0].conditionCode").value("HOPE"))
        .andExpect(jsonPath("$.data.items[0].name").doesNotExist());
    mvc.perform(
            get("/api/map-sites")
                .with(user(actor))
                .param("south", "35.81")
                .param("north", "35.83")
                .param("west", "128.73")
                .param("east", "128.75")
                .param("zoom", "14"))
        .andExpect(status().isBadRequest());
    mvc.perform(
            get("/api/map-sites")
                .with(user(actor))
                .param("south", "35")
                .param("north", "36")
                .param("west", "128")
                .param("east", "129")
                .param("zoom", "16"))
        .andExpect(status().isBadRequest());
  }

  @Test
  void denseRegionRequiresMoreZoomAndOutsidePointsAreExcluded() throws Exception {
    jdbc.update("update worksites set latitude=34.12,longitude=127.12 where id=?", site);
    String url = "/api/map-sites?south=34.11&north=34.13&west=127.11&east=127.13&zoom=16";
    mvc.perform(get(url)).andExpect(status().isUnauthorized());
    mvc.perform(
            get("/api/map-sites?south=34.14&north=34.15&west=127.11&east=127.13&zoom=16")
                .with(user(actor)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.items").isEmpty());
    jdbc.update(
        "insert into"
            + " worksites(consumer_number,source_cells,source_sheet,source_row,import_job_id,latitude,longitude)"
            + " select ? || n::text,'{}','Test',3,import_job_id,34.12,127.12 from worksites cross"
            + " join generate_series(1,499) n where id=?",
        UUID.randomUUID().toString(),
        site);
    mvc.perform(get(url).with(user(actor)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.items.length()").value(500))
        .andExpect(jsonPath("$.data.truncated").value(false));
    jdbc.update(
        "insert into"
            + " worksites(consumer_number,source_cells,source_sheet,source_row,import_job_id,latitude,longitude)"
            + " select ?,'{}','Test',3,import_job_id,34.12,127.12 from worksites where id=?",
        UUID.randomUUID().toString(),
        site);
    mvc.perform(get(url).with(user(actor)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.items").isEmpty())
        .andExpect(jsonPath("$.data.truncated").value(true));
  }

  @Test
  void zoomedOutMapReturnsBoundedClustersAndCountsOnlyRegisteredCoordinates() throws Exception {
    jdbc.update("update worksites set latitude=29.12,longitude=126.12 where id=?", site);
    String url = "/api/map-clusters?south=29&north=30&west=126&east=127&zoom=10";
    mvc.perform(get(url)).andExpect(status().isUnauthorized());
    mvc.perform(get(url).with(user(actor)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.total").value(1))
        .andExpect(jsonPath("$.data.clusters[0].count").value(1))
        .andExpect(jsonPath("$.data.clusters[0].latitude").value(29.12))
        .andExpect(jsonPath("$.data.clusters[0].name").doesNotExist());
    jdbc.update(
        "insert into"
            + " worksites(consumer_number,source_cells,source_sheet,source_row,import_job_id,latitude,longitude)"
            + " select ?,'{}','Test',3,import_job_id,29.04,126.04 from worksites where id=?",
        UUID.randomUUID().toString(),
        site);
    mvc.perform(get(url).with(user(actor)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.total").value(2))
        .andExpect(jsonPath("$.data.clusters.length()").value(1))
        .andExpect(jsonPath("$.data.clusters[0].count").value(2));
  }

  @Test
  void filtersOwnPhaseAndMissingStartPhotosBeforePagination() throws Exception {
    jdbc.update("update worksites set middle_block=? where id=?", number, site);
    assertMatches("START", 0);
    jdbc.update(
        "insert into inspections(site_id,phase,inspection_date,reading,worker_id,fee)"
            + " values(?,'START','2026-01-01',1,?,0)",
        site,
        actor.id());
    long other =
        jdbc.queryForObject(
            "insert into users(login_id,nickname,password,role,must_change_password)"
                + " values(?,'Other','unused','WORKER',false) returning id",
            Long.class,
            UUID.randomUUID().toString());
    jdbc.update(
        "insert into inspections(site_id,phase,inspection_date,reading,worker_id,fee)"
            + " values(?,'END','2027-01-01',2,?,0)",
        site,
        other);
    assertMatches("START", 1);
    assertMatches("ANY", 1);
    assertMatches("END", 0);
    for (String slot : java.util.List.of("END_CLOSEUP", "START_CLOSEUP", "OVERVIEW")) {
      jdbc.update(
          "insert into photos(site_id,slot,object_key,content_type,size_bytes,uploaded_by)"
              + " values(?,?,?,'image/jpeg',1,?)",
          site,
          slot,
          UUID.randomUUID().toString(),
          actor.id());
      assertMatches("START", slot.equals("OVERVIEW") ? 0 : 1);
    }
    jdbc.update("delete from photos where site_id=? and slot='START_CLOSEUP'", site);
    assertMatches("START", 1);
  }

  private void assertMatches(String ownWork, int expected) throws Exception {
    for (String url : java.util.List.of("/api/sites", "/api/site-summary"))
      mvc.perform(
              get(url)
                  .with(user(actor))
                  .param("middleBlockId", number)
                  .param("ownWork", ownWork)
                  .param("missingStartPhotos", "true"))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.data.total").value(expected));
  }

  @BeforeEach
  void setup() {
    String key = UUID.randomUUID().toString();
    number = "site-" + key;
    long id =
        jdbc.queryForObject(
            "insert into users(login_id,nickname,password,role,must_change_password)"
                + " values(?,?,'unused','WORKER',false) returning id",
            Long.class,
            key,
            "Fictional Worker");
    actor = new SessionUser(users.findById(id).orElseThrow());
    UUID job = UUID.randomUUID();
    jdbc.update("insert into import_jobs(id) values(?)", job);
    site =
        jdbc.queryForObject(
            "insert into"
                + " worksites(consumer_number,name,address,middle_block,small_block,source_cells,source_sheet,source_row,import_job_id)"
                + " values(?,'Fictional site','Test address','M1','S1','{}','Test',3,?) returning"
                + " id",
            Long.class,
            number,
            job);
  }

  @Test
  void gradeThreeOnlyLimitsMapMarkersAndClusters() throws Exception {
    // Tests share one database: these coordinates are not used by any other test.
    jdbc.update(
        "update worksites set map_grade_three=true,latitude=32.31,longitude=125.31 where id=?",
        site);
    jdbc.update(
        """
        insert into worksites(consumer_number,address,source_cells,source_sheet,source_row,
          import_job_id,latitude,longitude)
        select ?,'Fictional road','{}','Test',1,import_job_id,32.32,125.32
        from worksites where id=?
        """,
        "other-" + number,
        site);
    String bounds = "?south=32.3&north=32.35&west=125.3&east=125.35&zoom=16";
    mvc.perform(get("/api/map-sites" + bounds).with(user(actor)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.items.length()").value(2));
    mvc.perform(get("/api/map-sites" + bounds + "&gradeThreeOnly=true").with(user(actor)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.items.length()").value(1))
        .andExpect(jsonPath("$.data.items[0].id").value(site))
        .andExpect(jsonPath("$.data.items[0].gradeThree").value(true));
    mvc.perform(get("/api/map-clusters" + bounds).with(user(actor)))
        .andExpect(jsonPath("$.data.total").value(2));
    mvc.perform(get("/api/map-clusters" + bounds + "&gradeThreeOnly=true").with(user(actor)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.total").value(1));
  }

  @Test
  void missingCoordinatesFilterListsSitesTheMapCannotShowPerBlock() throws Exception {
    assertUnlocated("S1", 1);
    assertUnlocated("S2", 0);
    jdbc.update("update worksites set latitude=0,longitude=0 where id=?", site);
    assertUnlocated("S1", 1);
    jdbc.update("update worksites set latitude=33.21,longitude=null where id=?", site);
    assertUnlocated("S1", 1);
    // Tests share one database: stay outside the map bounds other tests count markers in.
    jdbc.update("update worksites set latitude=33.21,longitude=126.21 where id=?", site);
    assertUnlocated("S1", 0);
    mvc.perform(get("/api/sites").with(user(actor)).param("q", number))
        .andExpect(jsonPath("$.data.total").value(1));
  }

  private void assertUnlocated(String smallBlock, int expected) throws Exception {
    for (String url : java.util.List.of("/api/sites", "/api/site-summary"))
      mvc.perform(
              get(url)
                  .with(user(actor))
                  .param("q", number)
                  .param("smallBlockId", smallBlock)
                  .param("missingCoordinates", "true"))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.data.total").value(expected));
  }

  @Test
  void preservedExcelDetailsAreAvailableWithoutReimport() throws Exception {
    jdbc.update(
        "update worksites set source_cells=?::jsonb,old_address=? where id=?",
        "{\"J\":\"15\",\"K\":\"3\",\"L\":\"O\",\"AX\":\"Test shop\",\"AZ\":\"00012\",\"BC\":\"Test"
            + " reader\",\"BD\":\"11\"}",
        "Old test address",
        site);
    mvc.perform(get("/api/sites/" + site).with(user(actor)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.oldAddress").value("Old test address"))
        .andExpect(jsonPath("$.data.meterDiameter").value("15"))
        .andExpect(jsonPath("$.data.householdCount").value("3"))
        .andExpect(jsonPath("$.data.businessName").value("Test shop"))
        .andExpect(jsonPath("$.data.waterNo").value("00012"))
        .andExpect(jsonPath("$.data.sourceReader").value("Test reader"))
        .andExpect(jsonPath("$.data.regularReadingDay").value("11"))
        .andExpect(jsonPath("$.data.sourceMonthlyValues").doesNotExist());
  }

  @Test
  void searchAndDetailUseBoundedPagesAndNullCoordinates() throws Exception {
    String meter = "TEST-" + UUID.randomUUID();
    jdbc.update("update worksites set meter_number=? where id=?", meter, site);
    for (String endpoint : java.util.List.of("/api/sites", "/api/site-summary"))
      mvc.perform(
              get(endpoint)
                  .param("q", meter.substring(2).toUpperCase(java.util.Locale.ROOT))
                  .with(user(actor)))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.data.total").value(1));
    mvc.perform(
            get("/api/sites")
                .param("q", number)
                .param("page", "999")
                .param("pageSize", "1")
                .with(user(actor)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.total").value(1))
        .andExpect(jsonPath("$.data.page").value(1))
        .andExpect(jsonPath("$.data.items[0].consumerNumber").value(number))
        .andExpect(jsonPath("$.data.items[0].latitude").isEmpty());
    mvc.perform(get("/api/sites/" + site).with(user(actor)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.name").value("Fictional site"))
        .andExpect(jsonPath("$.data.inspections").isEmpty());
  }

  @Test
  void specialConditionCanBeSavedWithoutReadingAndHasAudit() throws Exception {
    mvc.perform(
            patch("/api/sites/" + site + "/special-condition")
                .with(user(actor))
                .with(csrf())
                .contentType("application/json")
                .content("{\"code\":\"HOPE\",\"description\":\"\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.specialCondition.code").value("HOPE"))
        .andExpect(jsonPath("$.data.specialCondition.label").value("호폐"));
    mvc.perform(
            patch("/api/sites/" + site + "/special-condition")
                .with(user(actor))
                .with(csrf())
                .contentType("application/json")
                .content("{\"code\":\"OTHER\",\"description\":\"Fictional detail\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.specialCondition.description").value("Fictional detail"));
    assertThat(
            jdbc.queryForObject(
                "select count(*) from worksite_edits where site_id=?", Integer.class, site))
        .isEqualTo(2);
  }

  @Test
  void conditionVisitsRecordEachActorWithoutCreatingAMeasurement() throws Exception {
    long secondId =
        jdbc.queryForObject(
            """
            insert into users(login_id,nickname,password,role,must_change_password)
            values(?,'Fictional second visitor','unused','WORKER',false) returning id
            """,
            Long.class,
            UUID.randomUUID().toString());
    var second = new SessionUser(users.findById(secondId).orElseThrow());
    String url = "/api/sites/" + site;
    for (String code :
        java.util.List.of(
            "HOPE",
            "HOPE_REVISIT",
            "HOPE_REVISIT",
            "LOCATION_UNKNOWN",
            "LOCATION_UNKNOWN",
            "NONE")) {
      mvc.perform(
              patch(url + "/special-condition")
                  .with(user(code.equals("HOPE") ? actor : second))
                  .with(csrf())
                  .contentType("application/json")
                  .content("{\"code\":\"" + code + "\"}"))
          .andExpect(status().isOk());
    }
    // A pre-release transition into LOCATION_UNKNOWN remains identifiable in the audit.
    jdbc.update(
        """
        update worksite_edits set closed_visit=false where site_id=?
        and after_value->'specialCondition'->>'code'='LOCATION_UNKNOWN'
        and before_value->'specialCondition'->>'code'='HOPE_REVISIT'
        """,
        site);
    mvc.perform(get(url).with(user(actor)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.closedVisits.length()").value(3))
        .andExpect(jsonPath("$.data.closedVisits[0].code").value("HOPE_REVISIT"))
        .andExpect(jsonPath("$.data.closedVisits[0].actorId").value(secondId))
        .andExpect(jsonPath("$.data.closedVisits[0].actorName").value("Fictional second visitor"))
        .andExpect(jsonPath("$.data.closedVisits[0].recordedAt").isString())
        .andExpect(jsonPath("$.data.closedVisits[2].actorId").value(actor.id()))
        .andExpect(jsonPath("$.data.locationUnknownVisits.length()").value(2))
        .andExpect(jsonPath("$.data.locationUnknownVisits[0].code").value("LOCATION_UNKNOWN"))
        .andExpect(jsonPath("$.data.locationUnknownVisits[0].actorId").value(secondId))
        .andExpect(
            jsonPath("$.data.locationUnknownVisits[0].actorName").value("Fictional second visitor"))
        .andExpect(jsonPath("$.data.locationUnknownVisits[0].recordedAt").isString())
        .andExpect(jsonPath("$.data.inspections.START").doesNotExist());
  }

  @Test
  void conditionStoresOnlyOtherDescriptionAndPreservesLegacyNote() throws Exception {
    jdbc.update("update worksites set note='Legacy memo' where id=?", site);
    for (String code :
        new String[] {
          "HOPE", "LOCATION_UNKNOWN", "STACKED", "DISPLAY_FAULT", "SURVEY_EXCLUDED", "NONE"
        }) {
      mvc.perform(
              patch("/api/sites/" + site + "/special-condition")
                  .with(user(actor))
                  .with(csrf())
                  .contentType("application/json")
                  .content(
                      "{\"code\":\"" + code + "\",\"description\":\"stale other description\"}"))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.data.specialCondition.code").value(code))
          .andExpect(jsonPath("$.data.specialCondition.description").value(""))
          .andExpect(jsonPath("$.data.note").value("Legacy memo"));
      mvc.perform(
              get("/api/sites")
                  .with(user(actor))
                  .param("q", number)
                  .param("specialCondition", code))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.data.total").value(1));
      assertThat(
              jdbc.queryForObject(
                  "select special_description from worksites where id=?", String.class, site))
          .isEmpty();
    }
    mvc.perform(
            patch("/api/sites/" + site + "/special-condition")
                .with(user(actor))
                .with(csrf())
                .contentType("application/json")
                .content("{\"code\":\"OTHER\",\"description\":\"  Fictional detail  \"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.specialCondition.description").value("Fictional detail"));
    assertThat(
            jdbc.queryForObject(
                "select count(*) from worksite_edits where site_id=?", Integer.class, site))
        .isEqualTo(7);
  }

  @Test
  void otherRequiresDescriptionAndConditionRequiresCsrf() throws Exception {
    for (String body :
        new String[] {"{\"code\":\"OTHER\"}", "{\"code\":\"OTHER\",\"description\":\"   \"}"}) {
      mvc.perform(
              patch("/api/sites/" + site + "/special-condition")
                  .with(user(actor))
                  .with(csrf())
                  .contentType("application/json")
                  .content(body))
          .andExpect(status().isBadRequest());
    }
    mvc.perform(
            patch("/api/sites/" + site + "/special-condition")
                .with(user(actor))
                .contentType("application/json")
                .content("{\"code\":\"HOPE\"}"))
        .andExpect(status().isForbidden());
    mvc.perform(
            patch("/api/sites/" + site + "/special-condition")
                .with(csrf())
                .contentType("application/json")
                .content("{\"code\":\"HOPE\"}"))
        .andExpect(status().isUnauthorized());
    assertThat(
            jdbc.queryForObject(
                "select count(*) from worksite_edits where site_id=?", Integer.class, site))
        .isZero();
  }

  @Test
  void invalidConditionAndMissingSiteAreRejected() throws Exception {
    mvc.perform(
            patch("/api/sites/" + site + "/special-condition")
                .with(user(actor))
                .with(csrf())
                .contentType("application/json")
                .content("{\"code\":\"UNKNOWN\"}"))
        .andExpect(status().isBadRequest());
    mvc.perform(get("/api/sites/0").with(user(actor))).andExpect(status().isNotFound());
  }

  @Test
  void independentEndThenStartValidatesUsageAndConcurrentCorrection() throws Exception {
    mvc.perform(
            post("/api/sites/" + site + "/measurements")
                .with(user(actor))
                .with(csrf())
                .contentType("application/json")
                .content(
                    "{\"phase\":\"END\",\"date\":\"2027-01-05\",\"reading\":150,\"workerId\":"
                        + actor.id()
                        + "}"))
        .andExpect(status().isOk());
    mvc.perform(
            post("/api/sites/" + site + "/measurements")
                .with(user(actor))
                .with(csrf())
                .contentType("application/json")
                .content(
                    "{\"phase\":\"START\",\"date\":\"2026-11-05\",\"reading\":200,\"workerId\":"
                        + actor.id()
                        + "}"))
        .andExpect(status().isBadRequest());
    String response =
        mvc.perform(
                post("/api/sites/" + site + "/measurements")
                    .with(user(actor))
                    .with(csrf())
                    .contentType("application/json")
                    .content(
                        "{\"phase\":\"START\",\"date\":\"2026-11-05\",\"reading\":100,\"workerId\":"
                            + actor.id()
                            + "}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.usage").value(50))
            .andExpect(jsonPath("$.data.inspections.START.fee").doesNotExist())
            .andReturn()
            .getResponse()
            .getContentAsString();
    String version =
        new com.fasterxml.jackson.databind.ObjectMapper()
            .readTree(response)
            .at("/data/inspections/START/updatedAt")
            .asText();
    String body =
        "{\"date\":\"2026-11-06\",\"reading\":110,\"expectedUpdatedAt\":\"" + version + "\"}";
    mvc.perform(
            patch("/api/sites/" + site + "/measurements/START")
                .with(user(actor))
                .with(csrf())
                .contentType("application/json")
                .content(body))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.usage").value(40));
    mvc.perform(
            patch("/api/sites/" + site + "/measurements/START")
                .with(user(actor))
                .with(csrf())
                .contentType("application/json")
                .content(body))
        .andExpect(status().isConflict());
    assertThat(
            jdbc.queryForObject(
                "select count(*) from inspection_edits where site_id=?", Integer.class, site))
        .isEqualTo(3);
    mvc.perform(get("/api/sites/" + site + "/measurements/START/history").with(user(actor)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.items.length()").value(2))
        .andExpect(jsonPath("$.data.items[0].after.fee").doesNotExist());
  }

  @Test
  void cannotCreateForAnotherWorkerOrEditAnotherWorkersRecord() throws Exception {
    mvc.perform(
            post("/api/sites/" + site + "/measurements")
                .with(user(actor))
                .with(csrf())
                .contentType("application/json")
                .content(
                    "{\"phase\":\"START\",\"date\":\"2026-11-05\",\"reading\":100,\"workerId\":1}"))
        .andExpect(status().isForbidden());
  }

  @Test
  void sixPhotosAreAllowedAndSeventhIsRejected() throws Exception {
    var image = new java.awt.image.BufferedImage(2, 2, java.awt.image.BufferedImage.TYPE_INT_RGB);
    var out = new java.io.ByteArrayOutputStream();
    javax.imageio.ImageIO.write(image, "png", out);
    for (String slot :
        new String[] {
          "OVERVIEW", "START_CLOSEUP", "END_CLOSEUP", "TEMPORARY", "EXTRA_1", "EXTRA_2"
        }) {
      var file =
          new org.springframework.mock.web.MockMultipartFile(
              "file", "test.png", "image/png", out.toByteArray());
      mvc.perform(
              multipart("/api/sites/" + site + "/photos")
                  .file(file)
                  .param("slot", slot)
                  .with(user(actor))
                  .with(csrf()))
          .andExpect(status().isOk());
    }
    var seventh =
        new org.springframework.mock.web.MockMultipartFile(
            "file", "test.png", "image/png", out.toByteArray());
    mvc.perform(
            multipart("/api/sites/" + site + "/photos")
                .file(seventh)
                .param("slot", "OVERVIEW")
                .with(user(actor))
                .with(csrf()))
        .andExpect(status().isConflict());
    mvc.perform(get("/api/sites/" + site).with(user(actor)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.photos.length()").value(6))
        .andExpect(jsonPath("$.data.photos[0].sha256").isString())
        .andExpect(jsonPath("$.data.photos[0].uploadedBy").value(actor.id()))
        .andExpect(jsonPath("$.data.photosUpdatedAt").isString());
    Long photo =
        jdbc.queryForObject(
            "select id from photos where site_id=? order by id limit 1", Long.class, site);
    String hash =
        java.util.HexFormat.of()
            .formatHex(
                java.security.MessageDigest.getInstance("SHA-256").digest(out.toByteArray()));
    String etag = "\"" + hash + "\"";
    mvc.perform(
            get("/api/sites/" + site + "/photos/" + photo + "/content")
                .header("If-None-Match", etag)
                .with(user(actor)))
        .andExpect(status().isNotModified())
        .andExpect(content().bytes(new byte[0]));
    mvc.perform(get("/api/sites/" + site + "/photos/" + photo + "/content").with(user(actor)))
        .andExpect(status().isOk())
        .andExpect(header().string("ETag", etag))
        .andExpect(header().exists("Last-Modified"))
        .andExpect(content().contentType("image/png"));
    mvc.perform(
            multipart(
                    org.springframework.http.HttpMethod.PUT,
                    "/api/sites/" + site + "/photos/" + photo)
                .file(seventh)
                .with(user(actor))
                .with(csrf()))
        .andExpect(status().isOk());
    mvc.perform(delete("/api/sites/" + site + "/photos/" + photo).with(user(actor)).with(csrf()))
        .andExpect(status().isOk());
    mvc.perform(get("/api/sites/" + site).with(user(actor)))
        .andExpect(jsonPath("$.data.photos.length()").value(5));
    assertThat(
            jdbc.queryForList(
                "select action from photo_history where site_id=? order by id", String.class, site))
        .containsExactly("ADD", "ADD", "ADD", "ADD", "ADD", "ADD", "REPLACE", "DELETE");
    String path = "/api/admin/photo-history";
    mvc.perform(get(path).with(user(actor))).andExpect(status().isForbidden());
    mvc.perform(get(path + "/excel").with(user(actor))).andExpect(status().isForbidden());
    long adminId =
        jdbc.queryForObject(
            "insert into users(login_id,nickname,password,role,must_change_password)"
                + " values(?,'Audit admin','unused','ADMIN',false) returning id",
            Long.class,
            UUID.randomUUID().toString());
    var admin = new SessionUser(users.findById(adminId).orElseThrow());
    mvc.perform(get("/api/photo-events").with(user(actor))).andExpect(status().isForbidden());
    long lastAdd =
        jdbc.queryForObject(
            "select max(id) from photo_history where site_id=? and action='ADD'", Long.class, site);
    mvc.perform(
            get("/api/photo-events")
                .param("after", String.valueOf(lastAdd))
                .param("pageSize", "1")
                .with(user(admin)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.hasMore").value(true))
        .andExpect(jsonPath("$.data.items[0].action").value("REPLACED"))
        .andExpect(jsonPath("$.data.items[0].previousPhotoId").value(photo))
        .andExpect(jsonPath("$.data.items[0].photoId").value(photo));
    mvc.perform(get("/api/exports/sites").param("q", number).with(user(admin)))
        .andExpect(jsonPath("$.data.items[0].photosUpdatedAt").isString())
        .andExpect(jsonPath("$.data.items[0].photoSlots.length()").value(5));
    mvc.perform(get(path).param("middleBlockId", "absent-test-block").with(user(admin)))
        .andExpect(jsonPath("$.data.items.length()").value(0));
    mvc.perform(
            get(path)
                .param("startDate", "2026-12-02")
                .param("endDate", "2026-12-01")
                .with(user(admin)))
        .andExpect(status().isBadRequest());
    jdbc.update(
        "update photo_history set changed_at='2026-12-01T15:00:00Z' where site_id=? and"
            + " action='DELETE'",
        site);
    var filtered =
        mvc.perform(
                get(path + "/excel")
                    .param("startDate", "2026-12-02")
                    .param("endDate", "2026-12-02")
                    .param("middleBlockId", "M1")
                    .param("smallBlockId", "S1")
                    .with(user(admin)))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsByteArray();
    try (var book =
        org.apache.poi.ss.usermodel.WorkbookFactory.create(
            new java.io.ByteArrayInputStream(filtered))) {
      assertThat(book.getSheetAt(0).getRow(1).getCell(0).getStringCellValue())
          .isEqualTo("2026-12-02 00:00:00");
      assertThat(book.getSheetAt(0).getRow(1).getCell(7).getStringCellValue()).isEqualTo("M1");
    }
    mvc.perform(get(path).with(user(admin)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.items[0].action").value("삭제"))
        .andExpect(jsonPath("$.data.items[2].slot").value("계량기 교체 후"))
        .andExpect(jsonPath("$.data.items[3].slot").value("계량기 교체 전"))
        .andExpect(jsonPath("$.data.items[0].consumerNumber").value(number));
    var bytes =
        mvc.perform(get(path + "/excel").with(user(admin)))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsByteArray();
    try (var book =
        org.apache.poi.ss.usermodel.WorkbookFactory.create(
            new java.io.ByteArrayInputStream(bytes))) {
      assertThat(book.getSheetAt(0).getRow(1).getCell(2).getStringCellValue()).isEqualTo(number);
    }
  }

  @Test
  void recapturingUpdatesTheVersionAndDeletingLastPhotoRemainsDetectable() throws Exception {
    var image = new java.awt.image.BufferedImage(2, 2, java.awt.image.BufferedImage.TYPE_INT_RGB);
    var json = new com.fasterxml.jackson.databind.ObjectMapper();
    String url = "/api/sites/" + site + "/photos";
    long photo = 0;
    String etag = null;
    for (int i = 0; i < 2; i++) {
      image.setRGB(0, 0, i);
      var out = new java.io.ByteArrayOutputStream();
      javax.imageio.ImageIO.write(image, "png", out);
      var req =
          i == 0
              ? multipart(url)
              : multipart(org.springframework.http.HttpMethod.PUT, url + "/" + photo);
      var response =
          mvc.perform(
                  req.file(
                          new org.springframework.mock.web.MockMultipartFile(
                              "file", "sample.png", "image/png", out.toByteArray()))
                      .param("slot", "OVERVIEW")
                      .with(user(actor))
                      .with(csrf()))
              .andExpect(status().isOk())
              .andReturn();
      var entry =
          json.readTree(response.getResponse().getContentAsByteArray()).at("/data/photos/0");
      if (i == 0) photo = entry.get("id").asLong();
      assertThat(entry.get("id").asLong()).isEqualTo(photo);
      var read = get(url + "/" + photo + "/content").with(user(actor));
      if (etag != null) read.header("If-None-Match", etag);
      var content = mvc.perform(read).andExpect(status().isOk()).andReturn().getResponse();
      assertThat(content.getContentAsByteArray()).isEqualTo(out.toByteArray());
      String newTag = content.getHeader("ETag");
      assertThat(newTag).isNotEqualTo(etag).isEqualTo("\"" + entry.get("sha256").asText() + "\"");
      etag = newTag;
    }
    var previous =
        jdbc.queryForObject(
            "select photos_updated_at from worksites where id=?", java.sql.Timestamp.class, site);
    mvc.perform(delete(url + "/" + photo).with(user(actor)).with(csrf()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.photos.length()").value(0));
    assertThat(
            jdbc.queryForObject(
                "select photos_updated_at from worksites where id=?",
                java.sql.Timestamp.class,
                site))
        .isAfter(previous);
  }

  @Test
  void photoAuditCursorAndExcelIncludeEarlierPages() throws Exception {
    long adminId =
        jdbc.queryForObject(
            "insert into users(login_id,nickname,password,role,must_change_password)"
                + " values(?,'Audit admin','unused','ADMIN',false) returning id",
            Long.class,
            UUID.randomUUID().toString());
    var admin = new SessionUser(users.findById(adminId).orElseThrow());
    jdbc.update(
        """
        insert into photo_history(site_id,photo_id,slot,action,actor_id,actor_name,consumer_number)
        select ?, n, 'TEMPORARY','ADD',?,'Audit admin',? from generate_series(1,51) n
        """,
        site,
        adminId,
        number);
    String path = "/api/admin/photo-history";
    mvc.perform(get(path).param("before", "0").with(user(admin)))
        .andExpect(status().isBadRequest());
    var result =
        mvc.perform(get(path).with(user(admin)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.items.length()").value(50))
            .andReturn()
            .getResponse()
            .getContentAsByteArray();
    String cursor =
        new com.fasterxml.jackson.databind.ObjectMapper()
            .readTree(result)
            .at("/data/nextCursor")
            .asText();
    mvc.perform(get(path).param("before", cursor).with(user(admin)))
        .andExpect(jsonPath("$.data.items[0].consumerNumber").value(number));
    var bytes =
        mvc.perform(get(path + "/excel").with(user(admin)))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsByteArray();
    try (var book =
        org.apache.poi.ss.usermodel.WorkbookFactory.create(
            new java.io.ByteArrayInputStream(bytes))) {
      assertThat(book.getSheetAt(0).getRow(51).getCell(2).getStringCellValue()).isEqualTo(number);
    }
  }

  @Test
  void fakeImageIsRejected() throws Exception {
    var file =
        new org.springframework.mock.web.MockMultipartFile(
            "file", "fake.png", "image/png", new byte[] {1, 2, 3});
    mvc.perform(
            multipart("/api/sites/" + site + "/photos")
                .file(file)
                .param("slot", "OVERVIEW")
                .with(user(actor))
                .with(csrf()))
        .andExpect(status().isBadRequest());
  }

  @Test
  void ratesDoNotRewriteSnapshotsAndPaidSettlementCannotBeAdjusted() throws Exception {
    long adminId =
        jdbc.queryForObject(
            "insert into users(login_id,nickname,password,role,must_change_password) values(?,'Test"
                + " Admin','unused','ADMIN',false) returning id",
            Long.class,
            UUID.randomUUID().toString());
    var admin = new SessionUser(users.findById(adminId).orElseThrow());
    String created =
        mvc.perform(
                post("/api/fee-rules")
                    .with(user(admin))
                    .with(csrf())
                    .contentType("application/json")
                    .content(
                        "{\"phase\":\"START\",\"startDate\":\"2026-01-01\",\"endDate\":\"2026-12-31\",\"amount\":1000}"))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    long rule =
        new com.fasterxml.jackson.databind.ObjectMapper().readTree(created).at("/data/id").asLong();
    mvc.perform(
            post("/api/sites/" + site + "/measurements")
                .with(user(actor))
                .with(csrf())
                .contentType("application/json")
                .content(
                    "{\"phase\":\"START\",\"date\":\"2026-11-05\",\"reading\":100,\"workerId\":"
                        + actor.id()
                        + "}"))
        .andExpect(status().isOk());
    mvc.perform(
            patch("/api/fee-rules/" + rule)
                .with(user(admin))
                .with(csrf())
                .contentType("application/json")
                .content("{\"amount\":2000}"))
        .andExpect(status().isOk());
    mvc.perform(get("/api/sites/" + site).with(user(admin)))
        .andExpect(jsonPath("$.data.inspections.START.fee").value(1000));
    long inspection =
        jdbc.queryForObject("select id from inspections where site_id=?", Long.class, site);
    String ids = "{\"inspectionIds\":[" + inspection + "]}";
    mvc.perform(
            post("/api/admin/settlements/confirm")
                .with(user(admin))
                .with(csrf())
                .contentType("application/json")
                .content(ids))
        .andExpect(status().isOk());
    mvc.perform(
            post("/api/admin/settlements/pay")
                .with(user(admin))
                .with(csrf())
                .contentType("application/json")
                .content(ids))
        .andExpect(status().isOk());
    mvc.perform(
            post("/api/admin/fee-adjustments")
                .with(user(admin))
                .with(csrf())
                .contentType("application/json")
                .content(
                    "{\"phase\":\"START\",\"startDate\":\"2026-01-01\",\"endDate\":\"2026-12-31\",\"amount\":3000,\"reason\":\"Test"
                        + " adjustment\"}"))
        .andExpect(status().isOk());
    mvc.perform(get("/api/settlements").param("workerId", actor.id().toString()).with(user(admin)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.summary.totalFee").value(1000))
        .andExpect(jsonPath("$.data.items[0].settlementStatus").value("PAID"));
    mvc.perform(get("/api/settlements").with(user(actor))).andExpect(status().isForbidden());
  }

  @Test
  void excelExportIsRealXlsxAndAdminOnly() throws Exception {
    mvc.perform(get("/api/exports/sites.xlsx").with(user(actor))).andExpect(status().isForbidden());
    long adminId =
        jdbc.queryForObject(
            "insert into users(login_id,nickname,password,role,must_change_password)"
                + " values(?,'Export Admin','unused','ADMIN',false) returning id",
            Long.class,
            UUID.randomUUID().toString());
    var admin = new SessionUser(users.findById(adminId).orElseThrow());
    var pending =
        mvc.perform(get("/api/exports/sites.xlsx").with(user(admin)))
            .andExpect(request().asyncStarted())
            .andReturn();
    var result = mvc.perform(asyncDispatch(pending)).andExpect(status().isOk()).andReturn();
    try (var workbook =
        new org.apache.poi.xssf.usermodel.XSSFWorkbook(
            new java.io.ByteArrayInputStream(result.getResponse().getContentAsByteArray()))) {
      assertThat(workbook.getSheetAt(0).getLastRowNum()).isGreaterThanOrEqualTo(1);
      assertThat(workbook.getSheetAt(0).getRow(0).getCell(0).getStringCellValue())
          .isEqualTo("수용가번호");
    }
  }

  @Test
  void excelExportUsesOneReadableConditionColumnAndOmitsLegacyMemo() throws Exception {
    var exporter = new com.meter.fieldwork.excel.ExcelExportService(jdbc);
    for (String[] example :
        new String[][] {
          {"HOPE", "stale", "호폐"},
          {"OTHER", "Fictional detail", "Fictional detail"},
          {"NONE", "stale", ""}
        }) {
      jdbc.update(
          "update worksites set special_condition=?,special_description=?,note='Legacy memo' where"
              + " id=?",
          example[0],
          example[1],
          site);
      var out = new java.io.ByteArrayOutputStream();
      exporter.write(out, "M1", "S1");
      try (var book =
          new org.apache.poi.xssf.usermodel.XSSFWorkbook(
              new java.io.ByteArrayInputStream(out.toByteArray()))) {
        var sheet = book.getSheetAt(0);
        assertThat(sheet.getRow(0).getLastCellNum()).isEqualTo((short) 21);
        assertThat(sheet.getRow(0).getCell(17).getStringCellValue()).isEqualTo("특이사항");
        org.apache.poi.ss.usermodel.Row exported = null;
        for (var row : sheet)
          if (row.getCell(0).getStringCellValue().equals(number)) exported = row;
        assertThat(exported).isNotNull();
        assertThat(exported.getCell(17).getStringCellValue()).isEqualTo(example[2]);
        assertThat(exported.getCell(18).getStringCellValue()).isEqualTo("TODO");
        assertThat(exported.getCell(19).getStringCellValue()).isEqualTo("0");
      }
    }
  }

  @Test
  void anotherWorkerCannotCorrectAnExistingInspection() throws Exception {
    String response =
        mvc.perform(
                post("/api/sites/" + site + "/measurements")
                    .with(user(actor))
                    .with(csrf())
                    .contentType("application/json")
                    .content(
                        "{\"phase\":\"START\",\"date\":\"2026-11-05\",\"reading\":100,\"workerId\":"
                            + actor.id()
                            + "}"))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    String version =
        new com.fasterxml.jackson.databind.ObjectMapper()
            .readTree(response)
            .at("/data/inspections/START/updatedAt")
            .asText();
    long otherId =
        jdbc.queryForObject(
            "insert into users(login_id,nickname,password,role,must_change_password)"
                + " values(?,'Other worker','unused','WORKER',false) returning id",
            Long.class,
            UUID.randomUUID().toString());
    var other = new SessionUser(users.findById(otherId).orElseThrow());
    mvc.perform(
            patch("/api/sites/" + site + "/measurements/START")
                .with(user(other))
                .with(csrf())
                .contentType("application/json")
                .content(
                    "{\"date\":\"2026-11-06\",\"reading\":110,\"expectedUpdatedAt\":\""
                        + version
                        + "\"}"))
        .andExpect(status().isForbidden());
    mvc.perform(get("/api/fee-rules").with(user(other))).andExpect(status().isForbidden());
  }

  @Test
  void adminCanAssignMissingNumberWithoutChangingSiteOrHistory() throws Exception {
    jdbc.update(
        "update worksites set consumer_number=null,address=? where id=?",
        "Test road " + site,
        site);
    jdbc.update(
        "insert into inspections(site_id,phase,inspection_date,reading,worker_id,fee)"
            + " values(?,'START','2026-11-01',1,?,0)",
        site,
        actor.id());
    long adminId =
        jdbc.queryForObject(
            "insert into users(login_id,nickname,password,role,must_change_password) values(?,'Test"
                + " Admin','unused','ADMIN',false) returning id",
            Long.class,
            UUID.randomUUID().toString());
    var admin = new SessionUser(users.findById(adminId).orElseThrow());
    String endpoint = "/api/admin/sites/" + site + "/consumer-number";
    mvc.perform(
            patch(endpoint)
                .with(user(actor))
                .with(csrf())
                .contentType("application/json")
                .content("{\"consumerNumber\":\"NEW-TEST\"}"))
        .andExpect(status().isForbidden());
    mvc.perform(
            patch(endpoint)
                .with(user(admin))
                .contentType("application/json")
                .content("{\"consumerNumber\":\"NEW-TEST\"}"))
        .andExpect(status().isForbidden());
    mvc.perform(
            patch(endpoint)
                .with(user(admin))
                .with(csrf())
                .contentType("application/json")
                .content("{\"consumerNumber\":\"  \"}"))
        .andExpect(status().isBadRequest());
    jdbc.update(
        "insert into worksites(consumer_number,source_cells,source_sheet,source_row,import_job_id)"
            + " select ?, '{}','Test',3,import_job_id from worksites where id=?",
        "duplicate-" + site,
        site);
    mvc.perform(
            patch(endpoint)
                .with(user(admin))
                .with(csrf())
                .contentType("application/json")
                .content("{\"consumerNumber\":\"duplicate-" + site + "\"}"))
        .andExpect(status().isConflict());
    String number = "new-" + site;
    mvc.perform(
            patch(endpoint)
                .with(user(admin))
                .with(csrf())
                .contentType("application/json")
                .content("{\"consumerNumber\":\"  " + number + "  \"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.id").value(site))
        .andExpect(jsonPath("$.data.consumerNumber").value(number))
        .andExpect(jsonPath("$.data.inspections.START.reading").value(1));
    assertThat(
            jdbc.queryForObject(
                "select count(*) from worksite_edits where site_id=?", Integer.class, site))
        .isEqualTo(1);
    mvc.perform(
            patch(endpoint)
                .with(user(admin))
                .with(csrf())
                .contentType("application/json")
                .content("{\"consumerNumber\":\"overwrite\"}"))
        .andExpect(status().isConflict());
  }

  @Test
  void consumerNumberAndWaterSupplyNumberAreNotConflated() throws Exception {
    jdbc.update(
        "update worksites set source_cells='{\"AZ\":\"SUPPLY-TEST\"}'::jsonb where id=?", site);
    mvc.perform(get("/api/sites/" + site).with(user(actor)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.consumerNumber").value(number))
        .andExpect(jsonPath("$.data.waterNo").value("SUPPLY-TEST"));
  }
}
