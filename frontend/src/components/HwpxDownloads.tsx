import type { Phase } from '../types';
import { useState } from 'react';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { call, ApiError, query } from '../api/client';
import { Button } from './ui/button';

type Job = {
  id: string;
  title: string;
  groupedByBlock?: boolean;
  status: string;
  total: number;
  completed: number;
  error: string;
  parts: { part: number; firstOrdinal: number; lastOrdinal: number }[];
};
type History = Pick<Job, 'id' | 'title' | 'groupedByBlock' | 'status' | 'total' | 'completed'> & {
  createdAt: string;
};
const labels: Record<string, string> = {
  QUEUED: '대기 중',
  RUNNING: '생성 중',
  READY: '완료',
  FAILED: '실패',
  CANCELLED: '취소됨',
  DELETING: '삭제 중',
};
export function HwpxDownloads({
  siteId,
  middleBlock,
  smallBlock,
}: {
  siteId?: number;
  middleBlock?: string;
  smallBlock?: string;
}) {
  const client = useQueryClient();
  const [groupedByBlock, setGroupedByBlock] = useState(false);
  const [workDate, setWorkDate] = useState('');
  const [inspectionPhase, setInspectionPhase] = useState<Phase | ''>('');
  const [title, setTitle] = useState('지방상수도 현대화사업 성과측정을 위한');
  const [open, setOpen] = useState(false);
  const [jobId, setJobId] = useState<string>();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const history = useQuery({
    queryKey: ['document-jobs'],
    enabled: open,
    queryFn: () => call<History[]>('/exports/cards'),
    refetchInterval: (q) =>
      q.state.data?.some((item) => ['QUEUED', 'RUNNING', 'DELETING'].includes(item.status))
        ? 2000
        : false,
  });
  const job = useQuery({
    queryKey: ['document-job', jobId],
    queryFn: () => call<Job>(`/exports/cards/${jobId}`),
    enabled: open && !!jobId,
    refetchInterval: (q) =>
      q.state.error instanceof ApiError && q.state.error.status === 404
        ? false
        : ['QUEUED', 'RUNNING', 'DELETING'].includes(q.state.data?.status ?? '')
          ? 2000
          : false,
  });
  async function downloadPhotos() {
    setBusy(true);
    setError('');
    const filters = query({
      siteId,
      middleBlock,
      smallBlock,
      workDate: siteId ? undefined : workDate,
      inspectionPhase: !siteId && workDate ? inspectionPhase : undefined,
    });
    try {
      await call('/exports/photos/check' + filters);
      const link = document.createElement('a');
      link.href = '/api/exports/photos' + filters;
      link.download = '';
      link.click();
    } catch (e) {
      setError(e instanceof Error ? e.message : '사진 다운로드 실패');
    } finally {
      setBusy(false);
    }
  }
  async function create() {
    setBusy(true);
    setError('');
    try {
      const result = await call<{ id: string }>('/exports/cards', {
        method: 'POST',
        body: JSON.stringify({
          siteId,
          middleBlock: middleBlock || undefined,
          smallBlock: smallBlock || undefined,
          title: title.trim(),
          workDate: !siteId && workDate ? workDate : undefined,
          inspectionPhase: !siteId && workDate && inspectionPhase ? inspectionPhase : undefined,
          groupedByBlock: !siteId && groupedByBlock,
        }),
      });
      setJobId(result.id);
      await client.invalidateQueries({ queryKey: ['document-jobs'] });
    } catch (e) {
      setError(e instanceof Error ? e.message : '문서 생성 요청 실패');
    } finally {
      setBusy(false);
    }
  }
  async function manage(id: string, action: 'cancel' | 'delete') {
    if (
      action === 'delete' &&
      !window.confirm(
        '이 작업과 생성 결과를 삭제할까요? 진행 중이면 취소하며 다른 작업이 사용하는 문서는 유지합니다.',
      )
    )
      return;
    setBusy(true);
    setError('');
    try {
      await call(`/exports/cards/${id}${action === 'cancel' ? '/cancel' : ''}`, {
        method: action === 'cancel' ? 'POST' : 'DELETE',
      });
      if (action === 'delete' && jobId === id) setJobId(undefined);
      await client.invalidateQueries({ queryKey: ['document-jobs'] });
      await client.invalidateQueries({ queryKey: ['document-job', id] });
    } catch (e) {
      setError(e instanceof Error ? e.message : '작업 변경 실패');
    } finally {
      setBusy(false);
    }
  }
  async function download() {
    setBusy(true);
    setError('');
    try {
      await call(`/exports/cards/${jobId}/download-check`);
      const anchor = document.createElement('a');
      anchor.href = `/api/exports/cards/${jobId}/download`;
      anchor.download = '검침카드-전체.zip';
      document.body.appendChild(anchor);
      anchor.click();
      anchor.remove();
    } catch (e) {
      setError(e instanceof Error ? e.message : '다운로드 실패');
    } finally {
      setBusy(false);
    }
  }
  return (
    <details
      className="admin-disclosure hwpx-disclosure"
      onToggle={(e) => setOpen(e.currentTarget.open)}
    >
      <summary>한글 검침카드 생성 · 사진 ZIP 다운로드</summary>
      <section className="panel hwpx-panel" aria-label="한글 검침카드 생성 및 다운로드">
        <p>
          {siteId ? '이 수용가' : smallBlock || middleBlock || '전체 수용가'}의 검침카드를
          생성합니다. 원경·시작 근경·완료 근경 사진을 넣고 위치도는 비워 둡니다.
        </p>
        {!siteId && (
          <div className="site-work-filters">
            <label>
              검침일 (선택)
              <input
                type="date"
                value={workDate}
                onChange={(event) => setWorkDate(event.target.value)}
                disabled={busy}
              />
            </label>
            <label>
              검침 단계
              <select
                value={workDate ? inspectionPhase : ''}
                onChange={(event) => setInspectionPhase(event.target.value as Phase | '')}
                disabled={busy || !workDate}
              >
                <option value="">시작·종료 전체</option>
                <option value="START">시작검침</option>
                <option value="END">종료검침</option>
              </select>
            </label>
          </div>
        )}
        {!siteId && (
          <label className="field">
            파일 구성
            <select
              value={groupedByBlock ? 'block' : 'site'}
              onChange={(event) => setGroupedByBlock(event.target.value === 'block')}
              disabled={busy}
            >
              <option value="site">수용가별 개별 파일</option>
              <option value="block">소블록별 한 파일 (수용가당 한 페이지)</option>
            </select>
          </label>
        )}
        <label className="field">
          문서 상단 사업명
          <input
            value={title}
            maxLength={100}
            onChange={(e) => setTitle(e.target.value)}
            disabled={busy}
          />
        </label>
        <Button
          className="primary-btn"
          onClick={() => void create()}
          disabled={busy || !title.trim()}
        >
          검침카드 생성 요청
        </Button>
        <Button
          className="outline-btn"
          variant="outline"
          disabled={busy}
          onClick={() => void downloadPhotos()}
        >
          사진만 ZIP 다운로드
        </Button>
        <p className="form-help">
          화면을 닫아도 생성은 계속됩니다. 변경 없는 문서는 재사용하며, 생성이 완료되면 전체를 ZIP
          하나로 내려받습니다. 파일은 7일간 보관합니다. 사진·정보 변경 후에는 다시 생성해 주세요.
        </p>
        {(error || job.error || history.error) && (
          <p role="alert" className="form-error">
            {error || job.error?.message || history.error?.message}
          </p>
        )}
        {job.isFetching && !job.data && <p role="status">작업을 확인하는 중…</p>}
        {job.data && (
          <div aria-live="polite">
            <p>
              {job.data.groupedByBlock ? '소블록별' : '수용가별'} ·{' '}
              {labels[job.data.status] ?? job.data.status} · {job.data.completed.toLocaleString()} /{' '}
              {job.data.total.toLocaleString()}건
            </p>
            <div className="hwpx-parts">
              {['QUEUED', 'RUNNING'].includes(job.data.status) && (
                <Button
                  variant="outline"
                  className="outline-btn"
                  disabled={busy}
                  onClick={() => void manage(job.data!.id, 'cancel')}
                >
                  생성 취소
                </Button>
              )}
              {job.data.status !== 'DELETING' && (
                <Button
                  variant="outline"
                  className="outline-btn"
                  disabled={busy}
                  onClick={() => void manage(job.data!.id, 'delete')}
                >
                  생성 결과 삭제
                </Button>
              )}
            </div>
            <p className="form-help">
              취소는 처리 중인 한 건이 끝난 뒤 멈춥니다. 결과 삭제는 다른 작업이 사용하는 문서를
              보존하며 저장소 삭제는 순차 처리됩니다.
            </p>
            {job.data.error && <p className="form-error">{job.data.error}</p>}
            <Button
              variant="outline"
              className="outline-btn"
              disabled={busy || job.data.status !== 'READY'}
              onClick={() => void download()}
            >
              {busy
                ? '다운로드 준비 중…'
                : `전체 ${job.data.total.toLocaleString()}건 ZIP 다운로드`}
            </Button>
          </div>
        )}
        <details>
          <summary>최근 생성 요청 (보관 기간 7일)</summary>
          <ul>
            {history.data?.map((item) => (
              <li key={item.id}>
                <Button variant="ghost" className="text-btn" onClick={() => setJobId(item.id)}>
                  {item.groupedByBlock ? '소블록별' : '수용가별'} ·{' '}
                  {new Date(item.createdAt).toLocaleString('ko-KR')} · {item.total.toLocaleString()}
                  건 보기 · {labels[item.status] ?? item.status} · {item.completed.toLocaleString()}
                  건 처리
                </Button>
                {['QUEUED', 'RUNNING'].includes(item.status) && (
                  <Button
                    variant="outline"
                    className="outline-btn"
                    disabled={busy}
                    onClick={() => void manage(item.id, 'cancel')}
                  >
                    생성 취소
                  </Button>
                )}
                {item.status !== 'DELETING' && (
                  <Button
                    variant="outline"
                    className="outline-btn"
                    disabled={busy}
                    onClick={() => void manage(item.id, 'delete')}
                  >
                    결과 삭제
                  </Button>
                )}
              </li>
            ))}
          </ul>
        </details>
      </section>
    </details>
  );
}
