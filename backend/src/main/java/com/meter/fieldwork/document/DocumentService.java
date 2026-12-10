package com.meter.fieldwork.document;

import com.fasterxml.jackson.databind.*;
import com.meter.fieldwork.global.ApiException;
import com.meter.fieldwork.inspection.InspectionRules.Phase;
import com.meter.fieldwork.photo.ObjectStorage;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.zip.*;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class DocumentService {
  private final JdbcTemplate db;
  private final ObjectStorage storage;
  private final ObjectMapper json;
  private final HwpxCardRenderer renderer;
  private final TransactionTemplate tx;
  private final DocumentBatchSettings settings;

  public DocumentService(
      JdbcTemplate db,
      ObjectStorage storage,
      ObjectMapper json,
      HwpxCardRenderer renderer,
      org.springframework.transaction.PlatformTransactionManager manager) {
    this(db, storage, json, renderer, manager, DocumentBatchSettings.defaults());
  }

  @org.springframework.beans.factory.annotation.Autowired
  public DocumentService(
      JdbcTemplate db,
      ObjectStorage storage,
      ObjectMapper json,
      HwpxCardRenderer renderer,
      org.springframework.transaction.PlatformTransactionManager manager,
      DocumentBatchSettings settings) {
    this.settings = settings;
    this.db = db;
    this.storage = storage;
    this.json = json;
    this.renderer = renderer;
    this.tx = new TransactionTemplate(manager);
  }

  public record Request(
      Long siteId,
      String middleBlock,
      String smallBlock,
      String title,
      boolean groupedByBlock,
      LocalDate workDate,
      Phase inspectionPhase) {
    public Request(
        Long siteId, String middleBlock, String smallBlock, String title, boolean groupedByBlock) {
      this(siteId, middleBlock, smallBlock, title, groupedByBlock, null, null);
    }

    public Request(Long siteId, String middleBlock, String smallBlock, String title) {
      this(siteId, middleBlock, smallBlock, title, false);
    }
  }

  public UUID create(Request request, long actor) {
    String title = Objects.toString(request.title(), "").strip();
    if (title.isBlank() || title.length() > 100)
      throw new IllegalArgumentException("문서 제목은 1~100자로 입력하세요.");
    if (request.inspectionPhase() != null && request.workDate() == null)
      throw new IllegalArgumentException("검침일을 선택하세요.");
    return tx.execute(
        status -> {
          db.execute("select pg_advisory_xact_lock(4285101)");
          if (db.queryForObject(
                  "select count(*) from document_jobs where status in ('QUEUED','RUNNING') and"
                      + " expires_at>now()",
                  Integer.class)
              >= 3)
            throw new ApiException(409, "EXPORT_BUSY", "문서 생성 요청이 많습니다. 진행 중인 작업 완료 후 다시 시도하세요.");
          var args = new ArrayList<Object>();
          String where = "true";
          if (request.siteId() != null) {
            where += " and id=?";
            args.add(request.siteId());
          }
          if (request.middleBlock() != null && !request.middleBlock().isBlank()) {
            where += " and middle_block=?";
            args.add(request.middleBlock());
          }
          if (request.smallBlock() != null && !request.smallBlock().isBlank()) {
            where += " and small_block=?";
            args.add(request.smallBlock());
          }
          if (request.workDate() != null) {
            where +=
                " and exists(select 1 from inspections i where i.site_id=worksites.id and"
                    + " i.inspection_date=?";
            args.add(request.workDate());
            if (request.inspectionPhase() != null) {
              where += " and i.phase=?";
              args.add(request.inspectionPhase().name());
            }
            where += ")";
          }
          var sites =
              db.queryForList(
                  "select id, middle_block, small_block from worksites where "
                      + where
                      + (request.groupedByBlock()
                          ? " order by middle_block,small_block,id"
                          : " order by id")
                      + " limit 50001",
                  args.toArray());
          if (sites.isEmpty()) throw new ApiException(400, "EMPTY_EXPORT", "선택한 조건에 수용가가 없습니다.");
          if (sites.size() > 50000)
            throw new ApiException(400, "EXPORT_LIMIT", "블록을 나누어 50,000건 이하로 요청하세요.");
          UUID id = UUID.randomUUID();
          db.update(
              "insert into document_jobs(id,created_by,title,total,grouped_by_block)"
                  + " values(?,?,?,?,?)",
              id,
              actor,
              title,
              sites.size(),
              request.groupedByBlock());
          var rows = new ArrayList<Object[]>();
          List<String> previous = null;
          String filename = null;
          int group = 0;
          for (var site : sites) {
            if (request.groupedByBlock()) {
              var key =
                  Arrays.asList(
                      (String) site.get("middle_block"), (String) site.get("small_block"));
              if (!key.equals(previous)) {
                previous = key;
                filename =
                    (++group) + "-" + fileLabel(key.get(0)) + "-" + fileLabel(key.get(1)) + ".hwpx";
              }
            }
            rows.add(new Object[] {id, rows.size() + 1, site.get("id"), filename});
          }
          db.batchUpdate(
              "insert into document_job_items(job_id,ordinal,site_id,block_file) values(?,?,?,?)",
              rows);
          return id;
        });
  }

  private static String fileLabel(String value) {
    if (value == null || value.isBlank()) return "미기재";
    String clean = value.strip().replaceAll("[^\\p{L}\\p{N} _.-]", "_");
    return clean.substring(
        0, clean.offsetByCodePoints(0, Math.min(26, clean.codePointCount(0, clean.length()))));
  }

  public void cancel(UUID id, long actor) {
    job(id, actor);
    int changed =
        db.update(
            "update document_jobs set status='CANCELLED',error=null where id=? and status in"
                + " ('QUEUED','RUNNING') and not delete_requested",
            id);
    if (changed == 0 && !"CANCELLED".equals(job(id, actor).get("status")))
      throw new ApiException(409, "EXPORT_NOT_RUNNING", "이미 완료된 작업은 결과 삭제를 이용하세요.");
  }

  public void requestDelete(UUID id, long actor) {
    job(id, actor);
    db.update(
        "update document_jobs set delete_requested=true,status='CANCELLED',error=null where id=?",
        id);
  }

  private boolean cancelled(UUID id) {
    return db.queryForObject(
            "select count(*) from document_jobs where id=? and status in ('QUEUED','RUNNING') and"
                + " not delete_requested",
            Integer.class,
            id)
        == 0;
  }

  public void removeForSites(List<Long> ids) {
    if (ids.isEmpty()) return;
    if (!db.queryForObject("select pg_try_advisory_xact_lock(4285102)", Boolean.class))
      throw new ApiException(409, "DOCUMENT_BUSY", "문서 작업 처리 중입니다. 잠시 후 다시 시도하세요.");
    new org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate(db)
        .update(
            "update document_jobs set delete_requested=true,status='CANCELLED' where id in (select"
                + " job_id from document_job_items where site_id in (:ids))",
            Map.of("ids", ids));
    purgeRequestedJobs();
    var named = new org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate(db);
    var keys =
        named.queryForList(
            "select object_key from document_cache where site_id in (:ids)",
            Map.of("ids", ids),
            String.class);
    named.update("delete from document_cache where site_id in (:ids)", Map.of("ids", ids));
    retireArtifacts(keys);
  }

  private void retireArtifacts(List<String> keys) {
    var named = new org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate(db);
    for (int start = 0; start < keys.size(); start += 500) {
      var args = Map.of("keys", keys.subList(start, Math.min(start + 500, keys.size())));
      String unused =
          "object_key in (:keys) and not exists(select 1 from document_cache c where"
              + " c.object_key=a.object_key) and not exists(select 1 from document_parts p where"
              + " p.object_key=a.object_key)";
      named.update(
          "insert into photo_deletions(object_key) select object_key from document_artifacts a"
              + " where "
              + unused
              + " on conflict do nothing",
          args);
      named.update("delete from document_artifacts a where " + unused, args);
    }
  }

  private void purgeRequestedJobs() {
    for (UUID id :
        db.queryForList("select id from document_jobs where delete_requested", UUID.class)) {
      tx.executeWithoutResult(
          status -> {
            var keys =
                new ArrayList<>(
                    db.queryForList(
                        "select object_key from document_parts where job_id=?", String.class, id));
            String unshared =
                "site_id in (select site_id from document_job_items where job_id=?) and not"
                    + " exists(select 1 from document_job_items i join document_jobs j on"
                    + " j.id=i.job_id where i.site_id=document_cache.site_id and j.id<>? and not"
                    + " j.delete_requested and j.expires_at>now())";
            keys.addAll(
                db.queryForList(
                    "select object_key from document_cache where " + unshared,
                    String.class,
                    id,
                    id));
            db.update("delete from document_cache where " + unshared, id, id);
            db.update("delete from document_jobs where id=?", id);
            retireArtifacts(keys);
          });
    }
  }

  public List<Map<String, Object>> list(long actor) {
    return db.queryForList(
        "select id,title,grouped_by_block as \"groupedByBlock\",case when delete_requested then"
            + " 'DELETING' else status end as status,total,completed,error,created_at as"
            + " \"createdAt\",expires_at as \"expiresAt\" from document_jobs where created_by=? and"
            + " expires_at>now() order by created_at desc limit 20",
        actor);
  }

  private Map<String, Object> job(UUID id, long actor) {
    var rows =
        db.queryForList(
            "select * from document_jobs where id=? and created_by=? and expires_at>now()",
            id,
            actor);
    if (rows.isEmpty())
      throw new ApiException(404, "EXPORT_NOT_FOUND", "문서 작업이 없거나 보관 기간이 만료됐습니다.");
    return rows.getFirst();
  }

  public Map<String, Object> status(UUID id, long actor) {
    var job = job(id, actor);
    return Map.of(
        "id",
        id,
        "status",
        Boolean.TRUE.equals(job.get("delete_requested")) ? "DELETING" : job.get("status"),
        "title",
        job.get("title"),
        "total",
        job.get("total"),
        "completed",
        job.get("completed"),
        "error",
        Objects.toString(job.get("error"), ""),
        "groupedByBlock",
        job.get("grouped_by_block"),
        "parts",
        db.queryForList(
            "select part,first_ordinal as \"firstOrdinal\",last_ordinal as \"lastOrdinal\" from"
                + " document_parts where job_id=? order by part",
            id));
  }

  private static final String SNAPSHOT =
"""
jsonb_build_object('site',to_jsonb(s) - 'map_grade_three_checked',
            'inspections',coalesce((select jsonb_agg(to_jsonb(i) order by phase) from inspections i where i.site_id=s.id),'[]'::jsonb),
            'photos',coalesce((select jsonb_agg(to_jsonb(p) order by slot) from photos p where p.site_id=s.id and slot in ('OVERVIEW','START_CLOSEUP','END_CLOSEUP','EXTRA_1','EXTRA_2')),'[]'::jsonb))::text
""";

  JsonNode snapshot(long id) throws Exception {
    return json.readTree(
        db.queryForObject(
            "select " + SNAPSHOT + " from worksites s where s.id=?", String.class, id));
  }

  public void checkWholeDownload(UUID id, long actor) {
    var job = job(id, actor);
    if (!"READY".equals(job.get("status")))
      throw new ApiException(409, "EXPORT_NOT_READY", "전체 문서 생성이 끝난 후 다운로드하세요.");
    var coverage =
        db.queryForMap(
            "select coalesce(sum(last_ordinal-first_ordinal+1),0) as total, count(*) filter(where"
                + " a.expires_at<=now()) as expired from document_parts p join document_artifacts a"
                + " using(object_key) where job_id=?",
            id);
    if (((Number) coverage.get("total")).intValue() != ((Number) job.get("total")).intValue()
        || ((Number) coverage.get("expired")).intValue() > 0)
      throw new ApiException(410, "EXPORT_EXPIRED", "파일이 만료됐습니다. 다시 생성해 주세요.");
    // One cursor query validates all sources without one DB round trip per document.
    tx.executeWithoutResult(
        status ->
            db.query(
                connection -> {
                  var statement =
                      connection.prepareStatement(
                          "select j.fingerprint,"
                              + SNAPSHOT
                              + " as snapshot from document_job_items j join worksites s on"
                              + " s.id=j.site_id where j.job_id=? order by j.ordinal");
                  statement.setObject(1, id);
                  statement.setFetchSize(200);
                  return statement;
                },
                (org.springframework.jdbc.core.RowCallbackHandler)
                    row -> {
                      try {
                        if (!fingerprint(
                                json.readTree(row.getString("snapshot")), (String) job.get("title"))
                            .equals(row.getString("fingerprint")))
                          throw new ApiException(
                              409, "EXPORT_STALE", "사진 또는 수용가 정보가 변경됐습니다. 문서 생성을 다시 요청하세요.");
                      } catch (ApiException ex) {
                        throw ex;
                      } catch (Exception ex) {
                        throw new IllegalStateException("Document validation failed", ex);
                      }
                    }));
  }

  public void writeWholeZip(UUID id, long actor, OutputStream output) throws IOException {
    checkWholeDownload(id, actor);
    var parts =
        db.queryForList(
            "select object_key from document_parts where job_id=? order by part", String.class, id);
    // Flatten the existing batches: the final ZIP contains HWPX files, not nested ZIPs.
    try (var zip = new ZipOutputStream(output)) {
      zip.setLevel(settings.zipCompressionLevel());
      var groups =
          db.queryForList(
              "select block_file from document_job_items where job_id=? and block_file is not null"
                  + " order by ordinal",
              String.class,
              id);
      String previous = null;
      BlockBook book = null;
      int ordinal = 0;
      try {
        for (String key : parts) {
          try (var input = new ZipInputStream(new ByteArrayInputStream(storage.get(key)))) {
            for (ZipEntry entry; (entry = input.getNextEntry()) != null; ) {
              if (!entry.getName().matches("site-[0-9]+\\.hwpx"))
                throw new IOException("Invalid document entry");
              if (!groups.isEmpty()) {
                String filename = groups.get(ordinal++);
                if (!filename.equals(previous)) {
                  if (book != null) book.close();
                  zip.putNextEntry(new ZipEntry(filename));
                  book = new BlockBook(zip);
                  previous = filename;
                }
                book.append(input.readAllBytes());
                continue;
              }
              zip.putNextEntry(new ZipEntry(entry.getName()));
              input.transferTo(zip);
              zip.closeEntry();
            }
          }
          zip.flush();
          output.flush();
        }
      } finally {
        if (book != null) book.close();
      }
      zip.finish();
      zip.flush();
    }
  }

  String fingerprint(JsonNode node, String title) throws Exception {
    return HexFormat.of()
        .formatHex(
            MessageDigest.getInstance("SHA-256")
                .digest(
                    (HwpxCardRenderer.VERSION + "\n" + title + "\n" + node.toString())
                        .getBytes(StandardCharsets.UTF_8)));
  }

  private String artifact(byte[] bytes, String contentType) {
    String key = UUID.randomUUID().toString();
    db.update("insert into document_artifacts(object_key) values(?)", key);
    storage.put(key, bytes, contentType);
    return key;
  }

  private byte[] card(
      long site, JsonNode snapshot, String title, String fingerprint, BatchMetrics metrics)
      throws Exception {
    var cached =
        db.queryForList(
            "select c.object_key from document_cache c join document_artifacts a using(object_key)"
                + " where site_id=? and fingerprint=? and expires_at>now()",
            String.class,
            site,
            fingerprint);
    if (!cached.isEmpty()) {
      try {
        long started = System.nanoTime();
        try {
          byte[] bytes = storage.get(cached.getFirst());
          metrics.cacheHits.incrementAndGet();
          return bytes;
        } finally {
          metrics.readNanos.addAndGet(System.nanoTime() - started);
        }
      } catch (RuntimeException ex) {
        db.update(
            "delete from document_cache where site_id=? and fingerprint=?", site, fingerprint);
      }
    }
    var photos = new HashMap<String, byte[]>();
    for (var photo : snapshot.path("photos")) {
      long started = System.nanoTime();
      try {
        photos.put(photo.path("slot").asText(), storage.get(photo.path("object_key").asText()));
        metrics.photoReads.incrementAndGet();
      } finally {
        metrics.readNanos.addAndGet(System.nanoTime() - started);
      }
    }
    byte[] result;
    long started = System.nanoTime();
    try {
      result = renderer.render(snapshot, title, photos);
      metrics.generated.incrementAndGet();
    } finally {
      metrics.renderNanos.addAndGet(System.nanoTime() - started);
    }
    String key;
    started = System.nanoTime();
    try {
      key = artifact(result, "application/hwp+zip");
    } finally {
      metrics.uploadNanos.addAndGet(System.nanoTime() - started);
    }
    db.update(
        "insert into document_cache(site_id,fingerprint,object_key) values(?,?,?) on"
            + " conflict(site_id,fingerprint) do update set object_key=excluded.object_key",
        site,
        fingerprint,
        key);
    return result;
  }

  public byte[] download(UUID id, int part, long actor) {
    var job = job(id, actor);
    if (Boolean.TRUE.equals(job.get("delete_requested")))
      throw new ApiException(409, "EXPORT_DELETING", "결과 삭제 중입니다.");
    var parts =
        db.queryForList(
            "select p.* from document_parts p join document_artifacts a using(object_key) where"
                + " job_id=? and part=? and expires_at>now()",
            id,
            part);
    if (parts.isEmpty()) throw new ApiException(404, "EXPORT_NOT_READY", "아직 생성되지 않았거나 만료된 파일입니다.");
    var p = parts.getFirst();
    try {
      for (var item :
          db.queryForList(
              "select site_id,fingerprint from document_job_items where job_id=? and ordinal"
                  + " between ? and ? order by ordinal",
              id,
              p.get("first_ordinal"),
              p.get("last_ordinal"))) {
        String current =
            fingerprint(
                snapshot(((Number) item.get("site_id")).longValue()), (String) job.get("title"));
        if (!current.equals(item.get("fingerprint")))
          throw new ApiException(409, "EXPORT_STALE", "사진 또는 수용가 정보가 변경됐습니다. 문서 생성을 다시 요청하세요.");
      }
      return storage.get((String) p.get("object_key"));
    } catch (ApiException ex) {
      throw ex;
    } catch (Exception ex) {
      throw new ApiException(503, "EXPORT_UNAVAILABLE", "문서를 읽지 못했습니다. 잠시 후 다시 시도하세요.");
    }
  }

  // A database session lock serializes generation/cleanup across process restarts and instances.
  public boolean tick() {
    return tick(true);
  }

  public void maintain() {
    tick(false);
  }

  private boolean tick(boolean generate) {
    return db.execute(
        (ConnectionCallback<Boolean>)
            connection -> {
              try (var statement = connection.createStatement();
                  var result = statement.executeQuery("select pg_try_advisory_lock(4285102)")) {
                result.next();
                if (!result.getBoolean(1)) return false;
              }
              try {
                purgeRequestedJobs();
                cleanup();
                if (!generate) return false;
                var jobs =
                    db.queryForList(
                        "select * from document_jobs where status in ('QUEUED','RUNNING') and"
                            + " expires_at>now() order by created_at limit 1");
                if (!jobs.isEmpty()) {
                  process(jobs.getFirst());
                  return true;
                }
                return false;
              } finally {
                try (var statement = connection.createStatement()) {
                  statement.execute("select pg_advisory_unlock(4285102)");
                }
              }
            });
  }

  private record Card(
      long ordinal, long site, JsonNode snapshot, String fingerprint, byte[] bytes) {}

  private static final class BatchMetrics {
    final AtomicLong generated = new AtomicLong(),
        cacheHits = new AtomicLong(),
        photoReads = new AtomicLong(),
        readNanos = new AtomicLong(),
        renderNanos = new AtomicLong(),
        uploadNanos = new AtomicLong();
  }

  private Card prepare(Map<String, Object> row, String title, BatchMetrics metrics)
      throws Exception {
    long site = ((Number) row.get("site_id")).longValue();
    JsonNode snap = snapshot(site);
    String hash = fingerprint(snap, title);
    return new Card(
        ((Number) row.get("ordinal")).longValue(),
        site,
        snap,
        hash,
        card(site, snap, title, hash, metrics));
  }

  private void process(Map<String, Object> job) {
    UUID id = (UUID) job.get("id");
    String title = (String) job.get("title");
    int completed = ((Number) job.get("completed")).intValue();
    if (db.update(
            "update document_jobs set status='RUNNING',error=null where id=? and status in"
                + " ('QUEUED','RUNNING') and not delete_requested",
            id)
        == 0) return;
    long batchStarted = System.nanoTime();
    var metrics = new BatchMetrics();
    long zipNanos = 0;
    try {
      var candidates =
          db.queryForList(
              "select ordinal,site_id from document_job_items where job_id=? and ordinal>? order by"
                  + " ordinal limit ?",
              id,
              completed,
              settings.batchSize());
      var out = new ByteArrayOutputStream();
      int last = completed;
      // Keep at most parallelism cards in flight. Never queue an entire 1000-row batch.
      try (var executor = Executors.newFixedThreadPool(settings.parallelism());
          var zip = new ZipOutputStream(out)) {
        zip.setLevel(settings.zipCompressionLevel());
        var pending = new ArrayDeque<Future<Card>>();
        int next = 0;
        for (; next < Math.min(settings.parallelism(), candidates.size()); next++) {
          var row = candidates.get(next);
          pending.add(executor.submit(() -> prepare(row, title, metrics)));
        }
        try {
          while (!pending.isEmpty()) {
            if (cancelled(id)) return;
            Card card = pending.removeFirst().get();
            if (cancelled(id)) return;
            if (!card.fingerprint().equals(fingerprint(snapshot(card.site()), title)))
              throw new IllegalStateException("Source changed");
            long zipped = System.nanoTime();
            zip.putNextEntry(new ZipEntry("site-" + card.site() + ".hwpx"));
            zip.write(card.bytes());
            zip.closeEntry();
            zipNanos += System.nanoTime() - zipped;
            last = (int) card.ordinal();
            db.update(
                "update document_job_items set fingerprint=? where job_id=? and ordinal=?",
                card.fingerprint(),
                id,
                last);
            if (out.size() >= 16 * 1024 * 1024) break;
            if (next < candidates.size()) {
              var row = candidates.get(next++);
              pending.add(executor.submit(() -> prepare(row, title, metrics)));
            }
          }
        } finally {
          // Executor.close waits for a running storage/render operation before releasing the
          // global generation lock. Cleanup must never race late writes from cancelled work.
          pending.forEach(future -> future.cancel(false));
        }
      }
      if (cancelled(id)) return;
      if (last == completed) throw new IllegalStateException("Empty job");
      long uploading = System.nanoTime();
      String key;
      try {
        key = artifact(out.toByteArray(), "application/zip");
      } finally {
        metrics.uploadNanos.addAndGet(System.nanoTime() - uploading);
      }
      int end = last;
      boolean published =
          tx.execute(
              status -> {
                String state =
                    db.queryForObject(
                        "select status from document_jobs where id=? for update", String.class, id);
                if ("CANCELLED".equals(state)) return false;
                int part =
                    db.queryForObject(
                        "select coalesce(max(part),0)+1 from document_parts where job_id=?",
                        Integer.class,
                        id);
                db.update(
                    "insert into document_parts(job_id,part,object_key,first_ordinal,last_ordinal)"
                        + " values(?,?,?,?,?)",
                    id,
                    part,
                    key,
                    completed + 1,
                    end);
                db.update(
                    "update document_jobs set completed=?,status=case when total=? then 'READY'"
                        + " else 'QUEUED' end where id=?",
                    end,
                    end,
                    id);
                return true;
              });
      org.slf4j.LoggerFactory.getLogger(DocumentService.class)
          .info(
              "HWPX batch job={} completed={} generated={} cacheHits={} photoReads={} elapsedMs={}"
                  + " renderWorkerMs={} readWorkerMs={} uploadWorkerMs={} zipMs={} zipBytes={}"
                  + " parallelism={} batchLimit={}",
              id,
              end - completed,
              metrics.generated.get(),
              metrics.cacheHits.get(),
              metrics.photoReads.get(),
              (System.nanoTime() - batchStarted) / 1_000_000,
              metrics.renderNanos.get() / 1_000_000,
              metrics.readNanos.get() / 1_000_000,
              metrics.uploadNanos.get() / 1_000_000,
              zipNanos / 1_000_000,
              out.size(),
              settings.parallelism(),
              settings.batchSize());
      if (!published)
        tx.executeWithoutResult(
            status -> {
              db.update(
                  "insert into photo_deletions(object_key) values(?) on conflict do nothing", key);
              db.update("delete from document_artifacts where object_key=?", key);
            });
    } catch (Exception ex) {
      db.update(
          "update document_jobs set status='FAILED',error=? where id=? and status in"
              + " ('QUEUED','RUNNING')",
          "문서 생성 중 오류가 발생했습니다. 사진/정보 변경 또는 저장소 연결을 확인하고 다시 요청하세요.",
          id);
      org.slf4j.LoggerFactory.getLogger(DocumentService.class)
          .warn("HWPX export failed for job {} ({})", id, ex.getClass().getSimpleName());
    }
  }

  private void cleanup() {
    tx.executeWithoutResult(
        status -> {
          db.update("delete from document_jobs where expires_at<=now()");
          db.update(
              "delete from document_cache where object_key in (select object_key from"
                  + " document_artifacts where expires_at<=now())");
          db.update(
              "delete from document_parts where object_key in (select object_key from"
                  + " document_artifacts where expires_at<=now())");
          db.update(
              "insert into photo_deletions(object_key) select object_key from document_artifacts"
                  + " where expires_at<=now() on conflict do nothing");
          db.update("delete from document_artifacts where expires_at<=now()");
        });
  }
}
