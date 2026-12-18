import { describe, it, expect, afterEach, vi } from 'vitest';

import { validViewport, validMapArea } from '../src/lib/mapViewport';
import { mapMarker, mapMarkerForStatus } from '../src/lib/mapMarker';
import { watchCurrentLocation } from '../src/lib/currentLocation';
import { seedSites } from '../src/mocks/data';
import { hasCoordinates } from '../src/lib/coordinates';

afterEach(() => {
  vi.clearAllTimers();
  vi.useRealTimers();
  vi.unstubAllGlobals();
  vi.restoreAllMocks();
  vi.resetModules();
});
describe('map without network', () => {
  it('validates coordinates and geolocation lifecycle', () => {
    expect(!hasCoordinates({ latitude: null, longitude: null })).toBeTruthy();
    expect(!hasCoordinates({ latitude: 0, longitude: 0 })).toBeTruthy();
    expect(!hasCoordinates({ latitude: Infinity, longitude: 10 })).toBeTruthy();
    expect(!hasCoordinates({ latitude: 91, longitude: 10 })).toBeTruthy();
    let geoSuccess: PositionCallback | undefined;
    let geoError: PositionErrorCallback | null | undefined;
    let geoOptions: PositionOptions | undefined;
    let cleared: number | undefined;
    let received = 0;
    let message = '';
    const geo = {
      watchPosition(
        success: PositionCallback,
        error?: PositionErrorCallback | null,
        options?: PositionOptions,
      ) {
        geoSuccess = success;
        geoError = error;
        geoOptions = options;
        return 7;
      },
      clearWatch(id: number) {
        cleared = id;
      },
    };
    const stop = watchCurrentLocation(
      geo,
      true,
      () => received++,
      (value) => {
        message = value;
      },
    );
    const testPosition = {
      coords: { latitude: seedSites[0].latitude, longitude: seedSites[0].longitude, accuracy: 10 },
    } as GeolocationPosition;
    geoSuccess!(testPosition);
    expect(received).toBe(1);
    expect(geoOptions?.enableHighAccuracy).toBe(true);
    expect(geoOptions?.timeout).toBe(10000);
    geoError!({ code: 1 } as GeolocationPositionError);
    expect(message.includes('권한')).toBeTruthy();
    geoError!({ code: 3 } as GeolocationPositionError);
    expect(message.includes('초과')).toBeTruthy();
    stop();
    expect(cleared).toBe(7);
    geoSuccess!(testPosition);
    expect(received).toBe(1);
    watchCurrentLocation(
      undefined,
      true,
      () => {},
      (value) => {
        message = value;
      },
    )();
    expect(message.includes('지원하지')).toBeTruthy();
    watchCurrentLocation(
      geo,
      false,
      () => {},
      (value) => {
        message = value;
      },
    )();
    expect(message.includes('HTTPS')).toBeTruthy();
  });
  it('renders the three inspection states', () => {
    const started = {
      inspections: {
        START: {
          date: '2026-11-01',
          reading: 1,
          workerId: 11,
          workerName: '가상 작업자',
          recordedAt: '2026-11-01',
        },
      },
    };
    for (const [code, label] of [
      ['HOPE', '호폐'],
      ['HOPE_REVISIT', '호폐 재방문'],
      ['LOCATION_UNKNOWN', '위치불명'],
      ['SURVEY_EXCLUDED', '조사제외'],
    ]) {
      const marker = mapMarkerForStatus('DONE', code);
      expect(marker.label).toBe(label);
      expect(marker.content).toContain('data-condition="' + code + '"');
    }
    expect(mapMarker(started).label).toBe('미처리');
    const overview = { slot: 'OVERVIEW' as const, url: '/overview' };
    expect(mapMarker({ ...started, photos: [overview] }).label).toBe('미처리');
    const complete = {
      ...started,
      photos: [overview, { slot: 'START_CLOSEUP' as const, url: '/close' }],
    };
    expect(mapMarker(complete).label).toBe('시작검침완료');
    expect(mapMarker(complete).content.includes('inspection-marker started')).toBeTruthy();
    expect(mapMarker({ inspections: {} }).label).toBe('미처리');
    expect(mapMarker(seedSites[0]).label).toBe('검침완료');
    expect(mapMarker({ inspections: {} }).zIndex > mapMarker(complete).zIndex).toBeTruthy();
    expect(!mapMarker(complete).content.includes('<b ')).toBeTruthy();
  });
  it('distinguishes closed revisits even when a different marker takes priority', () => {
    for (const stage of ['PENDING', 'FIRST_VISIT', 'DONE'] as const) {
      const visit = mapMarkerForStatus('TODO', 'HOPE', false, false, null, stage);
      const repeat = mapMarkerForStatus('TODO', 'HOPE_REVISIT', false, false, null, stage);
      expect(repeat.label).toBe(visit.label.replace('호폐', '호폐 재방문'));
      expect(repeat.content).toContain('data-condition="HOPE_REVISIT"');
      expect(visit.content).not.toContain('HOPE_REVISIT');
    }
    expect(mapMarkerForStatus('TODO', 'HOPE_REVISIT', false, false, 'PENDING').content).toContain(
      'data-condition="HOPE_REVISIT"',
    );
  });
  it('prioritizes the closed survey stage over grades and revisit markers', () => {
    const first = mapMarkerForStatus('TODO', 'HOPE', true, true, 'CHECKED', 'FIRST_VISIT');
    expect(first.content).toContain('survey-first');
    expect(first.label).toContain('1차 방문');
    const done = mapMarkerForStatus('TODO', 'HOPE_REVISIT', true, false, 'PENDING', 'DONE');
    expect(done.content).toContain('survey-done');
    expect(done.label).toContain('조사 완료');
    expect(mapMarkerForStatus('TODO', 'HOPE', false, false, null, 'PENDING').content).toContain(
      'survey-pending',
    );
  });
  it('shows field revisit independently of inspection and grade-three completion', () => {
    const started = mapMarkerForStatus('IN_PROGRESS', undefined, true, true, 'PENDING');
    expect(started.label).toBe('현장재방문 · 시작검침완료');
    expect(started.content).toContain('field-revisit');
    expect(started.content).not.toContain('★');
    const checked = mapMarkerForStatus('DONE', undefined, true, true, 'CHECKED');
    expect(checked.label).toBe('현장재방문 체크완료 · 검침완료');
    expect(checked.content).toContain('field-revisit-checked');
    expect(checked.content).toContain('✓');
  });
  it('lets the user choose which marker wins when grade three and field revisit overlap', () => {
    const star = (status: 'TODO' | 'IN_PROGRESS' | 'DONE', revisit: 'PENDING' | 'CHECKED') =>
      mapMarkerForStatus(status, undefined, true, false, revisit, null, 'grade');
    expect(mapMarkerForStatus('TODO', undefined, true, false, 'PENDING').label).toBe(
      '현장재방문 · 미처리',
    );
    expect(star('TODO', 'PENDING').label).toBe('3등급 · 현장재방문 · 미처리');
    expect(star('TODO', 'PENDING').content).toContain('★');
    expect(star('TODO', 'PENDING').content).not.toContain('field-revisit');
    // Start reading done but the revisit is still pending: the star stays.
    expect(star('IN_PROGRESS', 'PENDING').label).toBe('3등급 · 현장재방문 · 시작검침완료');
    expect(star('IN_PROGRESS', 'PENDING').content).toContain('started grade-three');
    expect(
      mapMarkerForStatus('IN_PROGRESS', undefined, true, true, 'PENDING', null, 'grade').content,
    ).toContain('grade-three-checked');
    // A checked revisit keeps its completed marker whatever the priority.
    for (const status of ['TODO', 'IN_PROGRESS', 'DONE'] as const)
      expect(star(status, 'CHECKED')).toEqual(
        mapMarkerForStatus(status, undefined, true, false, 'CHECKED'),
      );
    expect(star('IN_PROGRESS', 'CHECKED').content).toContain('field-revisit-checked');
    // Finished sites and sites that are not 3등급 are unaffected.
    expect(star('DONE', 'PENDING')).toEqual(
      mapMarkerForStatus('DONE', undefined, true, false, 'PENDING'),
    );
    expect(
      mapMarkerForStatus('IN_PROGRESS', undefined, false, false, 'PENDING', null, 'grade'),
    ).toEqual(mapMarkerForStatus('IN_PROGRESS', undefined, false, false, 'PENDING'));
    // Without a revisit the star is still limited to unprocessed sites.
    expect(
      mapMarkerForStatus('IN_PROGRESS', undefined, true, false, undefined, null, 'grade').label,
    ).toBe('시작검침완료');
    expect(
      mapMarkerForStatus('TODO', 'HOPE', true, false, 'PENDING', 'FIRST_VISIT', 'grade').content,
    ).toContain('survey-first');
  });
  it('handles SDK deduplication, failures and retries', async () => {
    vi.resetModules();
    vi.useFakeTimers();
    const { loadNaverMaps, MAP_AUTH_ERROR } = await import('../src/lib/naverMaps');
    // No network: this fake document captures scripts and invokes SDK outcomes explicitly.
    type FakeScript = {
      dataset: Record<string, string>;
      src: string;
      async: boolean;
      onerror: (() => void) | null;
      onload: (() => void) | null;
      remove(): void;
    };
    const scripts: FakeScript[] = [];
    const fakeWindow = new EventTarget() as EventTarget & {
      navermap_authFailure: () => void;
      naver: { maps: { Map: new () => object } };
      [key: `__fieldMapReady${number}`]: () => void;
    };
    vi.stubGlobal('window', fakeWindow);
    vi.stubGlobal('document', {
      createElement: (): FakeScript => ({
        dataset: {},
        src: '',
        async: false,
        onerror: null,
        onload: null,
        remove() {
          const index = scripts.indexOf(this);
          if (index >= 0) scripts.splice(index, 1);
        },
      }),
      querySelectorAll: () => [...scripts],
      head: {
        appendChild(script: FakeScript) {
          scripts.push(script);
        },
      },
    });
    const key = '__UNIT_TEST_NO_NETWORK__';
    await expect(loadNaverMaps('')).rejects.toThrow(/VITE_NAVER_MAP_CLIENT_ID/);
    expect(scripts.length).toBe(0);
    const first = loadNaverMaps(key);
    expect(first).toBe(loadNaverMaps(key));
    expect(scripts.length).toBe(1);
    expect(new URL(scripts[0].src).searchParams.get('ncpKeyId')).toBe(key);
    const networkFailure = expect(first).rejects.toThrow(/내려받지/);
    scripts[0].onerror!();
    await networkFailure;
    expect(scripts.length).toBe(0);
    const timeout = expect(loadNaverMaps(key, 5)).rejects.toThrow(/초과/);
    await vi.advanceTimersByTimeAsync(5);
    await timeout;
    expect(scripts.length).toBe(0);
    const authFailure = loadNaverMaps(key);
    const denied = expect(authFailure).rejects.toThrow(/인증/);
    fakeWindow.navermap_authFailure();
    await denied;
    expect(scripts.length).toBe(0);
    const retry = loadNaverMaps(key);
    fakeWindow[
      new URL(scripts[0].src).searchParams.get('callback')! as `__fieldMapReady${number}`
    ]();
    fakeWindow.naver = { maps: { Map: class {} } };
    await vi.advanceTimersByTimeAsync(50);
    expect(await retry).toBe(fakeWindow.naver.maps);
    await loadNaverMaps(key);
    expect(scripts.length).toBe(1);
    let authEvents = 0;
    const onAuthError = () => authEvents++;
    fakeWindow.addEventListener(MAP_AUTH_ERROR, onAuthError);
    try {
      fakeWindow.navermap_authFailure();
      expect(authEvents).toBe(1);
    } finally {
      fakeWindow.removeEventListener(MAP_AUTH_ERROR, onAuthError);
    }
    const retryAfterAuth = loadNaverMaps(key);
    expect(scripts.length).toBe(1);
    const rejected = expect(retryAfterAuth).rejects.toThrow(/내려받지/);
    scripts[0].onerror!();
    await rejected;
  });
});

