# FR!ZER JSON API (`/api/v1`)

최초 작성일: 2026-12-10.

재고·분류·요리 화면이 하는 일을 JSON으로 노출한다. 새 기능을 만들지 않고 화면과 같은 서비스
(`FoodRegistrationService`, `ItemEditService`, `FoodQuantityService`, `FoodDeleteService`,
`FoodCategoryService`, `CookingService`)와 이력 조회(`HistoryDao`)를 호출하므로 분류 필수 규칙,
수량 분리, 소유권, 요리 재료 차감, 이력 표시 규칙이 화면과 똑같이 동작한다.

- 모든 본문은 JSON이다. 날짜는 `yyyy-MM-dd`, 시각은 Asia/Seoul 오프셋이 붙은 ISO-8601
  (예: `2026-12-10T11:06:25+09:00`)이다.
- enum은 코드로 주고받고(`FRIDGE`, `CONSUME`, `COOKED`) 응답에는 한국어 표시 이름
  (`storageLabel`, `sourceLabel`)과 분류 이름(`categoryLabel`)이 함께 온다.

## 인증

`/api/**`는 **Bearer 토큰만** 인정한다. 브라우저 로그인 세션으로는 열리지 않는다.

```
Authorization: Bearer <FRIZER_API_TOKEN>
```

| 환경변수 | 의미 |
|---|---|
| `FRIZER_API_TOKEN` | API 토큰. **비어 있으면 API는 닫힌 상태**이고 모든 `/api/**` 요청이 401이다 |
| `FRIZER_API_USER` | 토큰이 인증될 기존 로그인 계정(기본 `frizer`) |

인증된 요청은 그 계정의 `AccountPrincipal`로 실행되므로, 응답과 쓰기는 그 계정이 소유한
데이터만 다룬다. 다른 계정의 항목 ID는 404다. 토큰이 틀리거나 없으면 화면처럼 로그인으로
리다이렉트하지 않고 JSON 401을 돌려준다.

Render에서는 대시보드의 Environment에 두 값을 넣고 재배포해야 한다. 값이 없으면 API만
닫히고 화면은 그대로 동작한다. `render.yaml`의 `FRIZER_LOGIN_USERNAME`(기본 `frizer`)과
같은 계정을 `FRIZER_API_USER`로 쓰면 된다.

## 오류

```json
{"code":"VALIDATION_FAILED","message":"입력 내용을 확인해줘.","fields":{"foodName":"음식명을 입력해 주세요."}}
```

| 상태 | code | 언제 |
|---|---|---|
| 400 | `VALIDATION_FAILED` | 필드 오류(`fields`), 업무 규칙 위반 |
| 400 | `MALFORMED_JSON` | 본문을 JSON으로 읽지 못함 |
| 400 | `INVALID_PARAMETER` / `MISSING_PARAMETER` / `INVALID_IDEMPOTENCY_KEY` | 쿼리·헤더 값 오류 |
| 401 | `AUTH_REQUIRED` / `INVALID_TOKEN` / `API_DISABLED` | 토큰 없음 / 틀림 / API 닫힘 |
| 403 | `API_USER_UNAVAILABLE` / `FORBIDDEN` | API 계정 미설정·비활성 / 권한 없음 |
| 404 | `NOT_FOUND` | 없거나 다른 계정의 항목·요리 |
| 405 | `METHOD_NOT_ALLOWED` | 지원하지 않는 메서드 |
| 409 | `STALE_ITEM` / `STALE_MASTER` / `NOT_CANCELLABLE` / `NOT_EDITABLE` / `GROUP_NOT_EMPTY` | 낙관적 잠금 충돌·취소 불가·남은 항목 |
| 415 | `UNSUPPORTED_MEDIA_TYPE` | `Content-Type: application/json`이 아님 |
| 500 | `INTERNAL_ERROR` | 서버 오류(내용은 노출하지 않음) |

컨트롤러까지 도달한 요청의 오류는 위 형식이다. 없는 경로(`/api/v1/unknown`)나 지원하지 않는 메서드처럼
매핑 단계에서 끝나는 요청은 Spring의 일반 오류 응답(JSON이면 `timestamp`·`status`·`error`·`path`)과
같은 상태 코드를 쓴다.

## 재고

### `GET /api/v1/inventory`

쿼리: `storage=ROOM|FRIDGE|FREEZER`, `warning=true`(확인 필요만), `ended=true`(종료된 항목만).
종료 목록에서는 화면과 같이 보관 위치·경고 필터를 쓰지 않는다.

