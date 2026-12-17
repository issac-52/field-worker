export type Phase = 'START' | 'END';
export type Role = 'ADMIN' | 'WORKER';
export const PHOTO_SLOTS = ['OVERVIEW', 'START_CLOSEUP', 'END_CLOSEUP', 'TEMPORARY'] as const;
export const LIVE_PHOTO_SLOTS = [...PHOTO_SLOTS, 'EXTRA_1', 'EXTRA_2'] as const;
export type PhotoSlot = (typeof LIVE_PHOTO_SLOTS)[number];
export const PHOTO_LABEL: Record<PhotoSlot, string> = {
  OVERVIEW: '원경사진',
  START_CLOSEUP: 'START 근경사진',
  END_CLOSEUP: 'END 근경사진',
  TEMPORARY: '임시용 사진',
  EXTRA_1: '계량기 교체 전',
  EXTRA_2: '계량기 교체 후',
};
export type SitePhoto = {
  uploadedAt?: string;
  sizeBytes?: number;
  uploadedBy?: number;
  sha256?: string | null;
  id?: number;
  slot: PhotoSlot;
  url: string;
};
export type SiteVisit = {
  id: number;
  code: 'HOPE' | 'HOPE_REVISIT' | 'LOCATION_UNKNOWN';
  actorId: number;
  actorName: string;
  recordedAt: string;
};

export type Site = {
  closedSurveyChecked?: boolean;
  gradeThree?: boolean;
  gradeThreeChecked?: boolean;
  fieldRevisit?: { reason: string; checked: boolean };
  closedVisits?: SiteVisit[];
  locationUnknownVisits?: SiteVisit[];
  photosUpdatedAt?: string | null;
  id: number;
  middleBlockId: string;
  smallBlockId: string;
  supplyArea: string;
  managementNo: string;
  zone: string;
  name: string;
  address: string;
  waterNo: string;
  industry: string;
  meterNo: string;
  sealed: boolean | null;
  consumerNumber?: string | null;
  oldAddress?: string;
  meterDiameter?: string;
  householdCount?: string;
  sewerRaw?: string;
  businessName?: string;
  sourceReader?: string;
  regularReadingDay?: string;
  meterPresenceRaw?: string;
  importRemark?: string;
  specialCondition?: { code: string; label: string; description: string };
  latitude: number | null;
  longitude: number | null;
  note: string;
  photos: SitePhoto[];
  hasStartPhotos?: boolean;
  inspections: Partial<
    Record<
      Phase,
      {
        date: string;
        reading: number;
        workerId: number;
        workerName: string;
        fee?: number;
        recordedAt: string;
        updatedAt?: string;
        resettable?: boolean;
      }
    >
  >;
};
export type User = {
  id: number;
  name: string;
  role: Role;
  username: string;
  active: boolean;
  mustChangePassword?: boolean;
};
export type FeeRule = {
  id: number;
  phase: Phase;
  startDate: string;
  endDate: string;
  amount: number;
  createdAt: string;
};
export type ApiResult<T> = {
  success: boolean;
  code: string;
  message: string;
  data: T;
};
export const PHASE_LABEL: Record<Phase, string> = {
  START: '시작 검침',
  END: '종료 검침',
};
export type InspectionStatusInput = Pick<Site, 'inspections'> &
  Partial<Pick<Site, 'photos' | 'hasStartPhotos' | 'specialCondition'>>;
export function hasRequiredStartPhotos(photos: SitePhoto[]) {
  return (['OVERVIEW', 'START_CLOSEUP'] as const).every((slot) =>
    photos.some((photo) => photo.slot === slot),
  );
}
export const isPhaseComplete = (site: InspectionStatusInput, phase: Phase) =>
  !!site.inspections[phase] &&
  (phase === 'END' ||
    (site.photos ? hasRequiredStartPhotos(site.photos) : site.hasStartPhotos === true));
export const statusOf = (site: InspectionStatusInput): 'DONE' | 'IN_PROGRESS' | 'TODO' =>
  site.inspections.END ? 'DONE' : isPhaseComplete(site, 'START') ? 'IN_PROGRESS' : 'TODO';

export type Block = { id: string; name: string; parentId?: string };
export type FeeAdjustmentRequest = {
  phase: Phase;
  startDate: string;
  endDate: string;
  amount: number;
  middleBlockId?: string;
  smallBlockId?: string;
  reason: string;
};
export type FeeAdjustmentResult = {
  updatedCount: number;
  amount: number;
  beforeTotal: number;
  afterTotal: number;
  auditId: string;
  changedAt: string;
};
export type BlockFilter = { middleBlockId?: string; smallBlockId?: string };
export type SiteFilter = BlockFilter & {
  ownWork?: Phase | 'ANY';
  workDate?: string;
  specialCondition?: string;
  missingStartPhotos?: boolean;
  missingCoordinates?: boolean;
  q?: string;
  status?: 'TODO' | 'IN_PROGRESS' | 'DONE';
  inspectionPhase?: Phase;
  inspectionStatus?: 'PENDING' | 'COMPLETED';
};
export type PageRequest = { page?: number; pageSize?: number };
export type PageResponse<T> = {
  items: T[];
  page: number;
  pageSize: number;
  total: number;
  totalPages: number;
};
export type SiteListItem = Omit<Site, 'photos' | 'note'> & {
  photoCount: number;
};
export type SiteExportItem = Omit<Site, 'photos'> & {
  photoSlots: PhotoSlot[];
};
export type WorkerCount = {
  workerId: number;
  startCount: number;
  endCount: number;
};
export type SiteSummary = {
  total: number;
  done: number;
  progress: number;
  todo: number;
  exceptions?: Record<string, number>;
  startCount: number;
  endCount: number;
  ownStartCount: number;
  ownEndCount: number;
  workers: WorkerCount[];
};
export type SettlementFilter = BlockFilter & {
  workerId?: number;
  phase?: Phase;
  startDate?: string;
  endDate?: string;
};
export type SettlementRow = {
  inspectionId?: number;
  settlementStatus?: 'OPEN' | 'CONFIRMED' | 'PAID';
  siteId: number;
  managementNo: string;
  zone: string;
  phase: Phase;
  workerId: number;
  workerName: string;
  date: string;
  fee: number;
};
export type SettlementPage = PageResponse<SettlementRow> & {
  summary: {
    totalFee: number;
    workers: { workerId: number; count: number; fee: number }[];
  };
};
export type FeeAdjustmentPreview = {
  targetCount: number;
  beforeTotal: number;
  afterTotal: number;
};
export type CreateInvestigator = {
  username: string;
  name: string;
  temporaryPassword: string;
};
