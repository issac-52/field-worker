# 백엔드 실행 및 API 안내

백엔드 로컬 실행, 최초 관리자 생성, 인증 흐름과 API 사용 안내다. Java 21 **JDK**(`javac` 포함), Gradle Wrapper 9.6.0, Docker 25 이상과 PostgreSQL 17을 사용한다. 운영 배포는 [EC2 자동 배포](EC2_AUTOMATIC_DEPLOYMENT.md)를 따른다.

## 로컬 실행

```bash
# 저장소 루트. 기존 운영 Compose와 별개인 로컬 DB만 실행한다.
docker compose up -d postgres
cd backend
cp .env.example .env
set -a
. ./.env
set +a
bash gradlew test bootJar --no-daemon
```

Spring은 `.env`를 자동으로 읽지 않는다. Windows는 같은 값을 PowerShell `$env:...`로 설정한다. 기본 local DB는 localhost:5432/fieldwork, 사용자 fieldwork_app이며 `.env.example` 비밀번호는 기존 로컬 Compose와 맞춘 개발용 값이다.

최초 ADMIN은 HTTP 회원가입 대신 별도 명령으로 만든다. 아래 세 값을 환경변수로 주입한 상태에서 실행한다. 실제 비밀번호를 명령행 인자·Git·로그에 기록하지 않는다.

- `BOOTSTRAP_ADMIN_USERNAME` (영문/숫자/밑줄/점/하이픈 3~32자)
- `BOOTSTRAP_ADMIN_NAME` (1~40자)
- `BOOTSTRAP_ADMIN_PASSWORD` (8~64자, BCrypt 제한상 UTF-8 72바이트 이하)

```bash
java -jar build/libs/fieldwork-backend-0.1.0-SNAPSHOT.jar \
  --spring.main.web-application-type=none --app.bootstrap-admin=true
# ADMIN이 이미 있으면 실패하며 기존 계정을 덮어쓰지 않는다.
# 초기화 전용 환경변수는 일반 서버 실행 전에 제거한다.
unset BOOTSTRAP_ADMIN_USERNAME BOOTSTRAP_ADMIN_NAME BOOTSTRAP_ADMIN_PASSWORD
java -jar build/libs/fieldwork-backend-0.1.0-SNAPSHOT.jar
```

기본 API 포트는 8080. `PORT`, `DB_PASSWORD`, `ALLOWED_ORIGINS`는 환경변수로 변경할 수 있다. 실제 운영은 `prod` 프로필과 `DB_URL`, `DB_USER`, `DB_PASSWORD`, R2 변수를 사용한다. local 사진은 `LOCAL_PHOTO_ROOT` 아래 비공개 파일로 저장하며 URL로 디렉터리를 직접 공개하지 않는다.

## 로그인과 CSRF

JSON 응답은 `success/code/message/data`다. 로그인만 form-urlencoded를 사용한다.

1. `GET /api/auth/csrf` → `data.headerName`과 `data.token`; 세션 쿠키를 보존한다.
2. `POST /api/auth/login`, `Content-Type: application/x-www-form-urlencoded`, `username=...&password=...`, CSRF 헤더 포함.
3. 로그인 시 세션 ID와 CSRF 토큰이 교체된다. 다시 `/api/auth/csrf`를 조회한다.
4. `GET /api/me`의 `mustChangePassword=true`면 일반 업무 API는 403 `PASSWORD_CHANGE_REQUIRED`.
5. `PATCH /api/auth/password` JSON `{"currentPassword":"...","newPassword":"..."}` + CSRF 헤더.
6. 비밀번호 변경은 모든 이전 세션을 무효화하므로 새 비밀번호로 다시 로그인한다.
7. 모든 POST/PUT/PATCH/DELETE에 현재 CSRF 토큰을 보낸다. 로그아웃은 `POST /api/auth/logout`.

쿠키는 HttpOnly, SameSite=Lax, 30분 유휴 만료이며 prod는 Secure다. `X-Demo-Role`은 인증 수단이 아니다. 비활성화·비밀번호 초기화·본인 변경은 DB 인증 버전을 올리며 이전 세션은 다음 요청에서 차단된다. 이미 진행 중인 요청을 소급 취소하는 방식은 아니다.

## API 목록

