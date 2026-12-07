import { createElement } from 'react';
import { renderToStaticMarkup } from 'react-dom/server';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { expect, it } from 'vitest';
import { PHOTO_LABEL } from '../src/types';
import { ADMIN_PAGES } from '../src/hooks/useHashRoute';
import { PhotoHistoryPage } from '../src/pages/PhotoHistoryPage';

it('exposes an admin route, displays an audit entry and exports all pages', () => {
  expect(ADMIN_PAGES).toContain('photo-history');
  const client = new QueryClient();
  client.setQueryData(['photo-history', '', undefined], {
    items: [
      {
        id: 9,
        siteId: 4,
        siteExists: true,
        middleBlockId: '가상블록',
        meterNo: 'M-123',
        consumerNumber: '000012',
        slot: '원경사진',
        action: '교체',
        actorName: '가상 작업자',
        actorId: 1,
        changedAt: '2026-11-30T22:00:00Z',
      },
    ],
    nextCursor: 9,
  });
  const html = renderToStaticMarkup(
    createElement(QueryClientProvider, { client }, createElement(PhotoHistoryPage)),
  );
  for (const value of [
    '000012',
    '가상블록',
    'M-123',
    'href="#detail/4"',
    '원경사진',
    '교체',
    '가상 작업자',
    '다음',
    'href="/api/admin/photo-history/excel"',
  ])
    expect(html).toContain(value);
  client.clear();
});

it('labels the existing replacement photo slots in order', () => {
  expect(PHOTO_LABEL.EXTRA_1).toBe('계량기 교체 전');
  expect(PHOTO_LABEL.EXTRA_2).toBe('계량기 교체 후');
});
