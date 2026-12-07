# 수도관리 운영 API · 사진 연동 계약

문서 기준일 **2026-12-02**. 운영 주소는 `https://field-worker-demo.incyso.workers.dev`입니다. 기존 관리자 로그인 세션의 쿠키를 GET 요청에 사용합니다.

사진 변경 이력은 **기능이 운영에 배포된 이후 서버에서 처리한 변경**부터 기록됩니다. 첫 연동에서는 현재 사진 목록을 한 번 받아 기준 데이터를 만듭니다.

## 현재 사진 목록

| 요청 | 응답에서 사용할 항목 |
| --- | --- |
| `GET /api/exports/sites?page=1&pageSize=100` | `data.items`, `data.totalPages`. `middleBlockId`, `smallBlockId`로 범위를 지정할 수 있습니다. 각 수용가의 `id`, `photoSlots`, `photosUpdatedAt`을 읽습니다. |
| `GET /api/sites/{siteId}` | `data.photos[]`에 `id`, `slot`, `url`, `uploadedAt`, `uploadedBy`(계정 ID), `sizeBytes`, `sha256`이 있습니다. `data.photosUpdatedAt`은 마지막 사진 변경 시각입니다. |
| `GET /api/sites/{siteId}/photos/{photoId}/content` | 현재 이미지 바이너리를 반환합니다. |

`uploadedAt`과 `photosUpdatedAt`은 서버 기준 ISO 8601 UTC입니다. `photosUpdatedAt`은 마지막 사진을 삭제해도 갱신되며 기존에 변경 시각을 확인할 수 없는 수용가는 `null`일 수 있습니다. 기존 사진의 `sha256`은 첫 이미지 다운로드 때 계산되므로 초기 조회에서는 `null`일 수 있습니다.

## 변경 이벤트 이어받기

관리자 전용 `GET /api/photo-events`를 사용합니다. HTTP 200 JSON의 바깥 구조는 `{success, code, message, data}`입니다.

1. 초기 목록 조회를 **시작하기 전 UTC 시각**을 기록합니다. 기준 데이터를 만든 뒤 그 시각을 `since`로 지정해 초기 조회 중 생긴 변경까지 반영합니다. 예시 요청은 `GET /api/photo-events?since=2026-12-02T00:00:00Z&pageSize=100`입니다. `since` 경계 시각은 포함되며 `pageSize`는 1~500, 기본은 100입니다.
2. `data.items`를 `eventId` 오름차순으로 처리합니다. 성공하면 `nextCursor`를 저장하고 다음 요청에 **같은 `since`와 `after=<nextCursor>`**를 보냅니다. `hasMore: true`이면 즉시 다음 페이지를 받습니다. `false`이면 같은 위치에서 다음 주기에 재개합니다. 빈 페이지의 `nextCursor`는 요청의 `after`와 같습니다.
3. 재시도할 때는 `eventId`로 중복 적용을 막습니다. 이벤트 시각 `at`은 촬영 시각이 아닌 서버 반영 시각입니다.

`data` 예시입니다.

```json
{
  "items": [
    {
      "eventId": 185,
      "siteId": 42,
      "middleBlockId": "M1",
      "slot": "OVERVIEW",
      "action": "REPLACED",
      "photoId": 73,
      "previousPhotoId": 73,
      "at": "2026-12-02T00:01:30Z",
      "workerId": 5,
      "workerName": "예시 조사자"
    }
  ],
  "nextCursor": 185,
  "hasMore": false
}
```

| `action` | 클라이언트 처리 |
| --- | --- |
| `CREATED` | 이벤트의 사진 ID로 현재 파일을 내려받아 수용가의 해당 슬롯에 반영합니다. |
| `REPLACED` | 재촬영 전후 사진 ID가 같으므로 `eventId`로 재촬영을 감지합니다. 같은 슬롯의 현재 파일을 내려받습니다. 같은 바이트를 다시 업로드하면 해시는 동일할 수 있습니다. |
| `DELETED` | 해당 사진 ID가 로컬에 남아 있으면 제거합니다. 같은 슬롯에 이미 다른 ID가 반영돼 있다면 새 사진을 유지합니다. |

파일 URL은 그 사진 ID의 **현재 이미지**를 반환합니다. 이벤트 처리 전에 이후 교체가 일어났다면 더 최신 파일이 반환될 수 있습니다. `404`이면 이미 삭제된 사진일 수 있으므로 수용가 상세의 현재 슬롯 상태와 대조합니다.

## 조건부 다운로드

파일 응답의 `ETag`를 큰따옴표까지 포함해 저장합니다. 다음 요청의 `If-None-Match`에 같은 값을 보내면 같은 내용일 때 **HTTP 304**가 반환되므로 로컬 파일을 사용합니다. 내용이 바뀌면 **HTTP 200**과 이미지 및 새 `ETag`를 받습니다. `Last-Modified`는 현재 파일의 서버 업로드 시각입니다.
