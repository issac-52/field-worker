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
  PENDING: { label: '호폐 · 원경 없음', className: 'survey-pending', symbol: '', zIndex: 600 },
  FIRST_VISIT: { label: '호폐 · 1차 방문', className: 'survey-first', symbol: '1', zIndex: 700 },
  DONE: { label: '호폐 · 조사 완료', className: 'survey-done', symbol: '✓', zIndex: 500 },
};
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
) {
  if (closedSurveyStatus) {
    const { label, className, symbol, zIndex } = surveyStates[closedSurveyStatus];
    return {
      label,
      zIndex,
      content: `<button type="button" class="inspection-marker ${className}" aria-label="${label}"><span aria-hidden="true">${symbol}</span></button>`,
    };
  }
  const state = states[status];
  const condition = highlightedCondition(code);
  const statusLabel = condition ? SPECIAL_CONDITIONS[condition] : state.label;
  if (revisitStatus) {
    const checked = revisitStatus === 'CHECKED';
    const label = `현장재방문${checked ? ' 체크완료' : ''} · ${statusLabel}`;
    return {
      label,
      zIndex: checked ? 650 : 700,
      content: `<button type="button" class="inspection-marker field-revisit${checked ? ' field-revisit-checked' : ''}" aria-label="${label}"><span aria-hidden="true">${checked ? '✓' : '↻'}</span></button>`,
    };
  }
  const showGradeThree = gradeThree && status === 'TODO';
  const checked = showGradeThree && gradeThreeChecked;
  const label = showGradeThree
    ? `${checked ? '3등급 체크완료' : '3등급'} · ${statusLabel}`
    : statusLabel;
  return {
    label,
    zIndex: showGradeThree ? state.zIndex + 300 : state.zIndex,
    // Fixed markup only; customer text never enters marker HTML.
    content: `<button type="button" class="inspection-marker ${state.className}${showGradeThree ? ' grade-three' : ''}${checked ? ' grade-three-checked' : ''}" ${condition ? `data-condition="${condition}"` : ''} aria-label="${label}"><span aria-hidden="true">${showGradeThree ? '★' : ''}</span></button>`,
  };
}
