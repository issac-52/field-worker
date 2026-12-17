import { useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { call } from '../api/client';
import { Button } from '../components/ui/button';

type Entry = {
  id: number;
  changedAt: string;
  siteId: number;
  consumerNumber: string | null;
  middleBlockId: string | null;
  smallBlockId: string | null;
  managementNo: string | null;
  meterNo: string | null;
  siteExists: boolean;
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
  const [filters, setFilters] = useState('');
  const before = cursors.at(-1);
  const history = useQuery({
    queryKey: ['photo-history', filters, before],
    queryFn: () => {
      const params = new URLSearchParams(filters);
      if (before) params.set('before', String(before));
      return call<Page>('/admin/photo-history?' + params);
    },
  });
  const next = history.data?.nextCursor;
  return (
    <section className="panel admin-pad photo-history">
      <div className="panel-title">
        <h1>사진 변경 이력</h1>
        <Button asChild variant="outline">
          <a href={'/api/admin/photo-history/excel' + (filters ? '?' + filters : '')} download>
            {filters ? '조회 결과 엑셀 다운로드' : '전체 엑셀 다운로드'}
          </a>
        </Button>
      </div>
      <form
        className="photo-history-filters"
        onSubmit={(e) => {
          e.preventDefault();
          const form = e.currentTarget;
          const params = new URLSearchParams();
          for (const [key, value] of new FormData(form))
            if (typeof value === 'string' && value.trim()) params.set(key, value.trim());
          if ((params.get('startDate') || '') > (params.get('endDate') || '9999-12-31')) {
            const end = form.elements.namedItem('endDate') as HTMLInputElement;
            end.setCustomValidity('종료일은 시작일 이후로 선택하세요.');
            end.reportValidity();
            end.setCustomValidity('');
            return;
          }
          setFilters(params.toString());
          setCursors([]);
        }}
        onReset={() => {
          setFilters('');
          setCursors([]);
        }}
      >
        <label>
          시작일
          <input type="date" name="startDate" />
        </label>
        <label>
          종료일
          <input type="date" name="endDate" />
        </label>
        <label>
          중블록
          <input name="middleBlockId" placeholder="중블록명" />
        </label>
        <label>
          소블록
          <input name="smallBlockId" placeholder="소블록명" />
        </label>
        <Button className="primary-btn" type="submit">
          조회
        </Button>
        <Button className="outline-btn" type="reset" variant="outline">
          초기화
        </Button>
      </form>
      {history.isPending ? (
        <p role="status">불러오는 중…</p>
      ) : history.isError ? (
        <p role="alert">
          {history.error.message}{' '}
          <Button className="primary-btn" onClick={() => void history.refetch()}>
            다시 시도
          </Button>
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
                  '중블록',
                  '소블록',
                  '관리번호',
                  '계량기번호',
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
                <tr
                  key={e.id}
                  className={e.siteExists ? 'linked-history' : undefined}
                  onClick={
                    e.siteExists
                      ? () => {
                          location.hash = 'detail/' + e.siteId;
                        }
                      : undefined
                  }
                >
                  <td>{date.format(new Date(e.changedAt))}</td>
                  <td>{e.consumerNumber || '미등록'}</td>
                  <td>
                    {e.siteExists ? (
                      <a href={'#detail/' + e.siteId} onClick={(ev) => ev.stopPropagation()}>
                        {e.siteId}
                      </a>
                    ) : (
                      e.siteId + ' (삭제됨)'
                    )}
                  </td>
                  <td>{e.middleBlockId || '—'}</td>
                  <td>{e.smallBlockId || '—'}</td>
                  <td>{e.managementNo || '—'}</td>
                  <td>{e.meterNo || '—'}</td>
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
          <Button
            className="primary-btn"
            disabled={!before}
            onClick={() => setCursors((c) => c.slice(0, -1))}
          >
            이전
          </Button>
          <span>{cursors.length + 1} 페이지</span>
          <Button
            className="primary-btn"
            disabled={!next}
            onClick={() => next && setCursors((c) => [...c, next])}
          >
            다음
          </Button>
        </nav>
      )}
    </section>
  );
}
