import { useSession } from '../../context/session';
import { Button } from '../ui/button';
import { useEffect, useRef, useState, type ReactNode } from 'react';
import {
  ClipboardList,
  Coins,
  Droplets,
  FileText,
  House,
  LayoutDashboard,
  MapPinned,
  Menu,
  ShieldCheck,
  Users,
  Wallet,
} from 'lucide-react';
import { useWork } from '../../context/work';
import { PAGE_TITLES } from '../../hooks/useHashRoute';
import type { Page } from '../../hooks/useHashRoute';
import type { Role } from '../../types';

const WORK_NAV = [
  { page: 'home', label: '대시보드', Icon: LayoutDashboard },
  { page: 'sites', label: '수용가 관리', Icon: ClipboardList },
  { page: 'map', label: '현장 지도', Icon: MapPinned },
] as const;
const ADMIN_NAV = [
  { page: 'admin', label: '관리자 메뉴', Icon: Users },
  { page: 'investigators', label: '조사자 관리', Icon: Users },
  { page: 'fees', label: '작업비 관리', Icon: Coins },
  { page: 'settlements', label: '정산 내역', Icon: Wallet },
  { page: 'photo-history', label: '사진 변경 이력', Icon: ClipboardList },
  { page: 'reports', label: '문서 출력', Icon: FileText },
] as const;

function Brand() {
  return (
    <>
      <div className="brand-mark">
        <Droplets size={22} />
      </div>
      <b>수도관리</b>
    </>
  );
}

function NavItem({
  target,
  label,
  children,
}: {
  target: Page;
  label: string;
  children: ReactNode;
}) {
  const { page, navigate } = useWork();
  const active = page === target || (target === 'sites' && page === 'detail');
  return (
    <Button
      variant="ghost"
      className={`navbtn ${active ? 'active' : ''}`}
      aria-current={active ? 'page' : undefined}
      onClick={() => navigate(target)}
    >
      {children}
      <span>{label}</span>
    </Button>
  );
}

export function AppShell({ children }: { children: ReactNode }) {
  const { page, role, switchDemoRole, switchingRole } = useWork();
  const { user, logout, changePassword, openOffline } = useSession();
  const accountMenu = useRef<HTMLDetailsElement>(null);
  useEffect(() => {
    function closeOutside(event: PointerEvent) {
      const menu = accountMenu.current;
      if (menu?.open && event.target instanceof Node && !menu.contains(event.target))
        menu.open = false;
    }
    document.addEventListener('pointerdown', closeOutside);
    return () => document.removeEventListener('pointerdown', closeOutside);
  }, []);
  const [accountError, setAccountError] = useState('');
  const [loggingOut, setLoggingOut] = useState(false);
  const admin = role === 'ADMIN';
  return (
    <div className="app-shell">
      <aside className="sidebar">
        <div className="brand">
          <Brand />
        </div>
        <nav className="side-menu" aria-label="전체 메뉴">
          <div className="side-label">현장 업무</div>
          {WORK_NAV.map(({ page, label, Icon }) => (
            <NavItem key={page} target={page} label={label}>
              <Icon size={19} />
            </NavItem>
          ))}
          {admin && (
            <>
              <div className="side-label sub">관리</div>
              {ADMIN_NAV.filter((item) => !__MOCKS_ENABLED__ || item.page !== 'photo-history').map(
                ({ page, label, Icon }) => (
                  <NavItem key={page} target={page} label={label}>
                    <Icon size={19} />
                  </NavItem>
                ),
              )}
            </>
          )}
        </nav>
        <div className="sidebar-bottom">
          <div className="side-profile">
            <div className="avatar">{__MOCKS_ENABLED__ ? (admin ? '관' : '김') : '?'}</div>
            <div>
              <b>{__MOCKS_ENABLED__ ? (admin ? '관리자' : '김민수') : user?.name}</b>
              <small>
                {__MOCKS_ENABLED__ ? (admin ? '관리자' : '조사자') : admin ? '관리자' : '조사자'}
              </small>
            </div>
          </div>
        </div>
      </aside>
      <div className="main-area">
        <header className="topbar">
          <div className="mobile-brand">
            <Brand />
          </div>
          <div className="crumb">
            수도관리 <span>/</span>
            <b>{PAGE_TITLES[page]}</b>
          </div>
          <div className="top-actions">
            {__MOCKS_ENABLED__ ? (
              <>
                <span className="demo-label">MOCK</span>
                <span className="role-switch">
                  <ShieldCheck size={15} />
                  {admin ? '관리자' : '조사자'}
                </span>
              </>
            ) : (
              <details
                className="account-menu"
                ref={accountMenu}
                onKeyDown={(event) => {
                  if (event.key !== 'Escape' || !event.currentTarget.open) return;
                  event.currentTarget.open = false;
                  event.currentTarget.querySelector('summary')?.focus();
                }}
              >
                <summary className="role-switch">
                  <ShieldCheck size={15} />
                  {admin ? '관리자' : '조사자'}
                </summary>
                <div className="account-options">
                  <Button variant="outline" size="sm" className="outline-btn" onClick={openOffline}>
                    오프라인 작업
                  </Button>
                  <Button
                    variant="outline"
                    size="sm"
                    className="outline-btn"
                    onClick={changePassword}
                  >
                    비밀번호 변경
                  </Button>
                  <Button
                    variant="outline"
                    size="sm"
                    className="outline-btn"
                    disabled={loggingOut}
                    onClick={async () => {
                      setLoggingOut(true);
                      setAccountError('');
                      try {
                        await logout();
                      } catch (error) {
                        setAccountError(
                          error instanceof Error ? error.message : '로그아웃에 실패했습니다.',
                        );
                        setLoggingOut(false);
                      }
                    }}
                  >
                    {loggingOut ? '로그아웃 중…' : '로그아웃'}
                  </Button>
                  {accountError && <p role="alert">{accountError}</p>}
                </div>
              </details>
            )}
          </div>
        </header>
        <main className="content">
          {__DEMO_SWITCH_ENABLED__ && (
            <section className="demo-role-panel" aria-label="시연 전용 화면 전환">
              <div>
                <strong>시연 전용 · 실제 권한 인증 아님</strong>
                <p>
                  가상 데이터와 Mock API만 사용합니다. 실제 계정으로 로그인하지 않습니다.
                  새로고침하면 작업자 화면과 초기 데이터로 돌아갑니다.
                </p>
              </div>
              <label>
                시연 화면
                <select
                  aria-label="시연 화면"
                  value={role}
                  disabled={switchingRole}
                  onChange={(event) => void switchDemoRole(event.target.value as Role)}
                >
                  <option value="WORKER">작업자 화면 (Mock)</option>
                  <option value="ADMIN">관리자 화면 (Mock)</option>
                </select>
              </label>
            </section>
          )}
          {__MOCKS_ENABLED__ && (
            <p className="demo-notice">가상 데이터 시연 · 저장 내용은 새로고침 시 초기화됩니다.</p>
          )}
          {children}
        </main>
      </div>
      <nav className="bottom-nav" aria-label="주요 메뉴">
        <NavItem target="home" label="홈">
          <House size={22} />
        </NavItem>
        <NavItem target="sites" label="수용가">
          <ClipboardList size={22} />
        </NavItem>
        <NavItem target="map" label="지도">
          <MapPinned size={22} />
        </NavItem>
        {admin && (
          <NavItem target="admin" label="관리">
            <Menu size={22} />
          </NavItem>
        )}
      </nav>
    </div>
  );
}