```json
{
  "asOf": "2026-12-10",
  "filters": {"storage": "FRIDGE", "warning": false, "ended": false},
  "summary": {"items": 2, "masters": 2, "totalItems": 3, "warningItems": 1,
              "byStorage": {"FRIDGE": 1, "FREEZER": 1}},
  "items": [{
    "id": 12, "masterId": 7, "foodName": "우유",
    "storage": "FRIDGE", "storageLabel": "냉장실",
    "category": "김치", "categoryLabel": {"majorCode": "kimchi", "majorLabel": "김치",
      "minorCode": null, "minorLabel": null, "label": "김치"},
    "quantityAmount": 2, "quantityUnit": "개", "quantityText": "2개",
    "expiredAt": "2026-12-13", "sellByAt": null, "purchasedAt": null,
    "openedAt": null, "frozenAt": null,
    "openingStatus": "UNOPENED", "openingLabel": "미개봉", "openingConfirmedAt": null,
    "sourceType": "PURCHASE", "sourceLabel": "장보기",
    "freezeType": "NONE", "freezeLabel": "-",
    "status": "ACTIVE", "needsReview": false,
    "warningPaused": false, "warningPausedForever": false, "warningPausedUntil": null,
    "memo": null, "capacityText": null, "sourceMemo": null,
    "registrationQuantity": null,
    "createdAt": "2026-12-10T11:00:00+09:00", "updatedAt": "2026-12-10T11:00:00+09:00"
  }]
}
```

`summary.items`/`masters`는 필터를 적용한 결과, `totalItems`/`warningItems`는 같은 화면 범위 전체다.

### `GET /api/v1/inventory/{id}`

```json
{"item": { …위 항목… },
 "master": {"id": 7, "foodName": "우유", "category": "김치", "version": 3,
            "categoryLabel": {"majorCode": "kimchi", "majorLabel": "김치", "minorCode": null,
                              "minorLabel": null, "label": "김치"}},
 "quantity": {"version": 2, "cancellable": true, "lastHistoryId": 41, "lastAction": "CONSUME"}}
```

`quantity.version`은 수량 처리 요청에, `lastHistoryId`는 취소에 쓴다.

### `GET /api/v1/inventory/{id}/history`

그 구매 항목의 이력 전부를 **최신 순**으로 준다. 쿼리 파라미터는 없다.
종료(`DEPLETED`)된 항목도 같은 경로로 볼 수 있다.

```json
{
  "itemId": 12, "masterId": 7, "foodName": "우유", "status": "ACTIVE", "asOf": "2026-12-10",
  "quantity": {"version": 2, "cancellable": true, "lastHistoryId": 41, "lastAction": "CONSUME"},
  "events": [
    {"historyId": 41, "action": "CONSUME", "actionLabel": "소비",
     "occurredAt": "2026-12-10T20:12:33+09:00", "foodName": "우유", "summary": "모두 다 소비했어",
     "quantityText": "1개", "changeText": "-1개", "remainingText": "0개", "note": null,
     "storageBefore": "FRIDGE", "storageBeforeLabel": "냉장실",
     "storageAfter": "FRIDGE", "storageAfterLabel": "냉장실",
     "changes": [{"label": "수량", "value": "1개 → 0개"}],
     "cookingId": null, "cancellable": true, "merge": null},
    {"historyId": 40, "action": "UPDATE", "actionLabel": "수정",
     "occurredAt": "2026-12-10T19:40:02+09:00", "foodName": "우유", "summary": "보관 위치: 냉장실 → 냉동실",
     "quantityText": "1개", "changeText": null, "remainingText": null, "note": null,
     "storageBefore": "FRIDGE", "storageBeforeLabel": "냉장실",
     "storageAfter": "FREEZER", "storageAfterLabel": "냉동실",
     "changes": [{"label": "보관 위치", "value": "냉장실 → 냉동실"}],
     "cookingId": null, "cancellable": false, "merge": null},
    {"historyId": 12, "action": "CREATE", "actionLabel": "등록",
     "occurredAt": "2026-12-10T11:00:00+09:00", "foodName": "우유", "summary": "등록했어",
     "quantityText": "2개", "changeText": null, "remainingText": null, "note": null,
     "storageBefore": null, "storageBeforeLabel": null,
     "storageAfter": "FRIDGE", "storageAfterLabel": "냉장실",
     "changes": [{"label": "수량", "value": "2개"}, {"label": "보관 위치", "value": "냉장실"}],
     "cookingId": null, "cancellable": false, "merge": null}
  ]
}
```

