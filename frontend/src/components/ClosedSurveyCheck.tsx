import { call } from '../api/client';
import { useSaveAction } from '../hooks/useSaveAction';
import { statusOf, type Site } from '../types';
import { Button } from './ui/button';

export function ClosedSurveyCheck({ site }: { site: Site }) {
  const { busy, error, save } = useSaveAction();
  const code = site.specialCondition?.code;
  if ((code !== 'HOPE' && code !== 'HOPE_REVISIT') || statusOf(site) !== 'TODO') return null;
  const checked = site.closedSurveyChecked === true;
  const first = site.photos.some((photo) => photo.slot === 'OVERVIEW');
  return (
    <section className="panel closed-survey-check" aria-label="호폐조사">
      <div className="panel-title">
        <strong>호폐조사 · {checked ? '완료' : first ? '1차 방문' : '원경 없음'}</strong>
        <Button
          className={checked ? 'outline-btn' : 'primary-btn'}
          type="button"
          size="sm"
          disabled={busy}
          variant={checked ? 'outline' : 'default'}
          onClick={() =>
            void save(
              () =>
                call(`/sites/${site.id}/closed-survey`, {
                  method: 'PUT',
                  body: JSON.stringify({ checked: !checked }),
                }),
              checked ? '호폐조사 완료를 해제했습니다.' : '호폐조사를 완료했습니다.',
            )
          }
        >
          {checked ? '완료 해제' : '호폐조사 완료'}
        </Button>
      </div>
      {error && (
        <p role="alert" className="form-error">
          {error}
        </p>
      )}
    </section>
  );
}
