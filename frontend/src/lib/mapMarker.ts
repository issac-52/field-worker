import type { InspectionStatusInput } from '../types';
import { statusOf } from '../types';
import { highlightedCondition, SPECIAL_CONDITIONS } from './specialCondition';
const states = {
  TODO: { label: '미처리', className: 'pending', zIndex: 300 },
  IN_PROGRESS: { label: '시작검침완료', className: 'started', zIndex: 200 },
  DONE: { label: '검침완료', className: 'complete', zIndex: 100 },
};
export function mapMarker(site: InspectionStatusInput) {
  return mapMarkerForStatus(statusOf(site), site.specialCondition?.code);
}
export function mapMarkerForStatus(status: keyof typeof states, code?: string, gradeThree = false) {
  const state = states[status];
  const condition = highlightedCondition(code);
  const statusLabel = condition ? SPECIAL_CONDITIONS[condition] : state.label;
  const label = gradeThree ? `3등급 · ${statusLabel}` : statusLabel;
  return {
    label,
    zIndex: gradeThree ? state.zIndex + 300 : state.zIndex,
    // Fixed markup only; customer text never enters marker HTML.
    content: `<button type="button" class="inspection-marker ${state.className}${gradeThree ? ' grade-three' : ''}" ${condition ? `data-condition="${condition}"` : ''} aria-label="${label}"><span aria-hidden="true">${gradeThree ? '★' : ''}</span></button>`,
  };
}