- `action`은 `CREATE`|`UPDATE`|`CONSUME`|`DISCARD`|`CANCEL`|`FREEZE`|`MOVE`|`MERGE`|`SPLIT_OUT`|`SPLIT_IN`|`COOK_OUT`|`COOK_IN`이고
  `actionLabel`은 화면의 배지와 같은 한국어다(분리는 `분리`, 요리는 `요리`, 병합은 `병합`).
- `changeText`·`remainingText`·`note`는 수량을 바꾼 기록에만 있다. `note`는 미개봉 수량을
  나누거나 합쳤을 때의 설명이다.
- `changes`는 화면의 상세 필드와 같은 이름·값이다(수량, 보관 위치, 유통기한, 메모, 분류 등).
- `summary`는 화면의 홈 목록에 쓰는 한 줄 요약이다(예: `모두 다 소비했어`, `수정한 정보 2건`).
- `cancellable`은 **그 기록을 지금 취소할 수 있는지**다. 가장 최근 수량 처리이고 그 뒤에 수량·보관
  정보가 바뀌지 않았을 때만 `true`다(상세의 `quantity.cancellable`과 같은 규칙). 취소는
  `POST /api/v1/inventory/{id}/quantity`에 `action: CANCEL`과 `historyId`로 보낸다.
- `merge`는 병합 기록일 때 `{fromName, toName, targetId}`이고 아니면 `null`이다.
- `cookingId`가 있으면 `GET /api/v1/cooking/{id}`로 요리 기록을 볼 수 있다.
- 화면의 히스토리 목록은 간결하게 하려고 분리·요리로 생긴 내부 행 일부를 감추지만, 이 API는 항목
  하나에 일어난 일을 모두 준다.

### `POST /api/v1/inventory`

새 음식은 `categoryMajorCode`(필요한 대분류면 `categoryMinorCode`도)가 필수다.
기존 음식에 추가 구매는 `masterId`와 `masterVersion`(그룹 `version`)을 보낸다.

```json
{"foodName":"우유","storageType":"FRIDGE","quantityAmount":2,"quantityUnit":"개",
 "expiredAt":"2026-12-20","purchasedAt":"2026-12-09","openingStatus":"UNOPENED",
 "sourceType":"PURCHASE","memo":null,"capacityText":null,
 "categoryMajorCode":"kimchi","categoryMinorCode":null}
```

- 201 Created + `Location: /api/v1/inventory/{id}`. 본문은 상세와 같다.
- 같은 `Idempotency-Key`(UUID 헤더)로 다시 보내면 200과 원래 항목을 돌려주고 새로 만들지 않는다.
  같은 키에 다른 내용을 보내면 400이다.
- `warningPaused`, `warningPausedUntil`, `warningForever`, `freezeToday`, `freezeType`,
  `sellByAt`, `sourceMemo`도 화면과 같은 의미로 받는다.

### `PATCH /api/v1/inventory/{id}`

부분 수정이다. **보내지 않은 필드는 지금 값을 유지**하고, 빈 문자열은 그 값을 비운다.

```json
{"quantityAmount":1,"memo":"아침에 먹기","expectedUpdatedAt":"2026-12-10T11:00:00+09:00"}
```

- `expectedUpdatedAt`(상세의 `item.updatedAt`)은 필수다. 다르면 409 `STALE_ITEM`.
- 응답: `{"changed": true, "item": { …상세… }}`.
- `editMode":"partial"`은 현재 수량보다 적은 수량을 새 구매 항목으로 나눠 옮긴다.
- `merge:true`, `mergeTargetId`, `mergeTargetVersion`으로 다른 음식 그룹에 합칠 수 있다.
- 분류는 `categoryMajorCode`/`categoryMinorCode`로만 바꾼다(자유 입력 `category`는 표시 문자열).

### `POST /api/v1/inventory/{id}/quantity`

```json
{"action":"CONSUME","version":2,"quantity":1,"remainingOpening":"UNOPENED"}
```

- `action`: `CONSUME` | `DISCARD` | `CANCEL`. `version`은 상세의 `quantity.version`이며 필수다.
- 남은 수량이 있고 개봉 여부가 정해지지 않은 개수 단위에서는 화면처럼 `remainingOpening`
  (`UNOPENED`|`OPENED`)이 필요하다. 개봉 수량을 나눌 때는 `openedQuantity` 또는 `openingMode`(`AUTO`|`ALL`)를 쓴다.
