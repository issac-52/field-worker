import { ClosedSurveyCheck } from '../components/ClosedSurveyCheck';
import { useSession } from '../context/session';
import { saveSite } from '../offline/storage';
import { ConsumerNumberEditor } from '../components/ConsumerNumberEditor';
import { HwpxDownloads } from '../components/HwpxDownloads';
import { Button } from '../components/ui/button';
import { useEffect, useState } from 'react';
import { ArrowLeft, ArrowRight, MapPin, MapPinned, ShieldCheck } from 'lucide-react';
import { useWork } from '../context/work';
import { StatusBadge } from '../components/StatusBadge';
import { InspectionPanel } from '../components/inspection/InspectionPanel';
import { FieldRevisitNotice } from '../components/FieldRevisitNotice';
import { MeasurementEditor } from '../components/inspection/MeasurementEditor';
import { NoteEditor } from '../components/inspection/NoteEditor';
import { PhotoEditor } from '../components/inspection/PhotoEditor';
import { formatDate, formatWon } from '../lib/format';
import { LIVE_PHOTO_SLOTS, PHOTO_SLOTS } from '../types';
import {
  highlightedCondition,
  specialConditionText,
  SPECIAL_CONDITIONS,
} from '../lib/specialCondition';
import type { Phase } from '../types';

const VISIT_DATE = new Intl.DateTimeFormat('ko-KR', {
  timeZone: 'Asia/Seoul',
  dateStyle: 'short',
  timeStyle: 'short',
});

