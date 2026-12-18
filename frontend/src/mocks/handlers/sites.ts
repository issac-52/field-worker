import { http } from 'msw';
import { store } from '../store';
import { ok, err, isAdmin, publicSite, feeFor } from '../http';
import { filterSites, paginate, summarize } from '../queries';
import type { Site, SiteVisit, Phase, SitePhoto } from '../../types';
import { validViewport, validMapArea } from '../../lib/mapViewport';
import { hasCoordinates } from '../../lib/coordinates';
import { statusOf, hasRequiredStartPhotos, PHOTO_SLOTS } from '../../types';
import { blocks } from '../data';
import { SPECIAL_CONDITIONS, conditionPayload } from '../../lib/specialCondition';

function closedSurveyTarget(site: Site) {
  return (
    statusOf(site) === 'TODO' &&
    ['HOPE', 'HOPE_REVISIT'].includes(site.specialCondition?.code ?? '')
  );
}

export const sitesHandlers = [
  http.put('/api/sites/:id/closed-survey', async ({ request, params }) => {
    const site = store.sites.find((s) => s.id === Number(params.id));
    if (!site || !closedSurveyTarget(site)) return err('호폐조사 대상인지 다시 확인하세요.', 409);
    const { checked } = (await request.json()) as { checked: boolean };
    site.closedSurveyChecked = checked;
    return ok({ checked });
  }),
  http.get('/api/map-clusters', ({ request }) => {
    const p = new URL(request.url).searchParams;
    const v = {
      south: Number(p.get('south')),
      north: Number(p.get('north')),
      west: Number(p.get('west')),
      east: Number(p.get('east')),
      zoom: Number(p.get('zoom')),
    };
    if (!validMapArea(v)) return err('지도 영역을 확인하세요.', 400);
    const groups = new Map<
      string,
      { x: number; y: number; count: number; latitude: number; longitude: number }
    >();
    for (const site of store.sites.filter(hasCoordinates)) {
      if (p.get('closedSurvey') === 'true' && !closedSurveyTarget(site)) continue;
      if (p.get('gradeThreeOnly') === 'true' && !site.gradeThree) continue;
      if (
        site.latitude < v.south ||
        site.latitude > v.north ||
        site.longitude < v.west ||
        site.longitude > v.east
      )
        continue;
      const x = Math.floor((site.longitude - v.west) / ((v.east - v.west) / 6)),
        y = Math.floor((site.latitude - v.south) / ((v.north - v.south) / 6));
      const key = `${x}:${y}`;
      const group = groups.get(key) ?? { x, y, count: 0, latitude: 0, longitude: 0 };
      group.count++;
      group.latitude += site.latitude;
      group.longitude += site.longitude;
      groups.set(key, group);
    }
    const clusters = [...groups.values()].map((g) => ({
      ...g,
      latitude: g.latitude / g.count,
      longitude: g.longitude / g.count,
    }));
    return ok({ clusters, total: clusters.reduce((n, g) => n + g.count, 0) });
  }),

  http.get('/api/map-sites', ({ request }) => {
    const p = new URL(request.url).searchParams;
    const v = {
      south: Number(p.get('south')),
      north: Number(p.get('north')),
      west: Number(p.get('west')),
      east: Number(p.get('east')),
      zoom: Number(p.get('zoom')),
    };
    if (!validViewport(v)) return err('지도를 더 확대해 주세요.', 400);
    const items = store.sites
      .filter(hasCoordinates)
      .filter((s) => p.get('closedSurvey') !== 'true' || closedSurveyTarget(s))
      .filter((s) => p.get('gradeThreeOnly') !== 'true' || s.gradeThree === true)
      .filter(
        (s) =>
          s.latitude >= v.south &&
          s.latitude <= v.north &&
          s.longitude >= v.west &&
          s.longitude <= v.east,
      )
      .slice(0, 501)
      .map((s) => ({
        id: s.id,
        latitude: s.latitude,
        longitude: s.longitude,
        status: statusOf(s),
        conditionCode: s.specialCondition?.code,
        closedSurveyStatus:
          p.get('closedSurvey') === 'true'
            ? s.closedSurveyChecked
              ? 'DONE'
              : s.photos.some((photo) => photo.slot === 'OVERVIEW')
                ? 'FIRST_VISIT'
                : 'PENDING'
            : null,
      }));
    return ok({ items: items.length > 500 ? [] : items, truncated: items.length > 500 });
  }),
  http.get('/api/blocks', () => ok(blocks)),
  http.get('/api/site-summary', ({ request }) =>
    ok(
      summarize(
        filterSites(store.sites, new URL(request.url).searchParams, isAdmin(request) ? 1 : 11),
        isAdmin(request),
        new URL(request.url).searchParams.get('countDate') ??
          new URL(request.url).searchParams.get('workDate'),
      ),
    ),
  ),
  http.get('/api/sites', ({ request }) => {
    const params = new URL(request.url).searchParams;
    const page = paginate(filterSites(store.sites, params, isAdmin(request) ? 1 : 11), params);
    return ok({
      ...page,
      items: page.items.map((s) => {
        const { photos, note, closedVisits, locationUnknownVisits, ...item } = publicSite(
          s,
          request,
        );
        return {
          ...item,
          photoCount: photos.length,
          hasStartPhotos: hasRequiredStartPhotos(photos),
        };
      }),
    });
  }),
  http.get('/api/sites/:id', ({ params, request }) => {
    const x = store.sites.find((s) => s.id === Number(params.id));
    return x ? ok(publicSite(x, request)) : err('수용가를 찾을 수 없습니다.', 404);
  }),
  http.patch('/api/admin/sites/:id/consumer-number', async ({ params, request }) => {
    if (!isAdmin(request)) return err('관리자만 등록할 수 있습니다.', 403);
    const site = store.sites.find((value) => value.id === Number(params.id));
    if (!site) return err('수용가 없음', 404);
    const body = (await request.json()) as { consumerNumber?: string };
    const number = typeof body?.consumerNumber === 'string' ? body.consumerNumber.trim() : '';
    if (!number || number.length > 100) return err('수용가번호를 1~100자로 입력하세요.');
    if (site.consumerNumber) return err('이미 번호가 등록된 수용가입니다.', 409);
    if (store.sites.some((value) => value.consumerNumber === number))
      return err('이미 사용 중인 수용가번호입니다.', 409);
    site.consumerNumber = number;
    return ok(publicSite(site, request));
  }),
  http.patch('/api/sites/:id/special-condition', async ({ params, request }) => {
    const site = store.sites.find((value) => value.id === Number(params.id));
    if (!site) return err('수용가 없음', 404);
    try {
      const body = (await request.json()) as { code: string; description?: string };
      if (
        !body ||
        typeof body.code !== 'string' ||
        (body.description != null && typeof body.description !== 'string') ||
        (body.description?.length ?? 0) > 2000
      )
        return err('입력값을 확인하세요.');
      const value = conditionPayload(body.code, body.description ?? '');
      if (value.code !== 'HOPE' && value.code !== 'HOPE_REVISIT') site.closedSurveyChecked = false;
      site.specialCondition = {
        ...value,
        label: SPECIAL_CONDITIONS[value.code as keyof typeof SPECIAL_CONDITIONS],
      };
      if (
        value.code === 'HOPE' ||
        value.code === 'HOPE_REVISIT' ||
        value.code === 'LOCATION_UNKNOWN'
      ) {
        const actor = store.users.find((u) => u.role === (isAdmin(request) ? 'ADMIN' : 'WORKER'));
        if (actor) {
          const history =
            value.code === 'LOCATION_UNKNOWN' ? 'locationUnknownVisits' : 'closedVisits';
          const visits = site[history] ?? [];
          const visit: SiteVisit = {
            id: (visits[0]?.id ?? 0) + 1,
            code: value.code,
            actorId: actor.id,
            actorName: actor.name,
            recordedAt: new Date().toISOString(),
          };
          site[history] = [visit, ...visits].slice(0, 20);
        }
      }
      return ok(publicSite(site, request));
    } catch {
      return err('기타 내용을 1~2,000자로 입력하세요.');
    }
  }),
  http.patch('/api/sites/:id/note', async ({ params, request }) => {
    const x = store.sites.find((s) => s.id === Number(params.id));
    if (!x) return err('수용가 없음', 404);
    const b = (await request.json()) as {
      note: string;
    };
    x.note = b.note;
    return ok(publicSite(x, request));
  }),
  http.post('/api/sites/:id/measurements', async ({ params, request }) => {
    const x = store.sites.find((s) => s.id === Number(params.id));
    if (!x) return err('수용가 없음', 404);
    const b = (await request.json()) as {
      phase: Phase;
      date: string;
      reading: number;
      workerId: number;
    };
    if (
      !['START', 'END'].includes(b.phase) ||
      !/^\d{4}-\d{2}-\d{2}$/.test(b.date) ||
      !Number.isFinite(Date.parse(b.date)) ||
      new Date(b.date).toISOString().slice(0, 10) !== b.date ||
      !b.date.startsWith(b.phase === 'START' ? '2026-' : '2027-') ||
      !Number.isFinite(b.reading) ||
      b.reading < 0
    )
      return err('입력값을 확인하세요. START는 2026년, END는 2027년 검침입니다.');
    if (x.inspections[b.phase])
      return err('이미 등록된 단계입니다. 검침 수정 기능을 이용하세요.', 409);
    if (b.phase === 'END' && !x.inspections.START) return err('시작 검침을 먼저 완료하세요');
    if (b.phase === 'END' && x.inspections.START && b.date < x.inspections.START.date)
      return err('종료일은 시작일보다 빠를 수 없습니다');
    if (!isAdmin(request) && b.workerId !== 11) return err('본인 검침만 등록할 수 있습니다.', 403);
    const worker = store.users.find((u) => u.id === b.workerId && u.role === 'WORKER' && u.active);
    if (!worker) return err('작업자를 찾을 수 없습니다');
    x.inspections[b.phase] = {
      date: b.date,
      reading: b.reading,
      workerId: b.workerId,
      workerName: worker.name,
      fee: feeFor(b.phase, b.date),
      recordedAt: new Date().toISOString(),
    };
    return ok(publicSite(x, request));
  }),
  http.delete('/api/sites/:id/measurements/:phase', async ({ params, request }) => {
    const site = store.sites.find((s) => s.id === Number(params.id));
    const phase = params.phase;
    if (!site || (phase !== 'START' && phase !== 'END')) return err('수용가 또는 검침 없음', 404);
    const measurement = site.inspections[phase];
    if (!measurement) return err('등록된 검침이 없습니다.', 404);
    if (!isAdmin(request) && measurement.workerId !== 11)
      return err('본인 검침만 초기화할 수 있습니다.', 403);
    const { expectedUpdatedAt } = (await request.json()) as { expectedUpdatedAt?: string };
    if (expectedUpdatedAt !== (measurement.updatedAt ?? measurement.recordedAt))
      return err('다른 수정이 반영되었습니다. 다시 조회하세요.', 409);
    delete site.inspections[phase];
    return ok(publicSite(site, request));
  }),
  http.patch('/api/sites/:id/measurements/:phase', async ({ params, request }) => {
    const site = store.sites.find((value) => value.id === Number(params.id));
    const phase = params.phase as Phase;
    if (!site || !['START', 'END'].includes(phase)) return err('검침을 찾을 수 없습니다.', 404);
    const before = site.inspections[phase];
    if (!before) return err('등록된 검침이 없습니다.', 404);
    const actor = store.users.find((user) =>
      isAdmin(request) ? user.role === 'ADMIN' : user.id === 11,
    );
    if (!actor?.active || (!isAdmin(request) && before.workerId !== actor.id))
      return err('본인이 등록한 검침만 수정할 수 있습니다.', 403);
    let body: { date: string; reading: number; expectedUpdatedAt: string };
    try {
      body = (await request.json()) as typeof body;
    } catch {
      return err('입력값을 확인하세요.');
    }
    if (
      !body ||
      typeof body.date !== 'string' ||
      !/^\d{4}-\d{2}-\d{2}$/.test(body.date) ||
      !Number.isFinite(Date.parse(body.date)) ||
      new Date(body.date).toISOString().slice(0, 10) !== body.date ||
      !body.date.startsWith(phase === 'START' ? '2026-' : '2027-') ||
      typeof body.reading !== 'number' ||
      !Number.isFinite(body.reading) ||
      body.reading < 0 ||
      Object.keys(body).some((key) => !['date', 'reading', 'expectedUpdatedAt'].includes(key))
    )
      return err('검침일자와 0 이상의 계량지침을 확인하세요.');
    const latest = site.inspections[phase]!;
    if (body.expectedUpdatedAt !== (latest.updatedAt ?? latest.recordedAt))
      return err('다른 수정이 반영되었습니다. 수정을 취소한 뒤 다시 열어주세요.', 409);
    if (
      (phase === 'START' && site.inspections.END && body.date > site.inspections.END.date) ||
      (phase === 'END' && (!site.inspections.START || body.date < site.inspections.START.date))
    )
      return err('시작·종료 검침일 순서를 확인하세요.');
    if (body.date === before.date && body.reading === before.reading)
      return ok(publicSite(site, request));
    const changedAt = new Date(
      Math.max(Date.now(), (before.updatedAt ? Date.parse(before.updatedAt) : 0) + 1),
    ).toISOString();
    const after = { ...before, date: body.date, reading: body.reading, updatedAt: changedAt };
    site.inspections[phase] = after;
    store.measurementEdits.push({
      siteId: site.id,
      phase,
      actorId: actor.id,
      changedAt,
      before: structuredClone(before),
      after: structuredClone(after),
    });
    return ok(publicSite(site, request));
  }),
  http.post('/api/sites/:id/photos', async ({ params, request }) => {
    const x = store.sites.find((s) => s.id === Number(params.id));
    if (!x) return err('수용가 없음', 404);
    const b = (await request.json()) as {
      photos: SitePhoto[];
    };
    if (!Array.isArray(b.photos) || b.photos.length > PHOTO_SLOTS.length)
      return err('현장 사진은 원경·START 근경·END 근경·임시용의 4개 영역만 등록할 수 있습니다.');
    if (
      b.photos.some(
        (photo) =>
          !photo ||
          !PHOTO_SLOTS.some((slot) => slot === photo.slot) ||
          typeof photo.url !== 'string' ||
          photo.url.length > 1500000 ||
          !/^data:image\/(jpeg|png|webp);base64,[A-Za-z0-9+/]+={0,2}$/.test(photo.url),
      ) ||
      new Set(b.photos.map((photo) => photo.slot)).size !== b.photos.length
    )
      return err('이미지 형식 또는 영역을 확인하세요. 같은 영역에 중복 등록할 수 없습니다.');
    x.photos = b.photos;
    return ok(publicSite(x, request));
  }),
];
