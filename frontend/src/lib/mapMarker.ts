import type { InspectionStatusInput } from '../types';
import { statusOf } from '../types';
import { highlightedCondition, SPECIAL_CONDITIONS } from './specialCondition';
import type { MapSite } from './mapViewport';
const states = {
  TODO: { label: '미처리', className: 'pending', zIndex: 300 },
  IN_PROGRESS: { label: '시작검침완료', className: 'started', zIndex: 200 },
  DONE: { label: '검침완료', className: 'complete', zIndex: 100 },
};
const surveyStates = {
  PENDING: { label: '원경 없음', className: 'survey-pending', symbol: '', zIndex: 600 },
  FIRST_VISIT: { label: '1차 방문', className: 'survey-first', symbol: '1', zIndex: 700 },
  DONE: { label: '조사 완료', className: 'survey-done', symbol: '✓', zIndex: 500 },
};
export type MarkerPriority = 'revisit' | 'grade';
export function mapMarker(site: InspectionStatusInput) {
  return mapMarkerForStatus(statusOf(site), site.specialCondition?.code);
}
export function mapMarkerForStatus(
  status: keyof typeof states,
  code?: string,
  gradeThree = false,
  gradeThreeChecked = false,
  revisitStatus?: MapSite['revisitStatus'],
  closedSurveyStatus?: MapSite['closedSurveyStatus'],
  priority: MarkerPriority = 'revisit',
) {
  const condition = highlightedCondition(code);
  // Only known condition codes and fixed labels can enter the map SDK's HTML.
  function marker(label: string, className: string, symbol: string, zIndex: number) {
    const attribute = condition ? ` data-condition="${condition}"` : '';
    return {
      label,
      zIndex,
      content: `<button type="button" class="inspection-marker ${className}"${attribute} aria-label="${label}"><span aria-hidden="true">${symbol}</span></button>`,
    };
  }

  if (closedSurveyStatus) {
    const stage = surveyStates[closedSurveyStatus];
    const visit =
      condition === 'HOPE_REVISIT' ? SPECIAL_CONDITIONS.HOPE_REVISIT : SPECIAL_CONDITIONS.HOPE;
    return marker(`${visit} · ${stage.label}`, stage.className, stage.symbol, stage.zIndex);
  }
  const state = states[status];
  const statusLabel = condition ? SPECIAL_CONDITIONS[condition] : state.label;
  const graded = gradeThree && status === 'TODO';
  // With 3등급 priority the star replaces a pending revisit until the end reading is done.
  // A checked revisit always keeps its completed marker.
  const starOverRevisit =
    priority === 'grade' && gradeThree && revisitStatus === 'PENDING' && status !== 'DONE';
  if (revisitStatus && !starOverRevisit) {
    const checked = revisitStatus === 'CHECKED';
    return marker(
      `현장재방문${checked ? ' 체크완료' : ''} · ${statusLabel}`,
      checked ? 'field-revisit field-revisit-checked' : 'field-revisit',
      checked ? '✓' : '↻',
      checked ? 650 : 700,
    );
  }
  if (graded || starOverRevisit) {
    const revisit = revisitStatus ? ' · 현장재방문' : '';
    return marker(
      `${gradeThreeChecked ? '3등급 체크완료' : '3등급'}${revisit} · ${statusLabel}`,
      `${state.className} grade-three${gradeThreeChecked ? ' grade-three-checked' : ''}`,
      '★',
      state.zIndex + 300,
    );
  }
  return marker(statusLabel, state.className, '', state.zIndex);
}