describe('viewport request limits', () => {
  it('requires sufficient zoom and bounded visible area', () => {
    const area = { south: 35.81, north: 35.83, west: 128.73, east: 128.75, zoom: 16 };
    expect(validViewport(area)).toBe(true);
    expect(validViewport({ ...area, zoom: 15, north: 35.89, east: 128.81 })).toBe(true);
    expect(validViewport({ ...area, zoom: 14 })).toBe(false);
    expect(validViewport({ ...area, north: 36 })).toBe(false);
    expect(validViewport({ ...area, east: 130 })).toBe(false);
    expect(validViewport({ ...area, south: NaN })).toBe(false);
    expect(validViewport({ ...area, north: 35 })).toBe(false);
  });
});

it('allows zoomed-out bounded cluster queries without enabling individual markers', () => {
  const region = { south: 34, north: 37, west: 126, east: 130, zoom: 10 };
  expect(validMapArea(region)).toBe(true);
  expect(validViewport(region)).toBe(false);
  expect(validMapArea({ ...region, north: NaN })).toBe(false);
  expect(validMapArea({ ...region, zoom: 0 })).toBe(false);
});

it('renders grade three as a separate marker with a star and preserves its status label', () => {
  const marker = mapMarkerForStatus('TODO', 'LOCATION_UNKNOWN', true);
  expect(marker.content).toContain('grade-three');
  expect(marker.content).toContain('★');
  expect(marker.label).toBe('3등급 · 위치불명');
  expect(mapMarkerForStatus('TODO').content).not.toContain('★');
});

