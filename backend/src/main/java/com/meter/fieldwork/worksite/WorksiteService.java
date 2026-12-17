package com.meter.fieldwork.worksite;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.meter.fieldwork.global.ApiException;
import java.time.LocalDate;
import java.util.*;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class WorksiteService {
  private final NamedParameterJdbcTemplate db;
  private final ObjectMapper json;

  public WorksiteService(NamedParameterJdbcTemplate db, ObjectMapper json) {
    this.db = db;
    this.json = json;
  }

  // All consumers alias the current worksite as s.
  public static final String HAS_START_PHOTOS =
      "(exists(select 1 from photos p where p.site_id=s.id and p.slot='OVERVIEW')"
          + " and exists(select 1 from photos p where p.site_id=s.id and p.slot='START_CLOSEUP'))";
  static final String START_COMPLETE =
      "(exists(select 1 from inspections i where i.site_id=s.id and i.phase='START') and "
          + HAS_START_PHOTOS
          + ")";

  private static final List<String> EXCEPTION_CODES =
      List.of("HOPE", "HOPE_REVISIT", "LOCATION_UNKNOWN", "SURVEY_EXCLUDED");
  private static final String WORK_STATUS =
      """
      case when s.special_condition in (%s) then s.special_condition
           when exists(select 1 from inspections i where i.site_id=s.id and i.phase='END') then 'DONE'
           when %s then 'IN_PROGRESS'
           else 'TODO' end
      """
          .formatted("'" + String.join("','", EXCEPTION_CODES) + "'", START_COMPLETE);

  private static final String SITE_QUERY =
      "select *, "
          + HAS_START_PHOTOS
          + " as has_start_photos,source_cells->>'H' as meter_presence_source,source_cells->>'AZ'"
          + " as supply_number,source_cells->>'J' as meter_diameter,source_cells->>'K' as"
          + " household_count,source_cells->>'L' as sewer_raw,source_cells->>'AX' as"
          + " business_name,source_cells->>'BC' as source_reader,source_cells->>'BD' as"
          + " regular_reading_day from worksites s";

  public record Filter(
      String middleBlockId,
      String smallBlockId,
      String q,
      String status,
      OwnWork ownWork,
      Boolean missingStartPhotos,
      Boolean missingCoordinates,
      @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate workDate,
      SpecialCondition specialCondition) {
    public Filter(String middleBlockId, String smallBlockId, String q, String status) {
      this(middleBlockId, smallBlockId, q, status, null, null, null, null, null);
    }
  }

  public enum OwnWork {
    ANY,
    START,
    END
  }

  public Map<String, Object> page(Filter filter, int requestedPage, int size, boolean admin) {
    return page(filter, requestedPage, size, admin, null);
  }

  public Map<String, Object> page(
      Filter filter, int requestedPage, int size, boolean admin, Long actor) {
    return loadPage(filter, requestedPage, size, admin, actor, false);
  }

  public Map<String, Object> exportPage(Filter filter, int page, int size, long actor) {
    return loadPage(filter, page, size, true, actor, true);
  }

  private Map<String, Object> loadPage(
      Filter filter, int requestedPage, int size, boolean admin, Long actor, boolean exporting) {
    if (requestedPage < 1 || size < 1 || size > 100) throw new IllegalArgumentException();
    var params = new HashMap<String, Object>();
    String where = where(filter, params, actor);
    long total =
        db.queryForObject("select count(*) from worksites s where " + where, params, Long.class);
    long pages = Math.max(1, (total + size - 1) / size);
    int page = (int) Math.min(requestedPage, pages);
    params.put("limit", size);
    params.put("offset", (page - 1) * size);
    var rows =
        db.queryForList(
            SITE_QUERY
                + " where "
                + where
                + " order by s.management_number nulls last,s.id limit :limit offset :offset",
            params);
    if (rows.isEmpty())
      return Map.of(
          "items", List.of(), "page", page, "pageSize", size, "total", total, "totalPages", pages);
    var ids = rows.stream().map(row -> ((Number) row.get("id")).longValue()).toList();
    var selected = Map.of("ids", ids);
    var photoCounts = new HashMap<Long, Integer>();
    if (!exporting)
      for (var row :
          db.queryForList(
              "select site_id,count(*) as count from photos where site_id in (:ids) group by"
                  + " site_id",
              selected))
        photoCounts.put(
            ((Number) row.get("site_id")).longValue(), ((Number) row.get("count")).intValue());
    var slots = new HashMap<Long, List<String>>();
    if (exporting) {
      for (var photo :
          db.queryForList(
              "select site_id,slot from photos where site_id in (:ids) order by site_id,case slot"
                  + " when 'OVERVIEW' then 1 when 'START_CLOSEUP' then 2 when 'END_CLOSEUP' then 3"
                  + " when 'TEMPORARY' then 4 when 'EXTRA_1' then 5 else 6 end",
              selected))
        slots
            .computeIfAbsent(
                ((Number) photo.get("site_id")).longValue(), ignored -> new ArrayList<>())
            .add((String) photo.get("slot"));
    }
    var inspections = new HashMap<Long, List<Map<String, Object>>>();
    for (var row :
        db.queryForList(
            "select i.*,u.nickname from inspections i join users u on u.id=i.worker_id where"
                + " site_id in (:ids)",
            selected))
      inspections
          .computeIfAbsent(((Number) row.get("site_id")).longValue(), ignored -> new ArrayList<>())
          .add(row);
    var items =
        rows.stream()
            .map(
                row -> {
                  long id = ((Number) row.get("id")).longValue();
                  var item = basicFields(row);
                  if (exporting) item.put("photoSlots", slots.getOrDefault(id, List.of()));
                  else {
                    item.remove("note");
                    item.put("photoCount", photoCounts.getOrDefault(id, 0));
                  }
                  applyInspections(item, inspections.getOrDefault(id, List.of()), admin);
                  return item;
                })
            .toList();
    return Map.of(
        "items", items, "page", page, "pageSize", size, "total", total, "totalPages", pages);
  }

  private String where(Filter filter, Map<String, Object> params, Long actor) {
    StringBuilder where = new StringBuilder("true");
    if (filter.middleBlockId() != null) {
      where.append(" and s.middle_block=:middle");
      params.put("middle", filter.middleBlockId());
    }
    if (filter.smallBlockId() != null) {
      where.append(" and s.small_block=:small");
      params.put("small", filter.smallBlockId());
    }
    if (filter.q() != null && !filter.q().isBlank()) {
      where.append(
          " and (s.consumer_number ilike :q or s.name ilike :q or s.address ilike :q or"
              + " s.management_number ilike :q or s.meter_number ilike :q)");
      params.put(
          "q",
          "%"
              + filter.q().trim().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
              + "%");
    }
    if (filter.status() != null) {
      if (!List.of("TODO", "IN_PROGRESS", "DONE").contains(filter.status()))
        throw new IllegalArgumentException();
      where.append(" and (").append(WORK_STATUS).append(")=:status");
      params.put("status", filter.status());
    }
    if (Boolean.TRUE.equals(filter.missingStartPhotos())) {
      where.append(
          " and exists(select 1 from inspections m where m.site_id=s.id and m.phase='START') and"
              + " (not exists(select 1 from photos p where p.site_id=s.id and p.slot='OVERVIEW') or"
              + " not exists(select 1 from photos p where p.site_id=s.id and"
              + " p.slot='START_CLOSEUP'))");
    }
    // Same rule as the map queries: null or (0,0) coordinates never get a marker.
    if (Boolean.TRUE.equals(filter.missingCoordinates())) {
      where.append(
          " and (s.latitude is null or s.longitude is null or (s.latitude=0 and s.longitude=0))");
    }
    if (filter.specialCondition() != null) {
      where.append(" and s.special_condition=:condition");
      params.put("condition", filter.specialCondition().name());
    }
    if (filter.ownWork() != null || filter.workDate() != null) {
      where.append(" and exists(select 1 from inspections m where m.site_id=s.id");
      if (filter.workDate() != null) {
        where.append(" and m.inspection_date=:workDate");
        params.put("workDate", filter.workDate());
      }
      if (filter.ownWork() != null) {
        if (actor == null) throw new IllegalArgumentException("로그인 계정이 필요합니다.");
        where.append(" and m.worker_id=:owner");
        params.put("owner", actor);
        if (filter.ownWork() != OwnWork.ANY) {
          where.append(" and m.phase=:ownPhase");
          params.put("ownPhase", filter.ownWork().name());
        }
      }
      where.append(")");
    }
    return where.toString();
  }

  public Map<String, Object> detail(long id, boolean admin) {
    return detail(id, admin, false);
  }

  private Map<String, Object> detail(long id, boolean admin, boolean includeMapGrade) {
    var rows = db.queryForList(SITE_QUERY + " where id=:id", Map.of("id", id));
    if (rows.isEmpty()) throw new ApiException(404, "SITE_NOT_FOUND", "수용가를 찾을 수 없습니다.");
    var row = rows.getFirst();
    var site = basicFields(row);
    if (includeMapGrade) {
      site.put("gradeThree", row.get("map_grade_three"));
      site.put("gradeThreeChecked", row.get("map_grade_three_checked"));
    }
    var photos =
        db.queryForList(
            "select id,slot,created_at as \"uploadedAt\",size_bytes as \"sizeBytes\",uploaded_by as"
                + " \"uploadedBy\",sha256 from photos where site_id=:id order by case slot when"
                + " 'OVERVIEW' then 1 when 'START_CLOSEUP' then 2 when 'END_CLOSEUP' then 3 when"
                + " 'TEMPORARY' then 4 when 'EXTRA_1' then 5 else 6 end",
            Map.of("id", id));
    for (var photo : photos) {
      photo.put("uploadedAt", ((java.sql.Timestamp) photo.get("uploadedAt")).toInstant());
      photo.put("url", "/api/sites/" + id + "/photos/" + photo.get("id") + "/content");
    }
    site.put("photos", photos);
    applyInspections(
        site,
        db.queryForList(
            "select i.*,u.nickname from inspections i join users u on u.id=i.worker_id where"
                + " site_id=:id",
            Map.of("id", id)),
        admin);
    return site;
  }

  private LinkedHashMap<String, Object> basicFields(Map<String, Object> row) {
    long id = ((Number) row.get("id")).longValue();
    var site = new LinkedHashMap<String, Object>();
    site.put("id", id);
    site.put("hasStartPhotos", row.get("has_start_photos"));
    site.put("middleBlockId", text(row, "middle_block"));
    site.put("smallBlockId", text(row, "small_block"));
    site.put("name", text(row, "name"));
    site.put("address", text(row, "address"));
    site.put("waterNo", text(row, "supply_number"));
    site.put("consumerNumber", row.get("consumer_number"));
    site.put("managementNo", text(row, "management_number"));
    site.put("zone", text(row, "small_block"));
    site.put("industry", text(row, "industry"));
    site.put("meterNo", text(row, "meter_number"));
    site.put("supplyArea", ""); // Not present in the supplied workbook; do not invent a mapping.
    site.put("oldAddress", text(row, "old_address"));
    site.put("meterDiameter", text(row, "meter_diameter"));
    site.put("householdCount", text(row, "household_count"));
    site.put("sewerRaw", text(row, "sewer_raw"));
    site.put("businessName", text(row, "business_name"));
    site.put("sourceReader", text(row, "source_reader"));
    site.put("regularReadingDay", text(row, "regular_reading_day"));
    site.put("sealed", null);
    var meter =
        ImportedMeterInfo.fromRaw(
            text(row, "meter_presence_raw"), text(row, "meter_presence_source"));
    site.put("meterPresenceRaw", meter.presence());
    site.put("importRemark", meter.remark());
    site.put("latitude", row.get("latitude"));
    site.put("longitude", row.get("longitude"));
    site.put("note", row.get("note"));
    SpecialCondition condition = SpecialCondition.valueOf((String) row.get("special_condition"));
    site.put(
        "specialCondition",
        Map.of(
            "code",
            condition.name(),
            "label",
            condition.label,
            "description",
            condition == SpecialCondition.OTHER ? row.get("special_description") : ""));
    var changed = (java.sql.Timestamp) row.get("photos_updated_at");
    site.put("photosUpdatedAt", changed == null ? null : changed.toInstant());
    site.put("updatedAt", ((java.sql.Timestamp) row.get("updated_at")).toInstant());
    return site;
  }

  private void applyInspections(
      Map<String, Object> site, List<Map<String, Object>> records, boolean admin) {
    var inspections = new LinkedHashMap<String, Object>();
    java.math.BigDecimal start = null, end = null;
    for (var record : records) {
      var value = new LinkedHashMap<String, Object>();
      value.put("date", record.get("inspection_date").toString());
      value.put("reading", record.get("reading"));
      value.put("workerId", record.get("worker_id"));
      value.put("workerName", record.get("nickname"));
      value.put("recordedAt", ((java.sql.Timestamp) record.get("recorded_at")).toInstant());
      value.put("updatedAt", ((java.sql.Timestamp) record.get("updated_at")).toInstant());
      value.put("resettable", "OPEN".equals(record.get("settlement_status")));
      if (admin) {
        value.put("settlementStatus", record.get("settlement_status"));
        value.put("fee", record.get("fee"));
      }
      inspections.put((String) record.get("phase"), value);
      if (record.get("phase").equals("START")) start = (java.math.BigDecimal) record.get("reading");
      else end = (java.math.BigDecimal) record.get("reading");
    }
    site.put("inspections", inspections);
    site.put("usage", com.meter.fieldwork.inspection.InspectionRules.usage(start, end));
  }

  public List<Map<String, Object>> blocks() {
    var values =
        db.queryForList(
            "select distinct middle_block,small_block from worksites order by"
                + " middle_block,small_block",
            Map.of());
    var blocks = new ArrayList<Map<String, Object>>();
    var seen = new HashSet<String>();
    for (var row : values) {
      String middle = text(row, "middle_block"), small = text(row, "small_block");
      if (!middle.isBlank() && seen.add(middle)) blocks.add(Map.of("id", middle, "name", middle));
      if (!small.isBlank()) blocks.add(Map.of("id", small, "name", small, "parentId", middle));
    }
    return blocks;
  }

  public Map<String, Object> summary(Filter filter, long actor, boolean admin) {
    return summary(filter, actor, admin, null);
  }

  public Map<String, Object> summary(
      Filter filter, long actor, boolean admin, LocalDate countDate) {
    var params = new HashMap<String, Object>();
    String where = where(filter, params, actor);
    var totals = new HashMap<String, Long>();
    for (var row :
        db.queryForList(
            "select "
                + WORK_STATUS
                + " as status,count(*) as count from worksites s where "
                + where
                + " group by 1",
            params))
      totals.put((String) row.get("status"), ((Number) row.get("count")).longValue());
    var exceptions = new LinkedHashMap<String, Long>();
    for (String code : EXCEPTION_CODES) exceptions.put(code, totals.getOrDefault(code, 0L));
    LocalDate inspectionDate = countDate != null ? countDate : filter.workDate();
    String inspectionWhere = where;
    if (inspectionDate != null) {
      params.put("countDate", inspectionDate);
      inspectionWhere += " and i.inspection_date=:countDate";
    }
    var counts =
        db.queryForMap(
            "select count(*) filter(where phase='START') as starts,count(*) filter(where"
                + " phase='END') as ends,count(*) filter(where phase='START' and worker_id=:actor)"
                + " as own_start,count(*) filter(where phase='END' and worker_id=:actor) as own_end"
                + " from inspections i join worksites s on s.id=i.site_id where "
                + inspectionWhere,
            withActor(params, actor));
    var workers =
        admin
            ? db.queryForList(
                "select worker_id as \"workerId\",count(*) filter(where phase='START') as"
                    + " \"startCount\",count(*) filter(where phase='END') as \"endCount\" from"
                    + " inspections i join worksites s on s.id=i.site_id where "
                    + inspectionWhere
                    + " group by worker_id",
                params)
            : List.of();
    return Map.of(
        "total",
        totals.values().stream().mapToLong(Long::longValue).sum(),
        "done",
        totals.getOrDefault("DONE", 0L),
        "progress",
        totals.getOrDefault("IN_PROGRESS", 0L),
        "todo",
        totals.getOrDefault("TODO", 0L),
        "exceptions",
        exceptions,
        "startCount",
        counts.get("starts"),
        "endCount",
        counts.get("ends"),
        "ownStartCount",
        counts.get("own_start"),
        "ownEndCount",
        counts.get("own_end"),
        "workers",
        workers);
  }

  public Map<String, Object> detailWithVisits(long id, boolean admin) {
    var site = detail(id, admin, true);
    db
        .queryForList(
            "select reason,checked from field_revisits where site_id=:id", Map.of("id", id))
        .stream()
        .findFirst()
        .ifPresent(revisit -> site.put("fieldRevisit", revisit));
    if (hasSurveyCheck(id)) site.put("closedSurveyChecked", true);
    site.put("closedVisits", conditionVisits(id, List.of("HOPE", "HOPE_REVISIT")));
    site.put("locationUnknownVisits", conditionVisits(id, List.of("LOCATION_UNKNOWN")));
    return site;
  }

  private List<Map<String, Object>> conditionVisits(long id, List<String> codes) {
    var visits =
        db.queryForList(
            """
            select e.id, e.after_value->'specialCondition'->>'code' as code,
                   e.actor_id as "actorId", u.nickname as "actorName",
                   e.changed_at as "recordedAt"
            from worksite_edits e join users u on u.id=e.actor_id
            where e.site_id=:id and e.after_value->'specialCondition'->>'code' in (:codes)
              and (e.closed_visit or (e.before_value->'specialCondition'->>'code'
                is distinct from e.after_value->'specialCondition'->>'code'))
            order by e.id desc limit 20
            """,
            Map.of("id", id, "codes", codes));
    for (var visit : visits)
      visit.put("recordedAt", ((java.sql.Timestamp) visit.get("recordedAt")).toInstant());
    return visits;
  }

  @Transactional
  public void checkClosedSurvey(long id, long actor, boolean checked) {
    lock(id);
    if (!checked) {
      db.update("delete from closed_survey_checks where site_id=:id", Map.of("id", id));
      return;
    }
    int count =
        db.update(
            """
            insert into closed_survey_checks(site_id,checked_by)
            select s.id,:actor from worksites s where s.id=:id and s.special_condition in ('HOPE','HOPE_REVISIT')
              and not exists(select 1 from inspections i where i.site_id=s.id and i.phase='END')
              and not %s
            on conflict(site_id) do nothing
            """
                .formatted(START_COMPLETE),
            Map.of("id", id, "actor", actor));
    if (count == 0 && !hasSurveyCheck(id))
      throw new ApiException(409, "NOT_CLOSED_SURVEY_TARGET", "호폐조사 대상인지 다시 확인하세요.");
  }

  private boolean hasSurveyCheck(long id) {
    return Boolean.TRUE.equals(
        db.queryForObject(
            "select exists(select 1 from closed_survey_checks where site_id=:id)",
            Map.of("id", id),
            Boolean.class));
  }

  @Transactional
  public Map<String, Object> condition(
      long id, long actor, SpecialCondition condition, String description, boolean admin) {
    if (condition == null || (description != null && description.length() > 2000))
      throw new IllegalArgumentException();
    String detail =
        condition == SpecialCondition.OTHER && description != null ? description.strip() : "";
    if (condition == SpecialCondition.OTHER && detail.isEmpty())
      throw new IllegalArgumentException();
    lock(id);
    var before = detail(id, admin);
    db.update(
        "update worksites set"
            + " special_condition=:code,special_description=:description,updated_at=clock_timestamp()"
            + " where id=:id",
        Map.of("code", condition.name(), "description", detail, "id", id));
    if (condition != SpecialCondition.HOPE && condition != SpecialCondition.HOPE_REVISIT)
      db.update("delete from closed_survey_checks where site_id=:id", Map.of("id", id));
    var after = detail(id, admin);
    audit(
        id,
        actor,
        before,
        after,
        condition == SpecialCondition.HOPE
            || condition == SpecialCondition.HOPE_REVISIT
            || condition == SpecialCondition.LOCATION_UNKNOWN);
    return after;
  }

  public record Registration(
      @jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(max = 500)
          String address,
      @jakarta.validation.constraints.Size(max = 100) String consumerNumber,
      @jakarta.validation.constraints.Size(max = 100) String name,
      @jakarta.validation.constraints.Size(max = 100) String meterNumber,
      @jakarta.validation.constraints.Size(max = 100) String managementNumber,
      @jakarta.validation.constraints.Size(max = 100) String industry,
      @jakarta.validation.constraints.Size(max = 100) String middleBlock,
      @jakarta.validation.constraints.Size(max = 100) String smallBlock) {}

  @Transactional(isolation = org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
  public long register(Registration site, long actor) {
    WorksiteRegistrationLock.acquire(db.getJdbcTemplate());
    String address = site.address().strip();
    String number = Objects.toString(site.consumerNumber(), "").strip();
    if (number.isEmpty()
        && Boolean.TRUE.equals(
            db.queryForObject(
                "select exists (select 1 from worksites where"
                    + " worksite_identity_text(address)=worksite_identity_text(:address))",
                Map.of("address", address),
                Boolean.class)))
      throw new ApiException(
          409, "DUPLICATE_ADDRESS_WITHOUT_NUMBER", "이미 등록된 주소입니다. 기존 수용가를 확인하세요.");

    var job = UUID.randomUUID();
    db.update(
        "insert into import_jobs(id,created_by) values(:id,:actor)",
        Map.of("id", job, "actor", actor));
    Long id =
        db.query(
            """
            insert into worksites (consumer_number,name,address,meter_number,management_number,industry,
                                   middle_block,small_block,source_cells,source_sheet,source_row,import_job_id)
            values (nullif(:number,''), :name,:address,:meter,:management,:industry,:middle,:small,
                    '{}'::jsonb,'관리자 직접 등록',1,:job)
            on conflict (consumer_number) do nothing returning id
            """,
            Map.of(
                "number",
                number,
                "name",
                Objects.toString(site.name(), "").strip(),
                "address",
                address,
                "meter",
                Objects.toString(site.meterNumber(), "").strip(),
                "management",
                Objects.toString(site.managementNumber(), "").strip(),
                "industry",
                Objects.toString(site.industry(), "").strip(),
                "middle",
                Objects.toString(site.middleBlock(), "").strip(),
                "small",
                Objects.toString(site.smallBlock(), "").strip(),
                "job",
                job),
            rs -> rs.next() ? rs.getLong(1) : null);
    if (id == null)
      throw new ApiException(409, "CONSUMER_NUMBER_CONFLICT", "이미 등록된 수용가번호입니다. 기존 수용가를 확인하세요.");
    return id;
  }

  @Transactional
  public Map<String, Object> registerConsumerNumber(long id, long actor, String number) {
    if (number == null || number.strip().isEmpty() || number.strip().length() > 100)
      throw new IllegalArgumentException();
    number = number.strip();
    lock(id);
    var before = detail(id, true);
    if (before.get("consumerNumber") != null)
      throw new ApiException(409, "CONSUMER_NUMBER_ALREADY_SET", "이미 번호가 등록된 수용가입니다.");
    try {
      db.update(
          "update worksites set consumer_number=:number,updated_at=clock_timestamp() where id=:id",
          Map.of("id", id, "number", number));
    } catch (org.springframework.dao.DuplicateKeyException ex) {
      throw new ApiException(409, "CONSUMER_NUMBER_CONFLICT", "이미 사용 중인 수용가번호입니다.");
    }
    var after = detail(id, true);
    audit(id, actor, before, after);
    return after;
  }

  @Transactional
  public Map<String, Object> note(long id, long actor, String note, boolean admin) {
    if (note == null || note.length() > 4000) throw new IllegalArgumentException();
    lock(id);
    var before = detail(id, admin);
    db.update(
        "update worksites set note=:note,updated_at=clock_timestamp() where id=:id",
        Map.of("note", note, "id", id));
    var after = detail(id, admin);
    audit(id, actor, before, after);
    return after;
  }

  @Transactional
  public boolean saveCoordinates(
      long id,
      long actor,
      String expectedAddress,
      String expectedOldAddress,
      java.math.BigDecimal latitude,
      java.math.BigDecimal longitude) {
    lock(id);
    var before = detail(id, true);
    if (before.get("latitude") != null && before.get("longitude") != null) return false;
    if (!Objects.equals(before.get("address"), expectedAddress)
        || !Objects.equals(before.get("oldAddress"), expectedOldAddress)) return false;
    if (latitude == null
        || longitude == null
        || latitude.abs().compareTo(java.math.BigDecimal.valueOf(90)) > 0
        || longitude.abs().compareTo(java.math.BigDecimal.valueOf(180)) > 0)
      throw new IllegalArgumentException();
    db.update(
        "update worksites set latitude=:lat,longitude=:lon,updated_at=clock_timestamp() where"
            + " id=:id",
        Map.of("lat", latitude, "lon", longitude, "id", id));
    audit(id, actor, before, detail(id, true));
    return true;
  }

  private void lock(long id) {
    if (db.queryForList("select id from worksites where id=:id for update", Map.of("id", id))
        .isEmpty()) throw new ApiException(404, "SITE_NOT_FOUND", "수용가를 찾을 수 없습니다.");
  }

  private void audit(long id, long actor, Map<String, Object> before, Map<String, Object> after) {
    audit(id, actor, before, after, false);
  }

  private void audit(
      long id,
      long actor,
      Map<String, Object> before,
      Map<String, Object> after,
      boolean conditionVisit) {
    try {
      db.update(
          "insert into worksite_edits(site_id,actor_id,before_value,after_value,closed_visit)"
              + " values(:id,:actor,:before::jsonb,:after::jsonb,:conditionVisit)",
          Map.of(
              "id",
              id,
              "actor",
              actor,
              "before",
              json.writeValueAsString(before),
              "after",
              json.writeValueAsString(after),
              "conditionVisit",
              conditionVisit));
    } catch (JsonProcessingException ex) {
      throw new IllegalStateException(ex);
    }
  }

  private static String text(Map<String, Object> row, String key) {
    return Objects.toString(row.get(key), "");
  }

  private static Map<String, Object> withActor(Map<String, Object> params, long actor) {
    var result = new HashMap<String, Object>(params);
    result.put("actor", actor);
    return result;
  }
}
