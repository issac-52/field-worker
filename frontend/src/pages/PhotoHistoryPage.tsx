import { useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { call } from '../api/client';
import { Button } from '../components/ui/button';

type Entry = {
  id: number;
  changedAt: string;
  siteId: number;
  consumerNumber: string | null;
  slot: string;
  action: string;
  actorName: string;
  actorId: number;
};
type Page = { items: Entry[]; nextCursor: number | null };
const date = new Intl.DateTimeFormat('ko-KR', {
  timeZone: 'Asia/Seoul',
  dateStyle: 'short',
  timeStyle: 'medium',
});

export function PhotoHistoryPage() {
  const [cursors, setCursors] = useState<number[]>([]);
  const before = cursors.at(-1);
  const history = useQuery({
    queryKey: ['photo-history', before],
    queryFn: () => call<Page>('/admin/photo-history' + (before ? '?before=' + before : '')),
  });
  const next = history.data?.nextCursor;
  return (
    <section className="panel admin-pad photo-history">
      <div className="panel-title">
        <h1>사진 변경 이력</h1>
        <Button asChild variant="outline">
          <a href="/api/admin/photo-history/excel" download>
            전체 엑셀 다운로드
          </a>
        </Button>
      </div>
      {history.isPending ? (
        <p role="status">불러오는 중…</p>
      ) : history.isError ? (
        <p role="alert">
          {history.error.message} <Button onClick={() => void history.refetch()}>다시 시도</Button>
        </p>
      ) : history.data.items.length === 0 ? (
        <p className="empty">기록된 사진 변경이 없습니다.</p>
      ) : (
        <div style={{ overflowX: 'auto' }}>
          <table aria-label="사진 변경 이력">
            <thead>
              <tr>
                {[
                  '변경 시각 (한국시간)',
                  '수용가번호',
                  '수용가 ID',
                  '사진 구분',
                  '변경',
                  '작업자',
                ].map((h) => (
                  <th key={h}>{h}</th>
                ))}
              </tr>
            </thead>
            <tbody>
              {history.data.items.map((e) => (
                <tr key={e.id}>
                  <td>{date.format(new Date(e.changedAt))}</td>
                  <td>{e.consumerNumber || '미등록'}</td>
                  <td>{e.siteId}</td>
                  <td>{e.slot}</td>
                  <td>{e.action}</td>
                  <td>
                    {e.actorName} (#{e.actorId})
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      {(before || next) && (
        <nav className="pagination" aria-label="이력 페이지">
          <Button disabled={!before} onClick={() => setCursors((c) => c.slice(0, -1))}>
            이전
          </Button>
          <span>{cursors.length + 1} 페이지</span>
          <Button disabled={!next} onClick={() => next && setCursors((c) => [...c, next])}>
            다음
          </Button>
        </nav>
      )}
    </section>
  );
}
