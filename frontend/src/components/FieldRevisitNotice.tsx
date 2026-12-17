import { call } from '../api/client';
import { useSaveAction } from '../hooks/useSaveAction';
import type { Site } from '../types';
import { Button } from './ui/button';

export function FieldRevisitNotice({
  siteId,
  revisit,
}: {
  siteId: number;
  revisit: NonNullable<Site['fieldRevisit']>;
}) {
  const { checked, reason } = revisit;
  const { busy, error, save } = useSaveAction();
  return (
    <section className="field-revisit-notice" aria-label="현장재방문 안내">
      <div className="panel-title">
        <h3>{checked ? '현장재방문 체크완료' : '현장재방문 필요'}</h3>
        <Button
          className={checked ? 'outline-btn' : 'primary-btn'}
          type="button"
          size="sm"
          variant={checked ? 'outline' : 'default'}
          disabled={busy}
          onClick={() =>
            void save(
              () =>
                call(`/sites/${siteId}/field-revisit-check`, {
                  method: 'PUT',
                  body: JSON.stringify({ checked: !checked }),
                }),
              checked ? '현장재방문 체크를 해제했습니다.' : '현장재방문을 체크완료했습니다.',
            )
          }
        >
          {checked ? '체크 해제' : '체크완료'}
        </Button>
      </div>
      <p>{reason}</p>
      {error && (
        <p className="form-error" role="alert">
          {error}
        </p>
      )}
    </section>
  );
}
