import { call } from '../../api/client';
import { useSaveAction } from '../../hooks/useSaveAction';
import { useWork } from '../../context/work';
import { Button } from '../ui/button';
import { Check, Clock3, Plus } from 'lucide-react';
import type { Phase, Site } from '../../types';
import { isPhaseComplete, PHASE_LABEL, statusOf } from '../../types';
import { formatDate, formatWon } from '../../lib/format';

export function InspectionPanel({
  site,
  phase,
  setPhase,
  admin,
  onMeasure,
}: {
  site: Site;
  phase: Phase;
  setPhase: (phase: Phase) => void;
  admin: boolean;
  onMeasure: () => void;
}) {
  const { currentUserId } = useWork();
  const { save, busy, error } = useSaveAction();
  const showGradeCheck = site.gradeThree && statusOf(site) === 'TODO';
  const checked = site.gradeThreeChecked === true;
  const measurement = site.inspections[phase];
  const complete = isPhaseComplete(site, phase);
  return (
    <section className="panel reading-panel">
      <div className="panel-title">
        <h3>검침 기록</h3>
        {showGradeCheck && (
          <Button
            className={checked ? 'primary-btn' : 'outline-btn'}
            type="button"
            size="sm"
            variant={checked ? 'secondary' : 'outline'}
            disabled={busy}
            aria-pressed={checked}
            onClick={() =>
              void save(
                () =>
                  call(`/sites/${site.id}/map-grade-three-check`, {
                    method: 'PUT',
                    body: JSON.stringify({ checked: !checked }),
                  }),
                checked ? '30m³건 체크를 해제했습니다.' : '30m³건 체크를 완료했습니다.',
              )
            }
          >
            {checked && <Check size={16} aria-hidden="true" />}
            30m³건 체크완료
          </Button>
        )}
      </div>
      {showGradeCheck && error && (
        <p className="form-error" role="alert">
          {error}
        </p>
      )}
      <div className="phase-tabs">
        {(['START', 'END'] as const).map((value) => (
          <Button
            variant="ghost"
            key={value}
            className={phase === value ? 'active' : ''}
            aria-pressed={phase === value}
            onClick={() => setPhase(value)}
          >
            {value === 'START' ? '2026 START' : '2027 END'}
          </Button>
        ))}
      </div>
      <div className="phase-top">
        <div className={`phase-icon ${complete ? 'complete' : 'waiting'}`}>
          {complete ? <Check size={21} /> : <Clock3 size={21} />}
        </div>
        <b>{PHASE_LABEL[phase]}</b>
        <span className={`status ${complete ? 'done' : 'todo'}`}>
          {complete ? '등록 완료' : measurement ? '검침값 저장됨' : '미등록'}
        </span>
      </div>
      {measurement ? (
        <>
          <div className="measure-grid">
            <div>
              <small>검침일자</small>
              <strong>{formatDate(measurement.date)}</strong>
            </div>
            <div>
              <small>계량지침</small>
              <strong>{measurement.reading.toLocaleString()}</strong>
            </div>
            <div>
              <small>실제 조사자</small>
              <strong>{measurement.workerName}</strong>
            </div>
            {admin && (
              <div>
                <small>건당 작업비</small>
                <strong>{formatWon(measurement.fee ?? 0)}</strong>
              </div>
            )}
          </div>
          {(admin || measurement.workerId === currentUserId) && (
            <Button variant="outline" className="outline-btn" onClick={onMeasure}>
              검침 수정
            </Button>
          )}
        </>
      ) : (
        <>
          <p className="phase-empty">등록된 검침이 없습니다.</p>
          <Button
            variant="default"
            className="primary-btn"

            onClick={onMeasure}
          >
            <Plus size={17} />
            {PHASE_LABEL[phase]} 입력
          </Button>
        </>
      )}
      {site.inspections.START && site.inspections.END && (
        <div className="usage">
          <span>검침량 (종료 − 시작)</span>
          <strong>
            {(site.inspections.END.reading - site.inspections.START.reading).toLocaleString()}
          </strong>
        </div>
      )}
    </section>
  );
}
