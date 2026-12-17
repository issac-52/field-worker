import { useState } from 'react';
import { call } from '../api/client';
import { useSaveAction } from '../hooks/useSaveAction';
import { Button } from './ui/button';
import { Star } from 'lucide-react';

type Result = { requested: number; matched: number; withCoordinates: number; unmatched: number };

export function MapGradeUpload() {
  const [file, setFile] = useState<File>();
  const [result, setResult] = useState<Result>();
  const { busy, error, save } = useSaveAction();
  return (
    <details className="admin-disclosure admin-tool">
      <summary>
        <span className="quick-icon amber">
          <Star size={24} />
        </span>
        <b>지도 3등급 표시 등록</b>
        <small>순위 엑셀로 지도의 ★ 표시 교체</small>
      </summary>
      <form
        className="upload-form"
        onSubmit={(event) => {
          event.preventDefault();
          if (!file || !window.confirm('지도의 3등급 표시를 이 파일의 명단으로 교체할까요?'))
            return;
          setResult(undefined);
          const body = new FormData();
          body.append('file', file);
          void save(async () => {
            setResult(await call<Result>('/admin/map-grade-three', { method: 'POST', body }));
          }, '지도 3등급 표시를 적용했습니다.');
        }}
      >
        <p>
          엑셀의 ‘전체 순위’ 시트에서 3등급 수용가만 표시합니다. 적용하면 이전 3등급 표시가 이
          명단으로 교체됩니다.
        </p>
        <label className="field">
          순위 엑셀 파일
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
          {busy ? '적용 중…' : '지도 표시 적용'}
        </Button>
        {error && (
          <p className="form-error" role="alert">
            {error}
          </p>
        )}
        {result && (
          <p role="status">
            대상 {result.requested}건 · 일치 {result.matched}건 · 좌표 등록 {result.withCoordinates}
            건 · 미일치 {result.unmatched}건
          </p>
        )}
      </form>
    </details>
  );
}