it('returns a grade-three customer to the usual marker when either inspection phase is complete', () => {
  expect(mapMarkerForStatus('IN_PROGRESS', undefined, true)).toEqual(
    mapMarkerForStatus('IN_PROGRESS'),
  );
  expect(mapMarkerForStatus('IN_PROGRESS', 'HOPE', true)).toEqual(
    mapMarkerForStatus('IN_PROGRESS', 'HOPE'),
  );
  expect(mapMarkerForStatus('DONE', undefined, true)).toEqual(mapMarkerForStatus('DONE'));
  expect(mapMarkerForStatus('DONE', 'HOPE', true)).toEqual(mapMarkerForStatus('DONE', 'HOPE'));
});

it('colors only the visible grade-three star after the 30m³ check', () => {
  const checked = mapMarkerForStatus('TODO', 'HOPE', true, true);
  expect(checked.content).toContain('grade-three grade-three-checked');
  expect(checked.content).toContain('★');
  expect(checked.label).toBe('3등급 체크완료 · 호폐');
  expect(mapMarkerForStatus('TODO', 'HOPE', true).content).not.toContain('grade-three-checked');
  expect(mapMarkerForStatus('IN_PROGRESS', undefined, true, true)).toEqual(
    mapMarkerForStatus('IN_PROGRESS'),
  );
});

it('filters sites without usable coordinates per block in the demo API', async () => {
  const { filterSites } = await import('../src/mocks/queries');
  const [first, second, third] = seedSites.slice(0, 3).map((site) => structuredClone(site));
  first.latitude = null;
  second.latitude = 0;
  second.longitude = 0;
  second.smallBlockId = 'other-block';
  const sites = [first, second, third];
  const ids = (query: string) =>
    filterSites(sites, new URLSearchParams(query))
      .map((site) => site.id)
      .sort();
  expect(hasCoordinates(third)).toBe(true);
  expect(ids('missingCoordinates=true')).toEqual([first.id, second.id].sort());
  expect(ids('missingCoordinates=true&smallBlockId=other-block')).toEqual([second.id]);
  expect(ids('')).toHaveLength(3);
});
