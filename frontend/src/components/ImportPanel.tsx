import { useState } from 'react';
import { call } from '../api/client';
import { Button } from './ui/button';
import { useWork } from '../context/work';
const importReasonLabels: Record<string, string> = {
  MISSING_ADDRESS: '주소 누락 (수용가번호 없음)',
  DUPLICATE_ADDRESS_WITHOUT_NUMBER: '수용가번호 없음: 이미 등록된 주소',
  CONSUMER_NUMBER_REQUIRED: '보완 처리에는 수용가번호가 필요합니다.',
};
type Result = {
  jobId: string;
  totalRows: number;
  inserted?: number;
  updated?: number;
  unchanged?: number;
  notFound?: number;
  rows?: { sheet: string; rowNumber: number; reason: string; fields?: string[] }[];
  duplicateInFile: number;
  alreadyExists?: number;
  invalid: number;
  hiddenRows?: number;
  skippedRows?: { sheet: string; rowNumber: number; reason: string; firstRowNumber?: number }[];
};
type PrunePlan = {
  planId: string;
  keepCount: number;
  deleteCount: number;
  photoCount: number;
  inspectionCount: number;
  protectedCount: number;
  documentJobCount: number;
  confirmation: string;
  hiddenRows?: number;
  visibleDuplicateNumbers?: number;
  hiddenRowsWithoutNumber?: number;
  unmatchedHiddenNumbers?: number;
  visibleRowsWithoutNumber?: number;
  hiddenRowsWithoutIdentity?: number;
  visibleDuplicateIdentities?: number;
  unmatchedHiddenIdentities?: number;
  sample: {
    id?: number;
    consumerNumber: string | null;
    middleBlock: string;
    name?: string;
    address?: string;
  }[];
};
export function ImportPanel() {
  const { refresh } = useWork();
  const [visibleOnly, setVisibleOnly] = useState(false);
  const [plan, setPlan] = useState<PrunePlan>();
  const [confirmation, setConfirmation] = useState('');
  const [pruneMessage, setPruneMessage] = useState('');
  const [mode, setMode] = useState<'upsert' | 'register' | 'repair'>('upsert');
  const [format, setFormat] = useState<'FINAL' | 'LEGACY'>('FINAL');
  const [file, setFile] = useState<File>();
  const [result, setResult] = useState<Result>();
  const [skipPage, setSkipPage] = useState(0);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const finalReconciliation = format === 'FINAL' && mode === 'upsert' && !visibleOnly;
  async function previewPrune() {
    if (!file) return;
    setBusy(true);
    setError('');
    setPlan(undefined);
    setConfirmation('');
    setPruneMessage('');
    try {
      const body = new FormData();
      body.append('file', file);
      body.append('format', format);
      const path = finalReconciliation
        ? '/admin/imports/prune/final-preview'
        : '/admin/imports/prune/preview';
      setPlan(await call<PrunePlan>(path, { method: 'POST', body }));
    } catch (e) {
      setError(e instanceof Error ? e.message : '삭제 미리보기 실패');
    } finally {
      setBusy(false);
    }
  }
  async function executePrune() {
    if (!plan) return;
    setBusy(true);
    setError('');
    try {
      const result = await call<{ deleted: number }>(
        `/admin/imports/prune/${plan.planId}/execute`,
        { method: 'POST', body: JSON.stringify({ confirmation }) },
      );
      setPruneMessage(
        `${result.deleted.toLocaleString()}건 삭제 완료. 저장소 파일은 순차 정리됩니다.`,
      );
      setPlan(undefined);
      setConfirmation('');
      await refresh();
    } catch (e) {
      setError(e instanceof Error ? e.message : '삭제 실패');
    } finally {
      setBusy(false);
    }
  }
  const rows =
    result?.rows ??
    (result?.skippedRows ?? []).filter(
      (row) => !['ALREADY_EXISTS', 'HIDDEN_ROW'].includes(row.reason),
    );
  return (
    <section className="import-panel">
      <h2 className="sr-only">수용가 Excel 등록</h2>
      <div className="import-options">
        <div>
          <label className="field">
            엑셀 양식
            <select
              value={format}
              disabled={busy}
              onChange={(e) => {
                setFormat(e.target.value as 'FINAL' | 'LEGACY');
                setPlan(undefined);
                setResult(undefined);
                setSkipPage(0);
                setError('');
                setConfirmation('');
              }}
            >
              <option value="FINAL">신규 양식 (최종본 · 3행 헤더)</option>
              <option value="LEGACY">구 양식 (기존 자료 · 2행 헤더)</option>
            </select>
          </label>
          <p>
            {format === 'FINAL'
              ? '신규 양식은 @@@수용가 전수(검침조사) 시트만 읽습니다. 월별 사용량과 참고 시트는 가져오지 않습니다.'
              : '구 양식은 기존 2행 헤더와 열 배치를 사용합니다. 월별 자료는 가져오지 않습니다.'}
          </p>
        </div>
        <div>
          <label className="field">
            업로드 방식
            <select
              value={mode}
              disabled={busy}
              onChange={(e) => {
                setMode(e.target.value as 'upsert' | 'register' | 'repair');
                setPlan(undefined);
                setResult(undefined);
                setSkipPage(0);
              }}
            >
              <option value="upsert">신규 등록 + 기존 기본정보 업데이트</option>
              <option value="register">신규 수용가 등록</option>
              <option value="repair">기존 수용가의 빈 기본정보 보완</option>
            </select>
          </label>
          <p>
            {mode === 'upsert'
              ? '수용가번호가 없으면 신규 등록만 합니다. 번호가 있으면 새 수용가는 등록하고 기존 수용가는 엑셀의 비어 있지 않은 기본정보로 업데이트합니다. 빈 값으로 기존 정보를 지우지 않습니다. 사진·현장 검침·정산·특이사항은 유지합니다. 좌표 변환에 쓰는 주소가 바뀌면 기존 좌표를 비웁니다. 이후 지도에서 주소로 좌표 등록을 다시 실행하세요. 번호 없는 기존 주소는 오류로 제외합니다.'
              : mode === 'repair'
                ? '수용가번호로만 기존 자료의 빈 기본정보를 보완합니다. 번호가 없는 행은 오류로 제외하며 주소로 기존 자료를 찾아 보완하지 않습니다. 기존 검침·사진·좌표를 유지합니다.'
                : '번호가 있으면 기존 수용가번호 기준으로 등록합니다. 번호가 없으면 이름 없이도 새주소로 등록할 수 있습니다. 이미 등록된 주소이거나 같은 파일에서 먼저 등록한 주소라면 해당 행은 오류로 제외하며 기존 자료를 수정하지 않습니다.'}
          </p>
        </div>
      </div>
      <label className="field">
        <span>
          <input
            type="checkbox"
            checked={visibleOnly}
            disabled={busy}
            onChange={(e) => {
              setVisibleOnly(e.target.checked);
              setPlan(undefined);
              setResult(undefined);
            }}
          />{' '}
          엑셀에서 보이는 행만 업로드
        </span>
      </label>
      <p>
        필터를 적용하고 저장한 XLSX를 사용하세요. 이 옵션은 필터 또는 수동으로 숨긴 행을 제외합니다.
        업로드만으로 기존 DB를 삭제하지 않습니다.
      </p>
      <form
        onSubmit={async (e) => {
          e.preventDefault();
          if (!file) return;
          setBusy(true);
          setError('');
          setResult(undefined);
          setPlan(undefined);
          setConfirmation('');
          setPruneMessage('');
          setSkipPage(0);
          try {
            const body = new FormData();
            body.append('file', file);
            body.append('visibleOnly', String(visibleOnly));
            body.append('format', format);
            body.append('updateExisting', String(mode === 'upsert'));
            setResult(
              await call<Result>(mode === 'repair' ? '/admin/imports/repair' : '/admin/imports', {
                method: 'POST',
                body,
              }),
            );
            await refresh();
          } catch (e) {
            setError(e instanceof Error ? e.message : '업로드 실패');
          } finally {
            setBusy(false);
          }
        }}
      >
        <input
          aria-label="수용가 Excel 파일"
          type="file"
          accept=".xlsx"
          disabled={busy}
          onChange={(e) => {
            setFile(e.target.files?.[0]);
            setResult(undefined);
            setPruneMessage('');
            setPlan(undefined);
            setConfirmation('');
          }}
        />
        <Button type="submit" className="primary-btn" disabled={busy || !file}>
          {busy
            ? '처리 중…'
            : mode === 'repair'
              ? '빈 기본정보 보완'
              : mode === 'upsert'
                ? '등록·업데이트'
                : '등록'}
        </Button>
      </form>
      {(visibleOnly || finalReconciliation) && (
        <section className="prune-panel" aria-label="수용가 삭제 미리보기">
          <h3>
            {finalReconciliation ? '최종본에 없는 수용가 정리' : '엑셀에서 숨긴 수용가만 DB 삭제'}
          </h3>
          {finalReconciliation ? (
            <p>
              최종본을 등록·업데이트한 뒤 같은 파일에 없는 기존 수용가를 확인할 수 있습니다. 숨긴
              행도 최종본에 포함된 것으로 봅니다.
            </p>
          ) : (
            <p>
              숨긴 행과 일치하는 기존 수용가만 삭제합니다. 번호가 있으면 수용가번호로, 번호가 없으면
              번호 미등록 자료 중 주소·이름으로 찾습니다. 파일에 없는 수용가와 보이는 행에도 있는
              수용가는 유지합니다. 이름 없는 번호 미등록 자료는 자동 삭제 대상에서 제외합니다. 신규
              등록의 주소 단독 기준을 삭제에 적용하지 않습니다.
            </p>
          )}
          <Button
            type="button"
            variant="outline"
            className="outline-btn"
            disabled={busy || !file || (finalReconciliation && !result)}
            onClick={() => void previewPrune()}
          >
            삭제 대상 미리보기
          </Button>
          {plan && (
            <div>
              <p>
                유지 {plan.keepCount.toLocaleString()}건 · 삭제 {plan.deleteCount.toLocaleString()}
                건
              </p>
              {!finalReconciliation && (
                <p>
                  파일 숨김 {plan.hiddenRows ?? 0}행 중 식별 정보 부족{' '}
                  {plan.hiddenRowsWithoutIdentity ?? plan.hiddenRowsWithoutNumber ?? 0}건 · 보이는
                  행과 중복 {plan.visibleDuplicateIdentities ?? plan.visibleDuplicateNumbers ?? 0}건
                  · DB에 없는 숨김 수용가{' '}
                  {plan.unmatchedHiddenIdentities ?? plan.unmatchedHiddenNumbers ?? 0}건은 삭제하지
                  않습니다.
                </p>
              )}
              <p>
                연결 사진 {plan.photoCount.toLocaleString()}장 · 검침{' '}
                {plan.inspectionCount.toLocaleString()}건 · 무효화할 한글 작업{' '}
                {plan.documentJobCount.toLocaleString()}건
              </p>
              <p>
                삭제 대상의 사진·검침·이력도 삭제합니다. 대상이 포함된 한글 작업은 유지 수용가가
                섞인 ZIP을 포함해 전체 삭제됩니다. 내려받은 파일은 회수되지 않습니다.
              </p>
              {plan.protectedCount > 0 && (
                <p role="alert">
                  확정·지급 정산 수용가 {plan.protectedCount}건이 포함돼 삭제 전체가 차단됩니다.
                </p>
              )}
              <details>
                <summary>삭제 대상 예시 (최대 50건)</summary>
                <ul>
                  {plan.sample.map((row) => (
                    <li key={row.id ?? row.consumerNumber ?? `${row.address}-${row.name}`}>
                      {row.consumerNumber ||
                        `${row.address || '주소 미기재'} · ${row.name || '이름 미기재'} (번호 미등록)`}{' '}
                      · {row.middleBlock || '중블록 없음'}
                    </li>
                  ))}
                </ul>
              </details>
              <label className="field">
                삭제 확인: {plan.confirmation}
                <input
                  value={confirmation}
                  disabled={busy || plan.protectedCount > 0}
                  onChange={(e) => setConfirmation(e.target.value)}
                  autoComplete="off"
                />
              </label>
              <Button
                type="button"
                variant="outline"
                className="outline-btn"
                disabled={
                  busy ||
                  !plan.deleteCount ||
                  plan.protectedCount > 0 ||
                  confirmation !== plan.confirmation
                }
                onClick={() => void executePrune()}
              >
                확인한 DB 수용가 영구 삭제
              </Button>
              <p>
                미리보기는 15분간 유효하며 DB가 변경되면 다시 확인해야 합니다. 삭제는 되돌릴 수
                없습니다.
              </p>
            </div>
          )}
          {pruneMessage && <p role="status">{pruneMessage}</p>}
        </section>
      )}
      {error && <p role="alert">{error}</p>}
      {result && (
        <>
          <p role="status">
            검사 {result.totalRows} ·{' '}
            {mode === 'repair'
              ? `보완 ${result.updated} · 변경 없음 ${result.unchanged} · 미등록 수용가 ${result.notFound}`
              : `등록 ${result.inserted} · 업데이트 ${result.updated ?? 0} · 변경 없음 ${result.unchanged ?? 0}`}{' '}
            · 파일 중복 {result.duplicateInFile} · 숨김 제외 {result.hiddenRows ?? 0} · 오류{' '}
            {result.invalid}
          </p>
          <details>
            <summary>
              {result.rows ? '전체 처리 결과' : '제외 행'} {rows.length}건
            </summary>
            <div style={{ maxHeight: 300, overflow: 'auto' }}>
              <table>
                <thead>
                  <tr>
                    <th>시트</th>
                    <th>행</th>
                    <th>사유</th>
                    <th>보완 필드 / 최초 행</th>
                  </tr>
                </thead>
                <tbody>
                  {rows.slice(skipPage * 100, (skipPage + 1) * 100).map((row, i) => (
                    <tr key={i}>
                      <td>{row.sheet}</td>
                      <td>{row.rowNumber}</td>
                      <td>{importReasonLabels[row.reason] ?? row.reason}</td>
                      <td>
                        {'fields' in row
                          ? row.fields?.join(', ') || '—'
                          : 'firstRowNumber' in row
                            ? (row.firstRowNumber ?? '—')
                            : '—'}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
            <button disabled={skipPage === 0} onClick={() => setSkipPage((p) => p - 1)}>
              이전
            </button>
            <span>{skipPage + 1} 페이지</span>
            <button
              disabled={(skipPage + 1) * 100 >= rows.length}
              onClick={() => setSkipPage((p) => p + 1)}
            >
              다음
            </button>
          </details>
        </>
      )}
    </section>
  );
}
