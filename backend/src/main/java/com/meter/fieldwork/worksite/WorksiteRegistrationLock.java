package com.meter.fieldwork.worksite;

import org.springframework.jdbc.core.JdbcTemplate;

/** Serializes site registration and address fills without blocking ordinary site reads/writes. */
public final class WorksiteRegistrationLock {
  private WorksiteRegistrationLock() {}

  public static void acquire(JdbcTemplate db) {
    db.execute("select pg_advisory_xact_lock(4285103)");
  }
}
