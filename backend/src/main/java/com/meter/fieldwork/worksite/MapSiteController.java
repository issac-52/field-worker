package com.meter.fieldwork.worksite;

import com.meter.fieldwork.global.ApiResult;
import java.util.Map;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.web.bind.annotation.*;

@RestController
public class MapSiteController {
  private static final String SURVEY_FILTER =
      """
      and (not :closedSurvey or (
        s.special_condition in ('HOPE','HOPE_REVISIT')
        and not exists(select 1 from inspections i where i.site_id=s.id and i.phase='END')
        and not %s))
      """
          .formatted(WorksiteService.START_COMPLETE);
  private final NamedParameterJdbcTemplate db;

  public MapSiteController(NamedParameterJdbcTemplate db) {
    this.db = db;
  }

  @GetMapping("/api/map-clusters")
  ApiResult<?> clusters(
      @RequestParam double south,
      @RequestParam double north,
      @RequestParam double west,
      @RequestParam double east,
      @RequestParam int zoom,
      @RequestParam(defaultValue = "false") boolean revisitOnly,
      @RequestParam(defaultValue = "false") boolean gradeThreeOnly,
      @RequestParam(defaultValue = "false") boolean closedSurvey) {
    if (!Double.isFinite(south)
        || !Double.isFinite(north)
        || !Double.isFinite(west)
        || !Double.isFinite(east)
        || south < -90
        || north > 90
        || west < -180
        || east > 180
        || south >= north
        || west >= east
        || zoom < 1
        || zoom > 22) throw new IllegalArgumentException("지도 영역을 확인하세요.");
    var clusters =
        db.queryForList(
            """
            select floor((longitude-:west)/:dx)::int as x, floor((latitude-:south)/:dy)::int as y,
              count(*) as count,avg(latitude) as latitude,avg(longitude) as longitude
            from worksites s where latitude between :south and :north and longitude between :west and :east
              and not(latitude=0 and longitude=0)
              and (not :revisitOnly or exists(select 1 from field_revisits r where r.site_id=s.id))
              and (not :gradeThreeOnly or s.map_grade_three)
            %s
            group by x,y order by x,y
            """
                .formatted(SURVEY_FILTER),
            Map.of(
                "south",
                south,
                "north",
                north,
                "west",
                west,
                "east",
                east,
                "dx",
                (east - west) / 6.0,
                "dy",
                (north - south) / 6.0,
                "revisitOnly",
                revisitOnly,
                "gradeThreeOnly",
                gradeThreeOnly,
                "closedSurvey",
                closedSurvey));
    long total = clusters.stream().mapToLong(row -> ((Number) row.get("count")).longValue()).sum();
    return ApiResult.ok(Map.of("clusters", clusters, "total", total));
  }

  @GetMapping("/api/map-sites")
  ApiResult<?> markers(
      @RequestParam double south,
      @RequestParam double north,
      @RequestParam double west,
      @RequestParam double east,
      @RequestParam int zoom,
      @RequestParam(defaultValue = "false") boolean revisitOnly,
      @RequestParam(defaultValue = "false") boolean gradeThreeOnly,
      @RequestParam(defaultValue = "false") boolean closedSurvey) {
    if (!Double.isFinite(south)
        || !Double.isFinite(north)
        || !Double.isFinite(west)
        || !Double.isFinite(east)
        || south < -90
        || north > 90
        || west < -180
        || east > 180
        || south >= north
        || west >= east
        || north - south > .1
        || east - west > .1
        || zoom < 15
        || zoom > 22) throw new IllegalArgumentException("지도를 더 확대해 주세요.");
    var items =
        db.queryForList(
            """
            select s.id,s.latitude,s.longitude,s.map_grade_three as "gradeThree",
                   s.map_grade_three_checked as "gradeThreeChecked",s.special_condition as "conditionCode",
                   case when :closedSurvey then
                     case when exists(select 1 from closed_survey_checks c where c.site_id=s.id) then 'DONE'
                          when exists(select 1 from photos p where p.site_id=s.id and p.slot='OVERVIEW') then 'FIRST_VISIT'
                          else 'PENDING' end
                   end as "closedSurveyStatus",
                   case when r.checked then 'CHECKED' when r.site_id is not null then 'PENDING' end as "revisitStatus",
              case when exists(select 1 from inspections i where i.site_id=s.id and i.phase='END') then 'DONE'
                   when exists(select 1 from inspections i where i.site_id=s.id and i.phase='START') and %s then 'IN_PROGRESS'
                   else 'TODO' end as status
            from worksites s left join field_revisits r on r.site_id=s.id
            where s.latitude between :south and :north and s.longitude between :west and :east
              and not (s.latitude=0 and s.longitude=0)
              and (not :revisitOnly or r.site_id is not null)
              and (not :gradeThreeOnly or s.map_grade_three)
            %s
            order by s.id limit 501
            """
                .formatted(WorksiteService.HAS_START_PHOTOS, SURVEY_FILTER),
            Map.of(
                "south",
                south,
                "north",
                north,
                "west",
                west,
                "east",
                east,
                "revisitOnly",
                revisitOnly,
                "gradeThreeOnly",
                gradeThreeOnly,
                "closedSurvey",
                closedSurvey));
    // Never silently display an arbitrary partial selection in dense regions.
    boolean truncated = items.size() > 500;
    return ApiResult.ok(
        Map.of("items", truncated ? java.util.List.of() : items, "truncated", truncated));
  }
}