export function SiteDetailPage() {
  const { user, openOffline } = useSession();
  const { target: site, navigate, role } = useWork();
  const [phase, setPhase] = useState<Phase>('START');
  const [editor, setEditor] = useState<'measurement' | 'note' | 'consumerNumber'>();
  useEffect(() => {
    if (!user || !site || !navigator.serviceWorker) return;
    const remember = () => {
      if (navigator.onLine) void saveSite(user, site).catch(() => {});
    };
    remember();
    navigator.serviceWorker.addEventListener('controllerchange', remember);
    return () => navigator.serviceWorker.removeEventListener('controllerchange', remember);
  }, [user, site]);
  if (!site) return <p className="loading">불러오는 중...</p>;
  const primaryInfo: [string, string | undefined][] = [
    ['수용가번호', site.consumerNumber || '미등록'],
    ['계량기번호', site.meterNo],
    ['관리번호', site.managementNo],
    ['중블록 / 소블록', [site.middleBlockId, site.zone].filter(Boolean).join(' / ')],
  ];
  const extraInfo: [string, string | undefined][] = [
    ['급수전번호', site.waterNo],
    ['업종', site.industry],
    ['봉인여부', site.sealed == null ? '미확인' : site.sealed ? '봉인' : '미봉인'],
    ['급수구역', site.supplyArea],
    ['기존 주소', site.oldAddress],
    ['상호', site.businessName],
    ['구경', site.meterDiameter],
    ['가구수', site.householdCount],
    ['계량기 유무', site.meterPresenceRaw],
    ['비고 (엑셀)', site.importRemark],
    ['하 (원본)', site.sewerRaw],
    ['기존 검침담당', site.sourceReader],
    ['정례검침일', site.regularReadingDay],
    ['위도', site.latitude == null ? '미등록' : String(site.latitude)],
    ['경도', site.longitude == null ? '미등록' : String(site.longitude)],
  ];
  return (
    <>
      <Button variant="ghost" className="back" onClick={() => navigate('sites')}>
        <ArrowLeft size={17} />
        수용가 목록
      </Button>
      <section className="detail-head">
        <div>
          <h1>
            {site.name || '성명 미기재'} <StatusBadge site={site} />
          </h1>
          <p>
            <MapPin size={15} />
            {site.address}
          </p>
        </div>
        <Button
          variant="outline"
          className="outline-btn detail-map-link"
          onClick={() => navigate('map')}
        >
          <MapPinned size={16} />
          지도 보기
        </Button>
      </section>
      <div className="detail-layout">
        <div className="detail-main">
          <ClosedSurveyCheck site={site} key={site.id} />
          {site.fieldRevisit && (
            <FieldRevisitNotice key={site.id} siteId={site.id} revisit={site.fieldRevisit} />
          )}
          <section className="panel info-panel site-primary-info">
            <div className="panel-title">
              <h3>수용가 기본정보</h3>
              <span className="readonly">
                <ShieldCheck size={14} />
                읽기 전용
              </span>
            </div>
            <InfoGrid rows={primaryInfo} />
            <details className="site-extra-info">
              <summary>세부정보 더 보기</summary>
              <InfoGrid rows={extraInfo} />
            </details>
            {role === 'ADMIN' && !site.consumerNumber && (
              <Button
                variant="outline"
                className="outline-btn"
                onClick={() => setEditor('consumerNumber')}
              >
                수용가번호 등록
              </Button>
            )}
          </section>

          <InspectionPanel
            site={site}
            phase={phase}
            setPhase={setPhase}
            admin={role === 'ADMIN'}
            onMeasure={() => setEditor('measurement')}
          />
          <section className="panel photos-panel">
            <div className="panel-title">
              <h3>현장 사진</h3>
              <span className="muted">
                {site.photos.length}/{(__MOCKS_ENABLED__ ? PHOTO_SLOTS : LIVE_PHOTO_SLOTS).length}개
                영역
              </span>
            </div>
            <PhotoEditor key={site.id} site={site} inline onClose={() => {}} />
          </section>
          <section className="panel note-panel">
            <div className="panel-title">
              <h3>특이사항</h3>
              <Button variant="ghost" className="text-btn" onClick={() => setEditor('note')}>
                수정
                <ArrowRight size={14} />
              </Button>
            </div>
            <p>
              <span
                className={
                  highlightedCondition(site.specialCondition?.code) ? 'condition-badge' : undefined
                }
                data-condition={highlightedCondition(site.specialCondition?.code)}
              >
                {specialConditionText(site.specialCondition) || '등록된 특이사항이 없습니다.'}
              </span>
            </p>
            {[
              { title: '호폐 방문 기록', visits: site.closedVisits },
              { title: '위치불명 방문 기록', visits: site.locationUnknownVisits },
            ].map(({ title, visits }) =>
              visits?.length ? (
                <details className="site-extra-info" key={title} open>
                  <summary>
                    {title} (최근 {visits.length}건)
                  </summary>
                  <ul className="closed-visit-list">
                    {visits.map((visit) => (
                      <li key={visit.id}>
                        <strong>{visit.actorName}</strong>
                        <span>{SPECIAL_CONDITIONS[visit.code]}</span>
                        <time dateTime={visit.recordedAt}>
                          {VISIT_DATE.format(new Date(visit.recordedAt))}
                        </time>
                      </li>
                    ))}
                  </ul>
                </details>
              ) : null,
            )}
          </section>
          {role === 'ADMIN' && !__MOCKS_ENABLED__ && (
            <HwpxDownloads key={site.id} siteId={site.id} />
          )}
          {user && (
            <div className="offline-prepare">
              <Button className="outline-btn" variant="outline" onClick={openOffline}>
                오프라인 전송 대기 확인
              </Button>
            </div>
          )}
        </div>
        <aside className="detail-side">
          <section className="panel summary-card">
            <div className="panel-title">
              <h3>진행 상태</h3>
            </div>
            <div className="timeline">
              {(['START', 'END'] as const).map((value) => (
                <div className="timeline-step" key={value}>
                  <div>
                    <strong>{value === 'START' ? '시작단계' : '종료단계'}</strong>
                    <small>
                      {site.inspections[value]
                        ? formatDate(site.inspections[value].date)
                        : '대기 중'}
                    </small>
                  </div>
                </div>
              ))}
            </div>
            {role === 'ADMIN' && (
              <div className="summary-footer">
                <span>작업비 합계</span>
                <strong>
                  {formatWon((site.inspections.START?.fee ?? 0) + (site.inspections.END?.fee ?? 0))}
                </strong>
              </div>
            )}
          </section>
        </aside>
      </div>
      {editor === 'measurement' && (
        <MeasurementEditor
          key={`${site.id}-${phase}`}
          site={site}
          phase={phase}
          onClose={() => setEditor(undefined)}
        />
      )}
      {editor === 'consumerNumber' && (
        <ConsumerNumberEditor siteId={site.id} onClose={() => setEditor(undefined)} />
      )}
      {editor === 'note' && <NoteEditor site={site} onClose={() => setEditor(undefined)} />}
    </>
  );
}

function InfoGrid({ rows }: { rows: [string, string | undefined][] }) {
  return (
    <dl className="info-grid">
      {rows.map(([label, value]) => (
        <div key={label}>
          <dt>{label}</dt>
          <dd>{value || '미기재'}</dd>
        </div>
      ))}
    </dl>
  );
}
