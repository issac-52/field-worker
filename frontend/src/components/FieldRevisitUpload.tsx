import { useState } from 'react';
import { call } from '../api/client';
import { useSaveAction } from '../hooks/useSaveAction';
import { Button } from './ui/button';
import { RotateCw } from 'lucide-react';

type Result = {
  requested: number;
  graySkipped: number;
  matched: number;
  removed: number;
  withoutCoordinates: number;
  missingRows: number[];
};

export function FieldRevisitUpload() {
  const [file, setFile] = useState<File>();
  const [result, setResult] = useState<Result>();
  const { busy, error, save } = useSaveAction();
  return (
    <details className="admin-disclosure admin-tool">
      <summary>
        <span className="quick-icon amber">
          <RotateCw size={24} />
        </span>
        <b>현장재방문 명단 등록</b>
        <small>엑셀 명단으로 재방문 대상 교체</small>
      </summary>
      <form
        className="upload-form"
        onSubmit={(event) => {
          event.preventDefault();
          if (
            !file ||
            !window.confirm(
              '현장재방문 명단을 교체할까요? 새 명단에서 빠진 건과 회색 완료 행의 재방문 표시가 제거됩니다.',
            )
          )
            return;
          setResult(undefined);
          const body = new FormData();
          body.append('file', file);
          void save(async () => {
            setResult(await call<Result>('/admin/field-revisits', { method: 'POST', body }));
          }, '현장재방문 명단을 교체했습니다.');
        }}
      >
        <p>‘전체’ 시트의 ‘현장재방문’ 행으로 기존 명단을 교체합니다. 회색 완료 행은 제외합니다.</p>
        <label className="field">
          현장재방문 XLSX
          <input
            type="file"
            accept=".xlsx"
            disabled={busy}
            onChange={(event) => {
              setFile(event.target.files?.[0]);
              setResult(undefined);
            }}
          />
        </label>
        <Button type="submit" className="primary-btn" disabled={!file || busy}>
          {busy ? '교체 중…' : '현장재방문 명단 교체'}
        </Button>
        {error && (
          <p className="form-error" role="alert">
            {error}
          </p>
        )}
        {result && (
          <div role="status">
            <p>
              대상 {result.requested}건 · 일치 {result.matched}건 · 좌표 미등록{' '}
              {result.withoutCoordinates}건 · 미일치 {result.missingRows.length}건 · 회색 제외{' '}
              {result.graySkipped}건 · 기존 표시 제거 {result.removed}건
            </p>
            {result.missingRows.length > 0 && (
              <details>
                <summary>수용가번호 미일치 행</summary>
                <p>‘전체’ 시트 {result.missingRows.join(', ')}행</p>
              </details>
            )}
          </div>
        )}
      </form>
    </details>
  );
}
