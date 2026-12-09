import { useState } from 'react';
import { useInfiniteQuery } from '@tanstack/react-query';
import { call } from '../api/client';
import { Button } from './ui/button';

type Entry = {
  id: number;
  actorName: string;
  changedAt: string;
  changes: { field: string; before: string | null; after: string | null }[];
  repeatCondition: string | null;
};
type Page = { items: Entry[]; nextCursor: number | null };

const CHANGE_DATE = new Intl.DateTimeFormat('ko-KR', {
  timeZone: 'Asia/Seoul',
  dateStyle: 'short',
  timeStyle: 'short',
});

export function WorksiteHistory({ siteId }: { siteId: number }) {
  const [open, setOpen] = useState(false);
  const history = useInfiniteQuery({
    queryKey: ['worksite-history', siteId],
    enabled: open,
    initialPageParam: 0,
    queryFn: ({ pageParam, signal }) =>
      call<Page>(`/admin/sites/${siteId}/changes${pageParam ? `?before=${pageParam}` : ''}`, {
        signal,
      }),
    getNextPageParam: (page) => page.nextCursor ?? undefined,
  });
  const entries = history.data?.pages.flatMap((page) => page.items) ?? [];

  return (
    <details className="panel admin-pad" onToggle={(event) => setOpen(event.currentTarget.open)}>
      <summary className="cursor-pointer font-semibold">변경 이력</summary>
      {open && (
        <div className="mt-3">
          {history.isPending && <p role="status">변경 이력을 불러오는 중…</p>}
          {history.isError && (
            <p className="form-error" role="alert">
              {history.error.message}{' '}
              <Button type="button" variant="outline" onClick={() => void history.refetch()}>
                다시 조회
              </Button>
            </p>
          )}
          {history.isSuccess && entries.length === 0 && <p>기록된 변경 이력이 없습니다.</p>}
          <ol className="divide-y divide-border">
            {entries.map((entry) => (
              <li key={entry.id} className="py-3">
                <div className="flex flex-wrap items-baseline gap-x-3 gap-y-1">
                  <strong>{entry.actorName}</strong>
                  <time className="muted" dateTime={entry.changedAt}>
                    {CHANGE_DATE.format(new Date(entry.changedAt))}
                  </time>
                </div>
                {entry.changes.length === 0 ? (
                  <p className="mt-1 text-sm">
                    {entry.repeatCondition
                      ? `${entry.repeatCondition} 재기록`
                      : '표시할 변경 항목이 없습니다.'}
                  </p>
                ) : (
                  <ul className="mt-2 space-y-2">
                    {entry.changes.map((change) => (
                      <li className="rounded-md bg-muted p-2 text-sm" key={change.field}>
                        <strong>{change.field}</strong>
                        <dl className="mt-1 grid grid-cols-[auto_minmax(0,1fr)] gap-x-2 gap-y-1">
                          <dt className="muted">변경 전</dt>
                          <dd className="whitespace-pre-wrap break-words">
                            {change.before ?? '미기재'}
                          </dd>
                          <dt className="muted">변경 후</dt>
                          <dd className="whitespace-pre-wrap break-words">
                            {change.after ?? '미기재'}
                          </dd>
                        </dl>
                      </li>
                    ))}
                  </ul>
                )}
              </li>
            ))}
          </ol>
          {history.hasNextPage && (
            <Button
              type="button"
              variant="outline"
              disabled={history.isFetching}
              onClick={() => void history.fetchNextPage()}
            >
              {history.isFetchingNextPage ? '불러오는 중…' : '이력 더 보기'}
            </Button>
          )}
        </div>
      )}
    </details>
  );
}