| 영역 | 엔드포인트 | 권한/설명 |
| --- | --- | --- |
| 상태 | GET `/api/health` | 공개; 애플리케이션 고정 응답 |
| 인증 | GET `/api/auth/csrf`, POST `/api/auth/login`, POST `/api/auth/logout` | 세션/CSRF |
| 본인 | GET `/api/me`, `/api/auth/me`; PATCH `/api/auth/password` | 비밀번호 변경 전에도 허용 |
| 사용자 | GET `/api/users` | ADMIN 전체, WORKER 본인 |
| 계정 | GET/POST `/api/admin/investigators`; PATCH `/{id}`; POST `/{id}/reset-password` | ADMIN; 기존 프론트 계약 |
| Import | POST `/api/admin/imports`; GET `/api/admin/imports/{jobId}` | ADMIN; multipart `file`; 결과 영구 보존 |
| 현장 | GET `/api/blocks`, `/api/sites`, `/api/sites/{id}`, `/api/site-summary` | 인증; 목록 기본20/최대100 |
| 특이사항 | PATCH `/api/sites/{id}/special-condition` | `code`, `description` |
| 비고 | PATCH `/api/sites/{id}/note` | 기존 `{note}` 계약 |
| 검침 | POST `/api/sites/{id}/measurements`; PATCH `/{phase}` | 생성 `phase/date/reading/workerId`; 수정 `date/reading/expectedUpdatedAt` |
| 검침 이력 | GET `/api/sites/{id}/measurements/{phase}/history?beforeId=...` | 본인 기록 또는 ADMIN; 최대100, nextCursor |
| 사진 | POST `/api/sites/{id}/photos` | multipart `file`, `slot` |
| 사진 교체/삭제 | PUT/DELETE `/api/sites/{id}/photos/{photoId}` | 업로더 또는 ADMIN; PUT은 multipart `file` |
| 사진 조회 | GET `/api/sites/{id}/photos/{photoId}/content` | 인증; 비공개 원본 프록시 |
| 사진 이력 | GET `/api/admin/photo-history`, `/api/admin/photo-history/excel`, `/api/photo-events` | ADMIN; 관리자 목록·엑셀 및 외부 동기화 |
| 지도 | GET `/api/map-sites`, `/api/map-clusters` | 인증; 화면 영역 내 마커와 집계 |
| 단가 | GET/POST `/api/fee-rules`, PATCH `/api/fee-rules/{id}` | ADMIN |
| 정산 | GET `/api/settlements` | ADMIN; 전체 필터 범위 집계 |
| 본인 실적 | GET `/api/my-settlements` | 본인만, 금액 제외 |
| 소급 조정 | POST `/api/admin/fee-adjustments/preview`, POST/GET `/api/admin/fee-adjustments` | ADMIN; OPEN 건만, 사유/전후금액 영구 기록 |
| 정산 확정/지급 | POST `/api/admin/settlements/confirm`, `/pay` | ADMIN; `{inspectionIds:[...]}`, 최대1000건 |
| Excel | GET `/api/exports/sites.xlsx` | ADMIN; 실제 XLSX 스트리밍 |
| 기존 Export 계약 | GET `/api/exports/sites` | ADMIN; 기존 PageResponse와 photoSlots |

