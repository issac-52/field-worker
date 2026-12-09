import type {
  Block,
  PageRequest,
  PageResponse,
  Phase,
  Site,
  SiteFilter,
  SiteListItem,
  SiteSummary,
  SitePhoto,
  SiteExportItem,
  BlockFilter,
} from '../types';
import { call, json, query } from './client';

export const siteApi = {
  exportSites: (params: BlockFilter & PageRequest, signal?: AbortSignal) =>
    call<PageResponse<SiteExportItem>>('/exports/sites' + query(params), { signal }),
  blocks: (signal?: AbortSignal) => call<Block[]>('/blocks', { signal }),
  sites: (params: SiteFilter & PageRequest = {}, signal?: AbortSignal) =>
    call<PageResponse<SiteListItem>>('/sites' + query(params), { signal }),
  summary: (params: SiteFilter & { countDate?: string } = {}, signal?: AbortSignal) =>
    call<SiteSummary>('/site-summary' + query(params), { signal }),
  site: (id: number, signal?: AbortSignal) => call<Site>(`/sites/${id}`, { signal }),
  createSite: (body: {
    address: string;
    consumerNumber: string;
    name: string;
    meterNumber: string;
    managementNumber: string;
    industry: string;
    middleBlock: string;
    smallBlock: string;
  }) => call<{ id: number }>('/admin/sites', json(body)),
  registerConsumerNumber: (id: number, consumerNumber: string) =>
    call<Site>(`/admin/sites/${id}/consumer-number`, {
      method: 'PATCH',
      body: JSON.stringify({ consumerNumber }),
    }),
  condition: (id: number, body: { code: string; description: string }) =>
    call<Site>(`/sites/${id}/special-condition`, { method: 'PATCH', body: JSON.stringify(body) }),
  measurement: (
    id: number,
    body: { phase: Phase; date: string; reading: number; workerId: number },
    signal?: AbortSignal,
  ) => call<Site>(`/sites/${id}/measurements`, { ...json(body), signal }),
  photos: (id: number, photos: SitePhoto[]) => call<Site>(`/sites/${id}/photos`, json({ photos })),
  resetMeasurement: (id: number, phase: Phase, expectedUpdatedAt: string) =>
    call<Site>(`/sites/${id}/measurements/${phase}`, {
      method: 'DELETE',
      body: JSON.stringify({ expectedUpdatedAt }),
    }),
  updateMeasurement: (
    id: number,
    phase: Phase,
    body: { date: string; reading: number; expectedUpdatedAt: string },
  ) =>
    call<Site>(`/sites/${id}/measurements/${phase}`, {
      method: 'PATCH',
      body: JSON.stringify(body),
    }),
};
