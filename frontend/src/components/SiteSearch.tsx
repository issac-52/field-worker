import { BlockFilters } from './BlockFilters';
import { Button } from './ui/button';
import { Input } from './ui/input';
import { Search, X } from 'lucide-react';
import { highlightedCondition, SPECIAL_CONDITIONS } from '../lib/specialCondition';
import { useRef } from 'react';
import { useWork } from '../context/work';

export function SiteSearch() {
  const {
    middle,
    small,
    query,
    setQuery,
    filter,
    setFilter,
    ownWork,
    setOwnWork,
    missingStartPhotos,
    setMissingStartPhotos,
    missingCoordinates,
    setMissingCoordinates,
    workDate,
    setWorkDate,
    specialCondition,
    setSpecialCondition,
  } = useWork();
  const input = useRef<HTMLInputElement>(null);
  return (
    <>
      <div className="search-panel">
        <div className="search-field">
          <Search size={19} aria-hidden="true" />
          <Input
            ref={input}
            type="search"
            enterKeyHint="search"
            aria-label="수용가 검색"
            value={query}
            onChange={(e) => setQuery(e.target.value)}
            placeholder="성명, 주소, 관리번호, 기물번호 검색"
          />
          {query && (
            <Button
              variant="ghost"
              type="button"
              size="icon"
              className="search-clear"
              aria-label="검색어 지우기"
              onClick={() => {
                setQuery('');
                input.current?.focus();
              }}
            >
              <X size={17} aria-hidden="true" />
            </Button>
          )}
        </div>
      </div>
      <details className="site-filter-panel">
        <summary>
          조회 필터{' '}
          {[
            middle || small,
            filter !== '전체',
            ownWork,
            missingStartPhotos,
            missingCoordinates,
            workDate,
            specialCondition,
          ].filter(Boolean).length || ''}
        </summary>
        <BlockFilters />
        <div className="filters compact-filters" aria-label="검침 상태">
          {['전체', '미처리', '시작검침완료', '검침완료'].map((status) => (
            <Button
              variant="ghost"
              key={status}
              className={filter === status ? 'selected' : ''}
              aria-pressed={filter === status}
              aria-label={status}
              onClick={() => {
                setFilter(status);
                if (status !== '전체' && highlightedCondition(specialCondition))
                  setSpecialCondition('');
              }}
            >
              {status === '시작검침완료' ? '시작 완료' : status}
            </Button>
          ))}
        </div>
        <div className="site-work-filters">
          <label>
            검침일{' '}
            <Input type="date" value={workDate} onChange={(e) => setWorkDate(e.target.value)} />
          </label>
          <label>
            특이사항
            <select
              value={specialCondition}
              onChange={(e) => {
                setSpecialCondition(e.target.value);
                if (highlightedCondition(e.target.value)) setFilter('전체');
              }}
            >
              <option value="">전체</option>
              {Object.entries(SPECIAL_CONDITIONS).map(([code, label]) => (
                <option key={code} value={code}>
                  {label}
                </option>
              ))}
            </select>
          </label>
          <label>
            검침 담당
            <select
              value={ownWork ?? ''}
              onChange={(e) => {
                const value = e.target.value;
                setOwnWork(
                  value === 'ANY' || value === 'START' || value === 'END' ? value : undefined,
                );
              }}
            >
              <option value="">전체 조사자</option>
              <option value="ANY">내가 작업한 수용가</option>
              <option value="START">내가 시작검침한 수용가</option>
              <option value="END">내가 종료검침한 수용가</option>
            </select>
          </label>
          <div className="filter-checks">
            <label title="시작검침 기록은 있지만 원경 또는 시작 근경 사진이 없는 수용가">
              <input
                type="checkbox"
                checked={missingStartPhotos}
                onChange={(e) => setMissingStartPhotos(e.target.checked)}
              />
              시작 사진 누락
            </label>
            <label title="좌표가 없어 지도에 표시되지 않는 수용가">
              <input
                type="checkbox"
                checked={missingCoordinates}
                onChange={(e) => setMissingCoordinates(e.target.checked)}
              />
              좌표 없음
            </label>
          </div>
        </div>
      </details>
    </>
  );
}
