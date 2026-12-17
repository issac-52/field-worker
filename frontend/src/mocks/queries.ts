import { hasCoordinates } from '../lib/coordinates';
import { highlightedCondition } from '../lib/specialCondition';
import { statusOf, isPhaseComplete } from '../types';
import type { PageResponse, Phase, Site, SiteSummary, SettlementRow } from '../types';

export function filterSites(sites: Site[], params: URLSearchParams, actor?: number) {
  const middle = params.get('middleBlockId');
  const small = params.get('smallBlockId');
  const q = (params.get('q') ?? '').trim().toLocaleLowerCase();
  const status = params.get('status');
  const phase = params.get('inspectionPhase') as Phase | null;
  const completion = params.get('inspectionStatus');
  const date = params.get('workDate');
  const condition = params.get('specialCondition');
  const own = params.get('ownWork');
  const missing = params.get('missingStartPhotos') === 'true';
  const unlocated = params.get('missingCoordinates') === 'true';
  return sites
    .filter(
      (s) =>
        (!condition || (s.specialCondition?.code ?? 'NONE') === condition) &&
        ((!own && !date) ||
          (['START', 'END'] as const).some(
            (p) =>
              (!own || own === 'ANY' || own === p) &&
              s.inspections[p] &&
              (!own || s.inspections[p]?.workerId === actor) &&
              (!date || s.inspections[p]?.date === date),
          )) &&
        (!missing ||
          (!!s.inspections.START &&
            ['OVERVIEW', 'START_CLOSEUP'].some(
              (slot) => !s.photos.some((photo) => photo.slot === slot),
            ))) &&
        (!unlocated || !hasCoordinates(s)) &&
        (!middle || s.middleBlockId === middle) &&
        (!small || s.smallBlockId === small) &&
        (!status || (!highlightedCondition(s.specialCondition?.code) && statusOf(s) === status)) &&
        (!phase || !completion || isPhaseComplete(s, phase) === (completion === 'COMPLETED')) &&
        (!q ||
          [s.name, s.address, s.waterNo, s.managementNo, s.meterNo, s.zone].some((v) =>
            v.toLocaleLowerCase().includes(q),
          )),
    )
    .sort(
      (a, b) =>
        a.managementNo.localeCompare(b.managementNo, 'ko', { numeric: true }) || a.id - b.id,
    );
}

export function paginate<T>(items: T[], params: URLSearchParams): PageResponse<T> {
  const requestedSize = Number(params.get('pageSize') ?? 20);
  const pageSize = Number.isSafeInteger(requestedSize)
    ? Math.min(100, Math.max(1, requestedSize))
    : 20;
  const totalPages = Math.max(1, Math.ceil(items.length / pageSize));
  const requestedPage = Number(params.get('page') ?? 1);
  const page = Number.isSafeInteger(requestedPage)
    ? Math.min(totalPages, Math.max(1, requestedPage))
    : 1;
  return {
    items: items.slice((page - 1) * pageSize, page * pageSize),
    page,
    pageSize,
    total: items.length,
    totalPages,
  };
}

export function summarize(sites: Site[], admin: boolean, date?: string | null): SiteSummary {
  const exceptions: Record<string, number> = {};
  const result: SiteSummary = {
    total: sites.length,
    done: 0,
    progress: 0,
    todo: 0,
    exceptions,
    startCount: 0,
    endCount: 0,
    ownStartCount: 0,
    ownEndCount: 0,
    workers: [],
  };
  const workers = new Map<number, { workerId: number; startCount: number; endCount: number }>();
  for (const site of sites) {
    const status = statusOf(site);
    const condition = highlightedCondition(site.specialCondition?.code);
    if (condition) exceptions[condition] = (exceptions[condition] ?? 0) + 1;
    else result[status === 'DONE' ? 'done' : status === 'IN_PROGRESS' ? 'progress' : 'todo']++;
    for (const phase of ['START', 'END'] as const) {
      const m = site.inspections[phase];
      if (!m || (date && m.date !== date)) continue;
      result[phase === 'START' ? 'startCount' : 'endCount']++;
      if (m.workerId === (admin ? 1 : 11))
        result[phase === 'START' ? 'ownStartCount' : 'ownEndCount']++;
      if (admin) {
        const worker = workers.get(m.workerId) ?? {
          workerId: m.workerId,
          startCount: 0,
          endCount: 0,
        };
        worker[phase === 'START' ? 'startCount' : 'endCount']++;
        workers.set(m.workerId, worker);
      }
    }
  }
  result.workers = [...workers.values()];
  return result;
}

export function settlementRows(sites: Site[], params: URLSearchParams): SettlementRow[] {
  const worker = params.get('workerId'),
    phaseFilter = params.get('phase'),
    from = params.get('startDate'),
    until = params.get('endDate');
  return filterSites(sites, params)
    .flatMap((s) =>
      (['START', 'END'] as const).flatMap((phase) => {
        const m = s.inspections[phase];
        return m &&
          (!worker || m.workerId === Number(worker)) &&
          (!phaseFilter || phase === phaseFilter) &&
          (!from || m.date >= from) &&
          (!until || m.date <= until)
          ? [
              {
                siteId: s.id,
                managementNo: s.managementNo,
                zone: s.zone,
                phase,
                workerId: m.workerId,
                workerName: m.workerName,
                date: m.date,
                fee: m.fee ?? 0,
              },
            ]
          : [];
      }),
    )
    .sort(
      (a, b) =>
        b.date.localeCompare(a.date) || a.siteId - b.siteId || a.phase.localeCompare(b.phase),
    );
}