목록·요약은 블록, 검색어(`q`), 상태, 내 작업(`ownWork`), 검침일(`workDate`), 시작 사진 누락(`missingStartPhotos`), 좌표 없음(`missingCoordinates`), 특이사항(`specialCondition`) 조건을 받는다. START 기록과 원경·시작 근경 사진이 모두 있으면 시작검침완료이며 END 기록이 있으면 검침완료다. 지도는 현재 화면 영역의 좌표를 별도로 조회한다. 주소 변환과 지도 조회 조건은 [지도 API 변경 기록](../frontend/API_CONTRACT.md#지도-영역-조회-2026-11-09)을 참고한다.

정산 필터는 중/소블록, workerId, phase, startDate/endDate(양끝 포함), page/pageSize. 확정 시 날짜·금액을 별도 스냅샷으로 보존하므로 이후 검침 정정으로 정산 기간/금액이 바뀌지 않는다. 검침 내용 정정과 단가 설정은 분리된다. 취소·재개방은 제공하지 않는다.

## Excel Import

```bash
# 로그인 쿠키 파일과 로그인 이후 발급받은 CSRF 토큰을 사용한다.
curl -b cookies.txt -H "X-CSRF-TOKEN: $CSRF_TOKEN" \
  -F 'file=@/private/path/input.xlsx' http://localhost:8080/api/admin/imports
```

- `format=FINAL`은 `@@@수용가 전수(검침조사)` 시트에서 3행 헤더를 사용한다. `LEGACY`는 2행 헤더를 사용하고 기존 M:AW 월별 자료를 무시한다. API 기본값은 `LEGACY`이며 관리자 화면 기본값은 `FINAL`이다.
- `updateExisting=true`이면 기존 번호의 비어 있지 않은 기본정보를 반영한다. 빈 값만 채우려면 번호가 있는 파일을 `/api/admin/imports/repair`로 보낸다. `visibleOnly=true`는 XLSX에 숨겨진 행을 제외한다.
- 업로드 한도는 파일 50MB, 최대 50,000행이다. 번호의 선행 0은 보존하고 파일 안의 중복 번호는 첫 행을 사용한다. 번호 없는 신규 행은 주소 중복과 누락을 검사한다.
- 양식과 오류 코드, 삭제 미리보기는 [최종 Excel 양식](FINAL_EXCEL_IMPORT.md), [숨김 행 업로드와 삭제](VISIBLE_EXCEL_AND_PRUNE.md)를 참고한다.


## 사진과 R2

슬롯은 OVERVIEW/START_CLOSEUP/END_CLOSEUP/TEMPORARY/EXTRA_1/EXTRA_2, 현장당 각1장, 총6장이다. JPEG/PNG만 허용하며 파일10MB·25메가픽셀 이하, 실제 디코딩으로 검증한다. 현재 WebP는 지원하지 않으므로 프론트가 JPEG/PNG로 변환해야 한다.

```bash
curl -b cookies.txt -H "X-CSRF-TOKEN: $CSRF_TOKEN" \
  -F slot=OVERVIEW -F file=@test.png http://localhost:8080/api/sites/1/photos
```

prod는 local 저장 모드를 거부한다. 비공개 R2 버킷과 `R2_ENDPOINT`, `R2_BUCKET`, `R2_ACCESS_KEY_ID`, `R2_SECRET_ACCESS_KEY`를 외부에서 주입한다. 버킷을 공개하지 않는다. 원본 조회는 세션 인증된 API를 거친다. 기존 사진 ID는 교체 후에도 유지되며 조건부 다운로드와 변경 이벤트를 지원한다. [사진 변경 이력 계약](../frontend/API_CONTRACT.md#관리자-사진-변경-이력)을 참고한다.

교체/삭제 객체는 DB outbox에 기록하고 60초 간격으로 재시도한다. DB 롤백 시 새 객체는 보상 삭제한다. 프로세스가 업로드와 DB 커밋 사이에서 강제 종료되는 경우의 고아 객체 정기 대조는 아직 제공하지 않는다. 실제 R2 계정 연결은 이번 환경에서 검증하지 못했다.

## 테스트

```bash
cd backend
bash gradlew clean test assemble --no-daemon
# 원본 파일 없이도 합성 20,000건, 동시 Import, 인증/권한, 검침, 사진, 정산, XLSX 검증

# 명시적으로 실행할 때만 개인정보 원본을 일회성 PostgreSQL에 넣는다.
FIELDWORK_EXCEL_PATH=/private/path/input.xlsx bash gradlew manualExcelTest --no-daemon
```

`manualExcelTest`는 일반 test에서 제외하는 별도 수동 작업이며 파일 경로가 없으면 실패한다. 일반 테스트를 조건부 skip으로 통과시키지 않는다. 원본/개인정보 결과는 커밋하지 않는다. Testcontainers가 임시 DB를 정리한다. V1은 수정하지 않았으며 V2~V7만 추가했다.

클라우드 환경에서는 기본 JRE 대신 작업 폴더 JDK21을 사용했고, Gradle에 환경 프록시와 시스템 CA를 지정했다. 이는 환경 설정이며 저장소에 프록시/자격 증명을 고정하지 않았다. Docker 29와의 호환은 테스트 전용 `docker-java.properties`의 API 1.44로 맞췄다.

## 운영 반영 전

사용자 검토 후 별도 배포 절차를 진행한다. 실제 Flyway 이력·백업·DB 권한·세션 쿠키 HTTPS·Workers `/api/*` 프록시의 Cookie/Set-Cookie/CSRF 전달·R2 접근을 배포 환경에서 확인해야 한다. 운영 스키마 변경/EC2 부하 검증/원격 CI/실제 R2 연결/프론트 통합 배포는 이번 작업에서 실행하지 않았다.


### HWPX 대량 생성 설정

2026-11-12 개선 버전은 추가 설정 없이 묶음당 200건·동시2건·활성 대기100ms를 사용한다. 기존 개별 캐시와 진행 중 완료 묶음을 재사용한다. 선택 환경변수/메모리 고려/복귀 값은 [HWPX 안내](HWPX_EXPORT.md#대량-생성-성능-설정-2026-11-12), 실험 조건은 [측정 보고서](performance/2026-11-12-hwpx/REPORT.md)를 참고한다. 환경변수 수정 시 서비스 재시작이 필요하다.