- `CANCEL`은 `historyId`(상세의 `quantity.lastHistoryId`)가 필요하고, 그 사이 수량·보관 정보가
  바뀌었으면 409 `NOT_CANCELLABLE`이다.
- 응답: `{"historyId": 42, "action": "CONSUME", "quantityText": "1개",
  "separatedItemId": null, "item": { …상세… }}`.

### `DELETE /api/v1/inventory/{id}`

쿼리 `deleteMaster=true|false`(기본: 이 항목이 그룹의 마지막이면 그룹도 삭제).
화면과 같은 물리 삭제이며 그 항목의 이력도 함께 지운다. 남은 항목이 있는데 `deleteMaster=true`면
409 `GROUP_NOT_EMPTY`다.

```json
{"itemId": 12, "foodName": "우유", "historyCount": 3, "masterRemoved": true}
```

## 분류

### `GET /api/v1/categories`

```json
{"majors":[{"code":"meat","label":"육류","example":"소고기·돼지고기·닭고기 등",
  "requiresMinor":true,"minors":[{"code":"meat_beef","label":"소고기","example":"부위는 음식명으로 구별해줘."}]}]}
```

## 요리

### `GET /api/v1/cooking/choices`

요리에 쓸 수 있는 재료(수량과 단위가 있는 보관 항목)와 그 `version`이다.

```json
[{"foodId":12,"masterId":7,"foodName":"우유","category":"김치",
  "categoryLabel":{"majorCode":"kimchi","majorLabel":"김치","minorCode":null,"minorLabel":null,"label":"김치"},
  "storage":"FRIDGE","storageLabel":"냉장실","quantityAmount":2,"quantityUnit":"개",
  "quantityText":"2개","version":2}]
```

### `POST /api/v1/cooking/preview`

저장 전 확인. 재고를 바꾸지 않는다.

```json
{"foodName":"카레","quantityAmount":4,"quantityUnit":"인분","storageType":"FRIDGE",
 "cookedAt":"2026-12-10","categoryMajorCode":"dish","categoryMinorCode":"dish_soup",
 "consumedAmount":1,
 "ingredients":[{"foodId":12,"version":2,"amount":1}]}
```

```json
{"foodName":"카레","quantityAmount":4,"quantityUnit":"인분","quantityText":"4인분",
 "consumedAmount":1,"remainingText":"3인분",
 "ingredients":[{"foodId":12,"foodName":"우유","version":2,"usedAmount":1,"usedText":"1개",
                 "remainingAmount":1,"remainingText":"1개"}]}
```

### `POST /api/v1/cooking`

위와 같은 본문으로 요리를 기록하고 재료를 차감한다. 201 Created +
`Location: /api/v1/cooking/{id}`. 같은 `Idempotency-Key`로 다시 보내면 200과 이전 기록을
돌려주고 재료를 두 번 차감하지 않는다.

```json
{"cooking": {"id":"5f0f…","resultFoodId":31,"foodName":"카레",
             "quantityAmount":4,"originalQuantityAmount":4,"quantityUnit":"인분","quantityText":"4인분",
             "cookedAt":"2026-12-10","version":0,"resultExists":true,
             "createdAt":"2026-12-10T11:10:00+09:00"},
 "ingredients":[{"foodId":12,"foodName":"우유","quantityUnit":"개","usedAmount":1,"usedText":"1개",
                 "beforeAmount":2,"afterAmount":1,"beforeText":"2개","afterText":"1개",
                 "historyId":88,"itemExists":true}]}
```

- 결과 음식은 새 음식(`categoryMajorCode` 필수) 또는 기존 그룹(`masterId`+`masterVersion`)이다.
- `consumedAmount`는 만든 뒤 바로 먹은 양이며 별도 소비 기록으로 남는다.
- 재료의 `version`이 오래됐거나 사용량이 잔량보다 크면 400과 함께 아무것도 저장되지 않는다.

### `GET /api/v1/cooking/{id}`

위 `POST /api/v1/cooking`의 응답과 같은 모양이다. 없거나 다른 계정의 기록이면 404.

## 범위 밖

- 요리 수량 정정(`/cooking/{id}/correct`)과 요리 기록 취소·삭제는 이번 API에 없다.
- 엑셀 일괄 등록, 이동·분리·합치기의 목록 동작, 이력 **검색**(기간·음식명 조건, 전체 히스토리 목록),
  관리자 오류 로그는 화면에만 있다. 항목 하나의 이력은 `GET /api/v1/inventory/{id}/history`로 볼 수 있다.
