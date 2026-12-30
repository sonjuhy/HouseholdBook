# HouseholdBook 개발 및 개선 히스토리 (`history.md`)

이 문서는 **HouseholdBook (`com.budget.householdbook`, v0.0.1)** 안드로이드 애플리케이션의 초기 설계·구현부터 UI/UX 고도화, 한국어 가독성 개선, Firebase 실시간 클라우드 연동, 그리고 구글 계정 로그인 및 파트너 초대 시스템 구축까지의 전체 과정을 시간순으로 기록한 문서입니다.

---

## 1단계: 프로젝트 기반 구축 및 핵심 도메인 구현

### 1.1. 기술 스택 및 아키텍처 구성
- **플랫폼 및 빌드 환경**: Android (`minSdk = 26`, `targetSdk = 37`, `compileSdk = 37`), Kotlin 2.2.10, Jetpack Compose (Material 3)
- **오프라인 퍼스트 아키텍처 (Offline-First SSOT)**:
  - 모든 데이터의 단일 진실 공급원(SSOT)을 로컬 **Room DB (`AppDatabase`)**에 두어 인터넷 연결이 없어도 모든 기능이 100% 동작하도록 설계
  - 의존성 주입: **Koin (`AppModule.kt`)**
  - 환경설정 및 보안 저장소: **Preferences DataStore (`UserPreferencesRepository`)** + **Android Keystore AES/GCM 암호화 저장소 (`SecureCredentialManager`)**

### 1.2. 핵심 가계부 및 공통 생활비 기능 구현
1. **공간 분리 및 통합 관리 (`LedgerSpaceEntity`)**:
   - `공통 생활비 (SHARED)`와 `개인 용돈 (PERSONAL)` 공간을 상단 세그먼트 피커로 즉시 전환하며 관리
2. **금융 알림·문자 자동 수집 및 대기내역 검수 (`PendingQueue`)**:
   - 금융 앱 푸시 알림(`FinancialNotificationListenerService`), 문자(`SmsBroadcastReceiver`), KB 빠른조회 스크래퍼(`KbQuickInquiryScraper`)를 통해 입출금·결제 내역 자동 수집
   - **3대 예외 처리**:
     - ① 결제 취소·환불 알림 감지 시 원본 결제 자동 매칭 (`CANCEL_MATCHED`)
     - ② 하나의 결제 건을 `공통 생활비`와 `개인 용돈` 또는 여러 카테고리로 쪼개서 등록하는 **금액 나누기(분할 등록)**
     - ③ 내 계좌끼리 이체·카드대금 자동출금 자동 분류 및 자동 건너뛰기 단어(`IgnoredKeywordEntity`) 관리
3. **목표 예산 관리 및 월 기준일 커스텀 (`BillingCycleCalculator`)**:
   - 월급일(1일~28일) 기준 한 달 예산 주기 계산, 권장 일일 지출액 및 초과 시 빨간색 경고 표시
4. **집밥 절약 기록 (`MealSaver`)**:
   - 아침·점심·저녁·간식(홈카페)별 외식 대체 절약 단가 설정 및 원터치 기록·절약 누적 통계 제공

---

## 2단계: Apple iOS 스타일 디자인 시스템 및 플로팅 캡슐 하단바 고도화

### 2.1. iOS HIG 기반 테마 및 라이트/다크 모드 구축
- **컬러 및 서체 시스템 (`Color.kt`, `Theme.kt`, `Type.kt`)**:
  - 라이트 모드(`#F2F2F7` 배경 + `#FFFFFF` 카드) 및 다크 모드(`#000000` 순수 검정 배경 + `#1C1C1E` 카드) 지원
  - 금액 및 날짜가 흔들리지 않도록 고정폭 숫자(`fontFeatureSettings = "tnum"`) 적용
  - 상단 헤더 우측에 원터치 **`밝게 / 어둡게`** 전환 캡슐 버튼 배치

### 2.2. iOS 18 스타일 플로팅 캡슐 하단바 (`IosFloatingCapsuleTabBar`) 적용
- **요구사항**: 하단 5개 탭(`홈 - 대기내역 - 장부 - 집밥절약 - 설정`)을 iOS 감성으로 바꾸면서도 한글 가독성이 떨어지지 않도록 개선
- **해결 과정**:
  1. **방안 B 채택 (플로팅 캡슐 독 + 선택 탭 알약 하이라이트)**:
     - 바닥에 붙은 사각 탭 바 대신 좌우·하단에 여백을 둔 둥근 캡슐(Dock) 형태로 띄우고, 선택된 탭에 부드러운 알약(Pill) 배경과 채움(Filled) 아이콘을 적용
  2. **배경 투명 오버레이 처리 (`MainActivity.kt`)**:
     - 플로팅 캡슐 주변이 불투명한 배경색으로 막혀 스크롤 영역이 잘려 보이던 문제를 해결하기 위해, `Scaffold`의 `bottomBar`에서 분리하여 `Box`의 `Alignment.BottomCenter` 위에 투명하게 떠 있는 오버레이 구조로 변경
     - 각 화면(`홈`, `대기내역`, `장부`, `집밥절약`, `설정`)의 `LazyColumn` 하단 여백을 `110.dp`로 확보해 끝까지 스크롤했을 때도 마지막 카드가 가려지지 않도록 처리
  3. **정사각형 빨간 알림 뱃지**:
     - `대기내역` 탭 우측 상단의 빨간 알림 뱃지를 가로·세로 `16.dp × 16.dp` 1:1 정사각형(`RoundedCornerShape(4.dp)`)과 `includeFontPadding = false`로 정밀 정렬

---

## 3단계: 전문 용어 전면 제거 및 한국어 문맥 줄바꿈 개선

### 3.1. 일반 사용자 눈높이에 맞춘 쉬운 한국어 표현 적용
- 앱 전체 화면에서 개발·디자인 전문 용어를 전수 조사하여 일상적인 한국어로 교체:
  - `OLED Pure Black #000000 배경 + #1C1C1E 그룹 카드` → **`눈이 편안한 어두운 화면으로 표시합니다`**
  - `Apple iOS 라이트 (#F2F2F7 배경 + 화이트 카드)` → **`환하고 깔끔한 밝은 화면으로 표시합니다`**
  - `Free (무료 - 로컬 전용)` / `Pro (구독 - 멀티유저 공유)` → **`기본 (혼자 쓰기)`** / **`프리미엄 (함께 쓰기)`**
  - `대기 큐` → **`대기내역`**, `로컬 DB 전용` → **`내 휴대폰에만 보관`**, `시뮬레이터` → **`예시 알림 넣어보기`**, `히스토리` → **`지난 기록`**, `트래커` → **`절약 기록`**

### 3.2. 한국어 어절·문맥 단위 줄바꿈 (`LineBreak.WordBreak.Phrase`) 적용
- **문제점**: 설명문이 길어 다음 줄로 넘어갈 때 한국어 단어(어절) 중간이 뚝 끊겨 가독성이 떨어짐
- **해결**:
  - [`Type.kt`](app/src/main/java/com/budget/householdbook/ui/theme/Type.kt)의 모든 본문·설명·제목 텍스트 스타일에 안드로이드 최신 한국어 구절 줄바꿈 옵션인 `LineBreak.Paragraph.copy(strategy = LineBreak.Strategy.HighQuality, wordBreak = LineBreak.WordBreak.Phrase)` 및 `LineBreak.Heading`을 전역 적용
  - [`SettingsAndCategoryScreen.kt`](app/src/main/java/com/budget/householdbook/ui/settings/SettingsAndCategoryScreen.kt), [`PendingQueueScreen.kt`](app/src/main/java/com/budget/householdbook/ui/queue/PendingQueueScreen.kt) 등의 긴 안내문은 문장·의미 단위로 줄바꿈(`\n`)과 넉넉한 줄 간격(`lineHeight = 18.sp~19.sp`)을 함께 적용

---

## 4단계: Firebase 실시간 클라우드 연동 (`<firebase-project-id>`)

### 4.1. Firebase SDK 및 프로젝트 설정 연결
- **의존성 및 플러그인 구성**:
  - `gradle/libs.versions.toml`, `build.gradle.kts`, `app/build.gradle.kts`에 `com.google.gms.google-services (4.4.2)` 및 `firebase-bom (33.10.0)`, `firebase-auth`, `firebase-firestore`, `kotlinx-coroutines-play-services` 추가
- **실제 Firebase 프로젝트 연동**:
  - `app/google-services.json` (`project_id: <firebase-project-id>`, `package_name: com.budget.householdbook`) 배치 및 `processDebugGoogleServices` 빌드 검증 완료
- **Firebase Console 설정 완료**:
  1. **Authentication**: 익명(Anonymous) 및 Google 로그인 인증 활성화
  2. **Cloud Firestore**: 데이터베이스 생성 및 보안 규칙(`request.auth != null`) 게시 완료

### 4.2. 실시간 양방향 장부 동기화 (`RemoteSyncManager.kt`)
- `shared_spaces/{inviteCode}/transactions/{remoteId}` 경로에 실시간 `SnapshotListener`를 연결하여, 함께 쓰는 멤버가 내역을 추가·수정·취소하면 상대방 휴대폰의 Room DB와 화면에 즉시 반영되도록 구현

---

## 5단계: 구글 계정 로그인 · 첫 로그인 시 Free/Pro 자동 판별 · 파트너 초대 구현

### 5.1. 구글 계정 로그인 및 플랜(`기본` / `프리미엄`) 자동 판별
- **[`RemoteSyncManager.kt`](app/src/main/java/com/budget/householdbook/data/sync/RemoteSyncManager.kt) (`signInWithGoogleAccount`)**:
  - 사용자가 설정 탭에서 구글 이메일과 이름을 입력하거나 공식 Google 인증 창으로 로그인하면, 클라우드 데이터를 조회해 다음 순서로 계정을 자동 설정합니다:
    1. **초대장 도착 여부 확인 (`__invitations__`)**:
       - 가족·연인이 내 구글 이메일로 초대를 보낸 기록이 있으면, 첫 로그인이라도 **즉시 `프리미엄 (함께 쓰기)` 플랜으로 자동 전환**되고 초대받은 공유 장부(`inviteCode`)에 자동 연결됩니다.
    2. **기존 가입자 프로필 확인 (`__user_profiles__`)**:
       - 기존에 로그인했던 기록이 있으면 저장된 플랜(`PRO` 또는 `FREE`), 공유 초대번호, 함께 쓰는 멤버 이름을 그대로 복원합니다.
    3. **신규 가입자 초기 설정**:
       - 초대가 없는 첫 로그인 사용자는 **자동으로 `기본 (혼자 쓰기)` 플랜**으로 설정되며 클라우드에 초기 프로필이 생성됩니다.

### 5.2. 구글 계정을 통한 파트너 초대 및 공유
- **[`SettingsAndCategoryScreen.kt`](app/src/main/java/com/budget/householdbook/ui/settings/SettingsAndCategoryScreen.kt) & `HouseholdRepository.kt`**:
  - 설정 탭 상단에 **`내 구글 계정 및 초대 연결`** 전용 카드를 배치하여 현재 로그인된 구글 계정, 적용된 플랜(`기본` / `프리미엄`), 공유 초대번호를 한눈에 표시
  - **`상대방 초대하기`** 모달에서 상대방의 구글 이메일(`예: partner@gmail.com`)과 호칭(`예: 짝꿍`)을 입력해 초대를 보내면, 상대방이 로그인하는 즉시 같은 공유 장부로 자동 묶이도록 구현
  - **`초대장 보내기`** 버튼을 통해 카카오톡·문자 등으로 초대 안내 메시지와 초대번호를 바로 공유할 수 있는 기능 함께 제공

---

## 6단계: 문서 정리 및 동작 검증 중 발견된 버그 수정 (2026-10-18)

### 6.1. 문서 정리
- `DESIGN_GUIDE.md` 2장 비교표에 잘못 붙여넣어진 Firebase 콘솔 화면 텍스트(계정 이름·프로젝트 목록 포함) 제거
- `GUIDE.md` / `TECH_STACK.md` / `DESIGN_GUIDE.md` / `history.md`의 클래스명·패키지 구조·스키마를 실제 코드와 일치시키고, 아직 구현되지 않은 항목(UseCase 계층, WorkManager, 말일 기준일 등)을 별도로 표시

### 6.2. 함께 쓰기(Firebase) 동기화 버그 수정 — [`RemoteSyncManager.kt`](app/src/main/java/com/budget/householdbook/data/sync/RemoteSyncManager.kt)
- **개인 용돈 유출 차단**: 분할 등록·취소 처리 시 `개인 용돈` 내역까지 `PENDING_UPLOAD`가 되어 공유 장부로 올라가던 문제 수정. 업로드는 `공통 생활비` 공간만 대상으로 하고, 수신 시에도 다른 공간 문서는 무시
- **고정 초대번호 제거**: 기본 초대번호 `HB-2026`이 모든 사용자에게 같아 서로 다른 가정의 장부가 하나로 섞일 수 있던 문제 수정. `generateInviteCode()`로 `HB-XXXX-XXXX` 형식의 무작위 번호를 발급
- **삭제 동기화**: 함께 쓰는 장부에서 삭제한 내역이 원격에 남아 다시 나타나던 문제 수정 (`PENDING_DELETE` → 원격 삭제 → 로컬 삭제, 상대방 기기는 `REMOVED` 변경을 받아 삭제)

### 6.3. 대기내역 처리 버그 수정 — `HouseholdRepository.kt`
- 결제 취소 매칭을 `CancelMatcher`로 분리: 같은 금액이라도 가맹점명이 비슷한 **미취소 지출**만 매칭 (이전에는 아무 같은 금액 거래에 연결될 수 있었음)
- 원본을 찾지 못한 취소 알림(`CANCEL_UNMATCHED`)은 기본 유형을 `이체/제외`로 두고, `일괄 승인`에서 제외해 지출로 잘못 합산되지 않도록 함
- 이미 처리된 대기 항목의 중복 저장 방지, 분할 금액 합계 검증 추가
- 설정 화면에 `문자 자동 수집 켜기` 버튼 추가 (이전에는 `RECEIVE_SMS` 런타임 권한을 요청하는 곳이 없어 문자 수집이 동작하지 않았음)

### 6.4. 검증
- 단위 테스트 9건 통과 (`HouseholdBookCoreTest`, `CancelMatcherAndInviteCodeTest`)
- 에뮬레이터에서 확인: 대시보드 예산 계산, 예시 알림 4종, 실제 SMS 수신(에뮬레이터 `sms send`), 취소 자동 연결, 내 계좌 이체 쌍 감지, 일괄 승인

---

## 7단계: 공유 장부 보안 강화 — 멤버만 접근하는 Firestore 규칙 (2026-10-18)

### 7.1. 문제점
- 기존 `firestore.rules`는 `request.auth != null`(익명 로그인 포함)이면 모든 문서를 읽고 쓸 수 있어, **초대번호만 알면 누구나 남의 장부를 보고 고칠 수 있었음**
- 이메일을 직접 입력하면 익명 로그인으로 넘어가 **다른 사람의 이메일로 로그인해 그 사람에게 온 초대장을 가로챌 수 있었음**
- 규칙에 선언된 `/users`, `/invitations` 컬렉션은 실제로 쓰이지 않고, 프로필·초대장이 `shared_spaces/__user_profiles__`, `__invitations__` 아래에 섞여 있었음

### 7.2. 변경 내용
- **Firestore 구조 정리 ([`RemoteSyncManager.kt`](app/src/main/java/com/budget/householdbook/data/sync/RemoteSyncManager.kt))**:
  - 프로필 `users/{uid}`, 초대장 `invitations/{inviteCode}__{partnerEmail}`, 방 정보는 `shared_spaces/{inviteCode}` 문서 자체(`ownerUid`, `ownerEmail`, `memberEmails`, `memberNamesCsv`)로 이동
  - 동기화·초대 전에 `ensureRoomMembership()`으로 멤버인지 확인하고, 방이 없으면 내가 방장인 방을 생성. 멤버가 아니면 "초대받지 않은 공유 장부" 안내 후 동기화 중단
  - 예전 형식 초대번호(`HB-2026` 등)는 `isValidInviteCode()`로 걸러 새 번호로 교체
- **보안 규칙 ([`firestore.rules`](firestore.rules))**: 구글 로그인(`google.com`, 이메일 인증) 사용자만 허용. 방과 거래 내역은 `memberEmails` 멤버만, 프로필은 본인만, 초대장은 초대한 멤버·초대받은 사람만 접근. 초대받은 사람은 수락/거절 상태만 변경 가능
- **로그인**: 익명 로그인 제거. 이메일을 입력해도 항상 구글 인증 창으로 본인 확인을 하며, 인증한 계정이 입력한 이메일과 다르면 로그인하지 않음
- **설정 화면**: 초대번호 칸을 읽기 전용으로 변경 (다른 방 번호를 입력해 들어가는 방식 대신 구글 이메일 초대로만 연결). 초대 안내 문구도 함께 수정

### 7.3. 검증 및 남은 일
- 단위 테스트: 발급된 초대번호가 규칙 정규식과 일치하는지, 초대장 문서 ID 형식 테스트 추가 (`assembleDebug testDebugUnitTest` 성공, 단위 테스트 11건 통과)
- 규칙은 Firebase 에뮬레이터로 아직 실행해 보지 않았고, **Firebase 콘솔에 아직 게시하지 않음** (`firebase deploy --only firestore:rules`로 게시 필요. 게시 후 Authentication의 익명 로그인은 꺼도 됨)
- 예전 경로에 저장된 데이터는 옮기지 않음 (새 규칙에서는 접근 불가)
- `userTier`(PRO)는 아직 사용자가 직접 기록하는 값이라 서버에서 결제 여부를 강제하지 못함

---

## 8단계: 미구현 기능 개발 (2026-10-18)

- **매월 말일 정산 기준일**: `BillingCycleCalculator.LAST_DAY_OF_MONTH`(`99`) 추가 — 전월 말일 ~ 당월 말일 전날 주기, 2월·윤년 포함 주기 사이 빈틈 없음. 홈/설정의 기준일 입력을 `BillingStartDayField`(`날짜 지정 | 매월 말일`)로 통일
- **취소 원본 직접 선택**: `결제 취소 확인 필요` 항목에서 원본 결제를 골라 연결. 같은 금액은 전체 취소, 원본이 크면 부분 취소(원본 금액 차감 + 메모 기록)
- **백그라운드 작업 (`data/work/`)**: `SyncWorker`(오프라인에서 쌓인 공통 생활비 변경을 인터넷 연결 시 업로드 + 6시간 주기 보정), `QuickInquiryWorker`(KB 빠른조회 3/6/12/24시간 자동 조회, 설정 토글)
- **집밥 절약 홈 화면 위젯**: 이번 주기 절약 금액·횟수 표시, 끼니별 원터치 +1, 앱에서 기록·삭제·공간 전환·단가 변경 시 즉시 갱신
- **검증**: 단위 테스트 15건 통과 (`LastDayBillingCycleTest` 추가). 에뮬레이터에서 부분 취소(52,000원 → 19,000원), 말일 기준일(9.30 ~ 10.30), 위젯 추가·저녁 +1(25,000원 → 40,000원), `SyncWorker` 주기 작업 등록 확인
- **미확인**: 실제 Firebase 환경의 `SyncWorker` 업로드, 실제 KB 계좌로 `QuickInquiryWorker` 실행

---

## 9단계: 아키텍처 정리 — UseCase 계층 분리 및 Type-Safe Navigation (2026-10-18)

### 9.1. 도메인 계층 분리
- **저장소 인터페이스 (`domain/repository/HouseholdRepositories.kt`)**: `LedgerSpace`·`Category`·`PendingQueue`·`Transaction`·`Meal`·`AutomationRule`·`Settings`·`SharedSync`·`KbQuickInquiry` 저장소, `BackgroundTaskScheduler`, `MealWidgetRefresher`, 원자적 저장용 `TransactionRunner`
- **구현체 (`data/`)**: `RoomRepositories.kt`(DAO 위임만), `UserPreferencesRepository`(→ `SettingsRepository`), `FirebaseSharedSyncRepository`(`RemoteSyncManager` 어댑터), `KbQuickInquiryRepositoryImpl`, `BackgroundWorkScheduler`(→ `BackgroundTaskScheduler`), `AndroidMealWidgetRefresher`
- **UseCase (`domain/usecase/`)**: 약 1,000줄이던 `HouseholdRepository`와 `MainViewModel`의 예산 계산 로직을 기능별 UseCase로 옮기고 `HouseholdRepository`는 삭제
  - 수집: `EnqueueParsedDraftUseCase`(무시 키워드 → 분류 추천 → 취소 매칭 → 3분 이체 쌍), `IngestRawNotificationUseCase`, `RunKbQuickInquiryUseCase` 등
  - 대기 큐: `ApprovePendingItemUseCase`, `ApproveSplitPendingItemUseCase`, `ApplyMatchedCancelUseCase`, `LinkCancelToTransactionUseCase`, `ApproveAllPendingItemsUseCase`(처리·남은 건수를 `BulkApprovalResult`로 반환) 등
  - 거래·카테고리·예산·집밥·동기화·설정: `AddManualTransactionUseCase`, `DeleteTransactionUseCase`, `CalculateBudgetSummaryUseCase`(순수 함수), `RecordHomeCookedMealUseCase`, `SyncPendingSharedChangesUseCase`, `UpdateSharedMembersUseCase` 등
  - 화면 구독: `ObserveHouseholdOverviewUseCase` (공간·정산 주기에 맞춰 거래·집밥 쿼리를 다시 구독)
- **호출부**: `MainViewModel`은 기능별 UseCase 번들(`UseCaseBundles.kt`)만 주입받아 호출하고 스낵바 문구만 만듦. `SyncWorker`, `QuickInquiryWorker`, 알림 리스너, SMS 리시버, 집밥 위젯도 UseCase를 직접 주입받음
- **DI**: 단일 `appModule` → `databaseModule` / `repositoryModule` / `useCaseModule` / `viewModelModule` (`appModules`)
- 공용 모델 이동: `MealPeriodTotal`(DAO 파일), `MealWidgetSummary`(Repository 파일), `SharedSyncOutcome`(SyncWorker 파일), `CategoryGroup`·`CategorySpendSummary`(ViewModel 파일) → `domain/model/`

### 9.2. Navigation Compose 적용
- `MainActivity`의 `MainTab` 인덱스(`rememberSaveable`) 전환을 `@Serializable` 라우트 + `NavHost`로 교체 (`ui/navigation/`)
- 플로팅 캡슐 탭 바는 모양을 그대로 유지한 채 `ui/navigation/FloatingCapsuleTabBar.kt`로 옮기고, 선택 상태는 현재 백스택 라우트로 판별
- 탭 전환 애니메이션은 끄고(기존처럼 즉시 전환), 탭별 스크롤 상태는 저장·복원
- 동작 차이: 예전에는 어느 탭에서든 뒤로 가기를 누르면 앱이 종료되었지만, 이제는 홈이 아닌 탭에서 뒤로 가기를 누르면 홈으로 돌아감

### 9.3. 검증
- 단위 테스트 36건 통과 (기존 15건 + UseCase 테스트 21건: `PendingQueueUseCasesTest`, `BudgetMealAndSyncUseCasesTest`, 메모리 저장소 `FakeRepositories.kt`)
- 에뮬레이터: 변경 전 빌드로 기록한 대시보드 수치(공통 생활비 남은 예산 1,457,500원 / 지출 42,500원 / 하루 권장 112,115원, 개인 용돈 430,200원 / 69,800원 / 61,457원)가 새 빌드에서 동일. 예시 알림 4건 후 일괄 승인(2건 저장, 미매칭 취소 1건 남김), 미매칭 취소를 150,000원 직접 입력 거래에 연결(부분 취소 → 5,000원), 홈 화면 위젯 저녁 +1(40,000원 → 55,000원, 앱에도 반영), 탭 전환·대시보드 `확인하기` 이동 확인
- 미확인: 실제 Firebase 환경의 로그인·초대·동기화(코드 경로는 그대로 위임만 바꿈)

---

## 10단계: Git 저장소 구성 (2026-10-18)

### 10.1. 저장소 초기화
- `git init -b main` 후 현재 상태 전체를 첫 커밋 `e39d29e` ("HouseholdBook 초기 커밋 (v0.0.1)", 파일 105개)으로 기록
- 원격 저장소는 아직 연결하지 않음 (푸시 없음)

### 10.2. 제외 파일 정리 ([`.gitignore`](.gitignore))
- 기존 Android Studio 기본 규칙(`build/`, `.gradle/`, `local.properties`, `.idea` 개인 설정 등) 유지
- 추가 제외:
  - `.kotlin/` — Kotlin 컴파일러 캐시
  - `google-services.json` — Firebase 프로젝트 ID·API 키 포함. 파일이 없으면 Google Services 플러그인이 적용되지 않아 **로컬 전용 모드로 빌드**되므로, 저장소를 새로 받은 경우 Firebase 콘솔에서 받은 파일을 `app/`에 직접 넣어야 함
  - `*.jks`, `*.keystore` — 앱 서명 키

### 10.3. 줄바꿈 통일 ([`.gitattributes`](.gitattributes))
- 작업 폴더에 LF·CRLF가 섞여 있던 문제를 정리: 저장소 안의 텍스트 파일은 모두 LF
- `gradlew`는 LF, `gradlew.bat`은 CRLF로 고정해 macOS·Linux·Windows 어디서든 Gradle 래퍼가 실행되도록 함
- `*.jar`, `*.png`, `*.webp`, `*.jpg`는 바이너리로 지정
- 이 저장소에서만 `core.autocrlf = false` 설정 (줄바꿈 변환은 `.gitattributes`가 담당)

---

## 11단계: 출시 준비 — DB 마이그레이션 · 예시 데이터 분리 · R8 · 테스트 · CI (2026-10-18)

### 11.1. Room 마이그레이션 체계
- 사용자 데이터를 지우던 `fallbackToDestructiveMigration(true)`를 제거하고 `core/database/Migrations.kt`의 단계별 마이그레이션으로 교체
- `exportSchema = true` + `app/schemas/`에 버전별 스키마 JSON 저장 (v1 기준선, v2)
- **v1 → v2**: `transactions.remoteId` 고유 인덱스 추가 (동기화가 remoteId로 거래를 찾으므로). 이미 중복된 값은 지우지 않고 `-{id}`를 붙여 구분
- 검증: `MigrationTest` 2건 통과, 에뮬레이터에서 기존 v1 데이터 위에 새 버전을 설치해 24건 그대로 유지·인덱스 생성 확인

### 11.2. 예시 데이터 분리
- 첫 실행 시드(`SeedInitialDataUseCase`)는 기본 공간·카테고리·가맹점 분류 규칙만 생성
- 예시 거래·집밥 기록·대기 내역은 설정 > **앱 둘러보기 > 예시 데이터 넣기**(`InsertSampleDataUseCase`)로 원할 때만 추가, 두 번 눌러도 중복되지 않음

### 11.3. 출시 빌드
- R8 코드 축소·난독화 사용, 출시 APK 약 3.4MB. Worker·위젯·알림 리스너·SMS 리시버가 유지되는 것을 매핑 파일로 확인하고, 출시 빌드로 대시보드·예시 알림·예시 데이터·위젯 +1 동작 확인
- `keystore.properties`(저장소 제외) 기반 서명 설정, 없으면 디버그 키로 서명(로컬 확인용). 예시: `keystore.properties.example`

### 11.4. 테스트 추가
- 단위: `SeedAndSampleDataUseCasesTest` 2건 (총 38건 통과)
- 계측(에뮬레이터): `MigrationTest` 2건, `BillingStartDayFieldTest` 3건, `PendingQueueScreenTest` 3건(일괄 승인, 분할 합계, 미매칭 취소 원본 선택) — 총 9건 통과
- Firestore 규칙: `firestore-tests/rules.test.mjs` 16건, Firebase 에뮬레이터에서 모두 통과 (익명 차단, 비멤버 차단, 방장 보호, 개인 용돈 업로드 거부, 초대장 권한 등). `firebase.json`에 에뮬레이터 설정 추가. 비멤버도 거래를 읽을 수 있게 규칙을 일부러 느슨하게 바꾸면 해당 테스트가 실패하는 것도 확인 (`RULES_FILE` 환경 변수로 다른 규칙 파일 지정 가능)
- 실제 계정이 필요한 흐름은 [MANUAL_TEST_CHECKLIST.md](MANUAL_TEST_CHECKLIST.md)로 정리

### 11.5. CI
- `.github/workflows/ci.yml`: Android 빌드·단위 테스트·R8 빌드·스키마 커밋 누락 확인, Firestore 규칙 테스트
- Linux CI에서 실행되도록 `gradlew`에 실행 권한(100755) 부여

---

## 12단계: 시중은행 전체 지원 — 알림 수집 금융사 선택 · 은행별 빠른조회 구조 (2026-10-18)

### 12.1. 금융기관 목록 (`FinancialInstitutions`)
- 은행 23곳(시중 6, 특수 4, 인터넷 3, 지방 6, 상호금융·우체국 4) + 카드사 3곳의 앱 패키지·문자 별칭·빠른조회 상태를 한곳에서 관리
- 앱 패키지는 Google Play 스토어 상세 페이지로 하나씩 확인. 이 과정에서 **기존 신한 SOL페이 패키지(`com.shinhancard.smartshinhan`)가 존재하지 않는 값**이던 것을 `com.shcard.smartpay`로 바로잡고, 종료 예정인 구 하나원큐와 새 하나원큐(`com.hanabank.oqf`)를 함께 등록

### 12.2. 알림·문자 수집
- 설정 > `알림을 읽어올 금융사`에서 금융기관별로 켜고 끄기 (기본: 전체 + 그 외 금융 앱·문자)
- 문자는 본문의 금융기관 이름으로 판별(긴 이름 우선: `KB국민카드` vs `KB국민`), 알림은 앱 패키지로 판별
- 파서가 판별된 금융기관 이름만 가맹점명에서 지우도록 일반화하고, 계좌번호 마스킹(`352-****-1234-56` 등)·`체크카드`·`|` 구분자 정리 추가

### 12.3. 은행별 빠른조회
- 계좌 빠른조회 설정에 은행 선택 추가. KB국민은행만 앱 연동(`[Beta]`), 나머지 은행은 각 은행의 서비스 이름(간편조회·스피드계좌조회·빠른서비스 등)과 미리 등록하는 위치를 안내하는 `준비 중`, 인터넷은행·지역농축협은 `서비스 없음`
- `QuickInquiryProvider` 인터페이스와 `QuickInquiryCredentials`(은행 ID 포함)로 은행별 연동을 추가할 수 있는 구조로 변경
- 설정 다이얼로그가 예시 계좌번호·생년월일·비밀번호를 미리 채워두던 것을 제거 (그대로 저장될 위험)

### 12.4. 검증
- 단위 테스트 55건 통과 (`FinancialInstitutionsTest` 13건: 목록 무결성·패키지 판별·문자 판별·은행별 문구 파싱, `InstitutionFilterUseCaseTest` 4건)
- 에뮬레이터: 금융사 선택 다이얼로그, 신한은행을 끈 뒤 신한 문자는 건너뛰고 KB 문자만 대기내역에 들어오는 것(가맹점 `GS25`), 빠른조회 은행 목록·우리은행 `준비 중` 안내 확인
- 미확인: 실제 각 은행 앱 알림 문구 (테스트는 실제 문구를 본뜬 예시)

---

## 13단계: 앱별 알림 제외 · 중복 알림 거르기 · 대기내역 공간 저장 버그 수정 (2026-10-21)

### 13.1. 대기내역이 고른 공간(개인/공용)이 아니라 처음 추천된 공간으로 저장되던 문제
원인이 네 가지였습니다.
1. **카드에서 고른 공간이 화면에만 저장됨**: `일괄 승인`·`수정`·`분할`은 처음 추천값(`suggestedSpaceId`)을 그대로 썼고, 목록을 스크롤해 카드가 화면 밖으로 나갔다 들어오면 선택이 초기화됨
   → 칩·분류를 바꾸면 대기 항목에 즉시 저장 (`UpdatePendingClassificationUseCase`), 카드는 DB 값을 그대로 표시
2. **공간을 바꿔도 카테고리는 이전 공간 것으로 남음** (카드·수정 다이얼로그 모두)
   → `CategoryDefaults.pick()`으로 새 공간의 카테고리로 맞춤. 일괄 승인 때도 한 번 더 검증
3. **첫 실행 때 만든 기본 가맹점 규칙이 나중의 선택을 계속 이김**: 예) 기본 규칙 `우아한형제들 → 공통`이 사용자가 개인 용돈으로 저장해 학습한 `(주)우아한형제들(배달의민족) → 개인`보다 먼저 맞음
   → 여러 규칙이 맞으면 가장 최근에 학습한 규칙 사용
4. **추천 공간이 알림이 들어온 순간 보고 있던 공간으로 정해짐**
   → 설정 > `새 알림 내역을 담을 공간`(보던 공간 / 공통 생활비 / 내 용돈) 추가
- 에뮬레이터 확인: 두 대기 항목의 공간을 카드에서 서로 바꾼 뒤 일괄 승인 → 각각 고른 공간·그 공간의 카테고리로 저장. 개인으로 저장한 배달의민족의 다음 알림이 개인으로 추천됨

### 13.2. 앱별 알림 제외 / 같은 결제 알림 자동 거르기
- 금융 알림을 보낸 앱(과 문자)을 기록해 설정 > `앱별 알림 제외`에서 앱 단위로 끄기. 삭제 다이얼로그에서도 `앞으로 이 앱 알림은 읽지 않기` 선택 가능
- 알림 리스너가 실제 앱 이름(예: KB스타뱅킹, KB Pay)을 읽도록 변경, 매니페스트 `<queries>`에 지원 금융 앱 29개 패키지 선언
- 다른 출처에서 3분 안에 같은 금액·방향·비슷한 가맹점 알림이 오면 처음 것만 남기기 (기본 켜짐, 같은 출처의 연속 결제는 유지)
- 에뮬레이터 확인: 예시 KB Pay 배달의민족 23,500원 알림 뒤 같은 결제 문자는 걸러지고, 다른 결제 문자(파리바게뜨 6,700원)는 들어옴

### 13.3. 검증
- 단위 테스트 67건 통과 (`SourceFilterAndClassificationTest` 12건 추가), 계측 테스트 9건 통과
- 미확인: 실제 금융 앱 두 개(카드 앱 + 은행 앱)가 동시에 보내는 알림 (에뮬레이터에는 실제 금융 앱이 없어 예시 알림 + 문자로 확인)

---

## 14단계: 대기내역 저장 화면 UX 정리 (2026-10-21)
- **문제**: 대기내역 화면 상단의 공간 전환 버튼은 저장에 영향이 없는데도 저장 위치를 정하는 것처럼 보였고, 카드에서는 공간 칩과 `이체/집계제외`가 한 줄에 섞여 셋 중 하나를 고르는 것처럼 보였으며, `저장` 버튼은 어디로 저장되는지 알려주지 않았음
- 대기내역 탭에서 상단 공간 전환 숨김, 대신 `개인 N건 · 공용 N건` 요약 표시
- 카드: `저장할 곳 [개인 | 공용]` 세그먼트로 분리하고, `집계 제외`는 금액 아래 토글로 이동
- 저장 버튼을 `개인에 저장` / `공용에 저장`으로 표시 (고른 공간에 따라 바뀜), 수정 다이얼로그도 같은 세그먼트 사용
- 검증: 단위 67건, 계측 10건 통과 (`PendingQueueScreenTest`에 저장 버튼 목적지·공간 변경 테스트 추가), 에뮬레이터 화면 확인

---

## 15단계: 장부 거래 취소 되돌리기 · 삭제 확인 (2026-10-21)
- **문제**: 장부의 거래 취소 버튼(작은 아이콘)을 실수로 누르면 원래대로 돌릴 방법이 없었고, 바로 옆 삭제 버튼도 확인 없이 즉시 영구 삭제됨
- 취소된 거래에 `취소 되돌리기` 버튼 추가 (`RestoreCanceledTransactionUseCase`, 공통 생활비면 공유 장부에도 반영)
- 취소 직후 스낵바에 `되돌리기` 버튼 표시 (되돌리기 동작을 지원하는 스낵바 `UndoSnackbar` 추가)
- 삭제 전 확인 다이얼로그 추가
- 한계: 대기내역의 `원본 결제 선택`으로 금액을 차감한 **부분 취소**는 원래 금액을 따로 저장하지 않아 이 버튼으로 되돌릴 수 없음 (메모에 차감 내역이 남아 있어 수동 확인 가능)
- 검증: 단위 69건 통과 (`RestoreCanceledTransactionUseCaseTest` 2건 추가), 에뮬레이터에서 행 버튼·스낵바 되돌리기·삭제 확인 동작 확인

---

## 16단계: 구글 로그인 오류 수정 (2026-10-21)
- **증상**: 설정 > 구글 계정으로 로그인을 누르면 창이 잠깐 열렸다 바로 닫히며 로그인 실패
- **원인 1 (설정)**: 로그에 `FirebaseAuth: [GetAuthDomainTask] Error getting project config. Failed with INVALID_CERT_HASH 400` — 앱 서명 인증서(SHA-1)가 Firebase 프로젝트에 등록되어 있지 않음. `app/google-services.json`의 `oauth_client` 목록도 비어 있어 같은 상태임을 확인
- **원인 2 (코드)**: Firebase 일반 OAuth 웹 창(`OAuthProvider("google.com")` + `startActivityForSignInWithProvider`)으로 구글 로그인을 시도하고 있었음. Firebase 문서의 Android용 구글 로그인 방식이 아님
- **수정**: Credential Manager로 Google ID 토큰을 받아 `signInWithCredential`로 로그인하도록 교체 (`androidx.credentials:credentials`·`credentials-play-services-auth` 1.5.0, `googleid` 1.1.1 추가, R8 keep 규칙 추가)
- 설정이 덜 된 경우(웹 클라이언트 ID 없음 / SHA-1 미등록 / Google 로그인 미사용 / 네트워크) 원인별 안내 문구 표시
- 디버그 키 SHA-1을 구해 [MANUAL_TEST_CHECKLIST.md](MANUAL_TEST_CHECKLIST.md) 0번에 Firebase 설정 순서와 함께 정리
- 검증: 디버그·출시 빌드, 단위 테스트 통과. 에뮬레이터에서 현재 설정 상태로 로그인을 누르면 설정 안내 문구가 뜨는 것까지 확인
- **미확인**: 실제 구글 계정 로그인 성공 — Firebase 콘솔에 SHA-1을 등록하고 새 `google-services.json`을 넣은 뒤 확인 필요

---

## 17단계: 함께 쓰는 멤버 관리 — 초대 취소 · 내보내기 · 나가기 (2026-10-21)
- **데이터**: 공유 방 문서에 `joinedEmails`(초대를 수락한 멤버)와 `memberNames`(이메일→이름) 추가. 초대하면 `memberEmails`에만 들어가 `수락 대기`, 초대받은 사람이 로그인하면 `joinedEmails`에 자신을 추가해 `함께 쓰는 중`. 예전 방(참여 기록 없음)은 모두 참여 중으로 보고, 방장이 다음에 초대할 때 기존 멤버를 참여로 기록
- **보안 규칙**: 방장이 아닌 멤버는 초대·자기 참여·참여 전 초대 취소·자기 나가기만 가능하고, 참여한 다른 멤버를 내보내는 것은 방장만 가능. Firestore 규칙 테스트 6건 추가 (총 22건 통과)
- **앱**: 설정 > `함께 쓰는 멤버 관리` 다이얼로그 — 상태 배지, 초대 취소(초대장도 CANCELED), 내보내기·나가기(확인 다이얼로그). 내보내지거나 나간 기기는 실시간 연결을 끊고 공통 생활비를 혼자 쓰기로 전환(기록 유지), 나간 사람은 다음 로그인 때 예전 방으로 다시 연결되지 않도록 프로필 초대번호를 새로 발급
- **검증**: 단위 74건(`SharedRoomMembersTest` 5건), 계측 12건(`SharedMembersDialogTest` 2건), Firestore 규칙 22건 통과
- **미확인**: 실제 Firebase에서 두 계정으로 내보내기·나가기 — 구글 로그인 설정(16단계)과 **새 규칙 배포** 후 [MANUAL_TEST_CHECKLIST.md](MANUAL_TEST_CHECKLIST.md) 2-1로 확인 필요

---

## 18단계: Firebase 구글 로그인 설정 완료 (2026-10-21)
- Firebase CLI로 로그인한 뒤 Android 앱(`<firebase-android-app-id>`)에 디버그 키 SHA-1·SHA-256 등록 (등록 전에는 SHA가 하나도 없었음 → `INVALID_CERT_HASH`의 원인)
- Authentication에서 Google 로그인 사용 설정
- `firebase apps:sdkconfig`로 받은 설정 파일에는 OAuth 클라이언트가 계속 비어 있었고, **콘솔에서 직접 받은 `google-services.json`에는 Android(유형 1, 디버그 SHA-1 일치)·웹(유형 3) 클라이언트가 모두 들어 있어** 이 파일로 교체 (기존 파일은 백업)
- 확인: 다시 빌드한 앱에서 구글 로그인을 누르면 Google Play 서비스의 계정 선택·추가 화면이 정상적으로 열림. 에뮬레이터에 구글 계정이 없어 실제 로그인 완료는 사용자 확인 필요
- 17단계의 새 Firestore 보안 규칙(멤버 전용 접근 + 방장만 내보내기)을 `firebase deploy --only firestore:rules`로 `<firebase-project-id>`에 배포 (배포 전 dry-run으로 서버 컴파일 확인)

---

## 19단계: 처음 실행 튜토리얼 (2026-10-21)
- 앱을 처음 열면 홈 대신 5장짜리 안내 화면(`ui/onboarding/OnboardingScreen.kt`)을 보여줌: 환영 → 결제 알림 자동 모으기(대기내역) → 목표 예산·시작일 → 집밥 +1·위젯 → 가족과 함께 쓰기
- 좌우로 넘기거나 `다음`, 언제든 `건너뛰기`, 뒤로 가기는 이전 장. 마지막 장에서 `시작하기` 또는 `예시 데이터로 둘러보기`(예시 데이터를 넣고 시작)
- 본 여부는 DataStore `has_seen_onboarding`에 저장 (`UpdateOnboardingSeenUseCase`). 저장된 설정을 읽기 전에는 빈 배경만 보여 다시 실행할 때 튜토리얼이 깜빡이지 않음 (`HouseholdUiState.isLoaded`)
- 설정 > 앱 둘러보기 > `앱 사용법 다시 보기`로 다시 볼 수 있음 (끝나면 홈으로)
- 이미 앱을 쓰던 기기도 업데이트 후 한 번은 튜토리얼이 보임 (건너뛰기로 바로 닫을 수 있음)
- 검증: 단위 74건, 계측 15건(`OnboardingScreenTest` 3건) 통과. 에뮬레이터에서 5장 모두 줄바꿈 확인, `시작하기` → 홈 → 앱 재실행 시 다시 안 보임, 설정에서 다시 보기·건너뛰기 확인

---

## 20단계: 방장 넘기기 · 회원 탈퇴 (2026-10-21)
- **방장 넘기기**: 설정 > `함께 쓰는 멤버 관리` > `방장 넘기기` → 함께 쓰는 중인 멤버 선택 → 확인. 넘긴 사람은 일반 멤버가 되어 나가기·탈퇴 가능
  - Firestore 규칙: 방장 판단을 `ownerUid` → `ownerEmail`로 변경 (넘길 때 상대 uid를 모를 수 있음). 방장 정보는 방장 넘기기(이미 참여한 멤버에게만, 명단은 그대로)와 새 방장의 `ownerUid` 채우기로만 바뀜. 방 삭제도 이메일 기준 방장만
  - 새 방장이 멤버 목록을 열 때 방 문서의 `ownerUid`를 자기 uid로 채움
- **회원 탈퇴**: 설정 > 계정 카드 맨 아래 `회원 탈퇴`
  - 함께 쓰는 멤버가 있는 방장이면 먼저 방장을 넘기도록 막음 → 구글 계정 재확인(Firebase는 최근 로그인한 사용자만 삭제 허용) → 멤버면 장부에서 나가기 / 혼자 남은 방장이면 공유 거래·방 삭제 → 보낸·받은 초대장, `users/{uid}`, 로그인 계정 삭제
  - 클라우드 정리가 모두 끝난 뒤에만 이 휴대폰을 로그아웃·혼자 쓰기로 돌림. 기본은 기록을 남기고, `이 휴대폰의 기록도 모두 지우기`를 고르면 앱 데이터 전체 삭제 후 앱 종료
- **로그인 보완**: 방이 사라졌거나 명단에서 빠진 초대장이 남아 있으면 로그인이 실패하던 문제 → 그런 초대장은 거절 처리하고 일반 로그인으로 진행 (인터넷 오류는 그대로 실패로 알림)
- **줄바꿈**: 휴대폰 언어가 영어인 기기에서 한국어 문장이 단어 중간에서 끊기던 문제 → 기본 글자 스타일의 글자 언어를 한국어로 고정 (`Type.kt`)
- 검증: 단위 78건(`DeleteAccountUseCaseTest` 3건, 방장 넘기기 규칙 1건 추가), 계측 20건(`DeleteAccountDialogTest` 3건, 방장 넘기기 2건 추가), Firestore 규칙 28건(6건 추가) 통과. 다이얼로그 화면은 에뮬레이터에서 캡처로 확인
- 새 Firestore 규칙을 `<firebase-project-id>`에 배포 (dry-run으로 서버 컴파일 확인 후 `firebase deploy --only firestore:rules`, 2026-10-21)
- **미확인**: 실제 구글 계정 2개로 방장 넘기기·탈퇴 — [MANUAL_TEST_CHECKLIST.md](MANUAL_TEST_CHECKLIST.md) 2-2로 확인 필요
- 남은 과제: Google Play 정책상 앱 밖에서도 계정 삭제를 요청할 수 있는 웹 페이지(또는 양식) 주소가 필요

---

## 21단계: 집밥 절약 — 아낀 금액 직접 입력 (2026-10-22)
- 아침·점심·저녁·간식 원터치 버튼 외에 `✏️ 아낀 금액 직접 입력` 추가 (홈 집밥 카드, 집밥절약 탭)
- 금액(1원~100만 원)과 무엇을 아꼈는지(선택)를 입력. `+1천/+5천/+10천` 빠른 더하기, 집밥절약 탭의 메뉴 메모를 그대로 가져옴
- `MealType.CUSTOM` + `RecordCustomMealSavingUseCase`: 기존 `meal_saving_logs`에 입력 금액으로 저장 → 이번 주기 합계·끼니 수·홈 화면 위젯에 함께 반영 (enum 이름 저장이라 DB 마이그레이션 없음). 원터치 버튼·위젯은 `MealType.quickTypes`만 사용
- 검증: 단위 80건(직접 입력 2건 추가), 계측 23건(`CustomMealSavingDialogTest` 3건) 통과. 에뮬레이터에서 홈 → 직접 입력 8,500원 → 홈 합계·스낵바·집밥절약 기록 목록 확인 후 테스트 기록 삭제

---

## 22단계: 앱 아이콘 교체 (2026-10-22)
- 사용자가 만든 이미지(반으로 나뉜 장부: 공용 파랑 | 개인 초록 + 흰 체크)로 앱 아이콘 교체
- 적응형 아이콘: 배경 `#F1F0F5` 단색, 전경 `mipmap-*/ic_launcher_foreground.png`(이미지 오른쪽 아래 생성 도구 표시는 배경색으로 덮음). 원형 마스크에서도 장부 모서리가 잘리지 않도록 지름 68dp 안에 배치
- 테마 아이콘(Android 13+)용 단색 레이어 `drawable/ic_launcher_monochrome.xml`: 장부 윤곽 + 왼쪽 제본선 + 체크
- 레거시 `ic_launcher(_round).webp`도 같은 모양으로 교체, Play 스토어용 512×512 `app/src/main/ic_launcher-playstore.png` 추가
- 확인: 에뮬레이터 홈 화면에서 새 아이콘 표시 (하단 오른쪽 칸의 파란 테두리는 런처의 '추천 앱' 표시)

---

## 23단계: 계정 화면을 출시용 앱처럼 정리 (2026-10-22)
- **문제(실제 기기 확인)**: 구글 로그인하면 이름이 '홍길동'으로 고정됨, 로그인·동기화 안내가 개발 중인 앱처럼 보임
  - 원인: 로그인 창이 이메일·이름을 직접 입력받으면서 이름 칸에 설정 기본값('홍길동')을 미리 채웠고, 이 값이 구글 프로필 이름보다 우선해 프로필(`users/{uid}`)에도 저장됨
- **로그인**: 설정 > 계정 > `Google로 계속하기` 한 번으로 구글 계정 선택 → 로그인 (이메일·이름 입력 창 삭제)
- **이름**: 기본 이름을 빈 값으로 바꾸고 구글 프로필 이름 사용. 다른 사람에게 보이는 이름은 `저장된 이름 → 이메일 앞부분 → '나'` 순(`AppUserSettings.displayName`). 예전에 저장된 '홍길동'은 이름이 없는 것으로 보고, 로그인 상태면 앱 시작 때 구글 이름으로 채움. 계정 카드에 `이름 변경` 추가(내 프로필·공유 장부 멤버 명단에 반영)
- **문구**: 로그인·로그아웃·초대·동기화 상태를 짧은 `~해요`체로 (Firebase·초대번호 노출 제거), `기본 (혼자 쓰기)` / `프리미엄 (함께 쓰기)` → `혼자 쓰기` / `함께 쓰기`, 멤버 표시에서 예전 `(혼자 쓰기)`·예시 이름 꼬리표 제거(`MemberNames`), 처음 만드는 공통 생활비 멤버를 `나, 짝꿍` → `나`
- **초대 창**: 이메일 + 부를 이름(선택)만 남기고, 멤버 이름 목록 직접 편집·초대번호 칸 삭제. 로그인 전 `초대하기`는 로그인부터
- 검증: 단위 84건(이름·멤버 표시 4건 추가), 계측 26건(`AccountComponentsTest` 3건) 통과. 에뮬레이터에서 로그인 전 계정 카드 확인, 로그인 후 계정 행·초대 창은 캡처로 확인
- **미확인**: 실제 기기에서 다시 로그인했을 때 구글 이름으로 바뀌는지 (MANUAL_TEST_CHECKLIST 1번)

---

## 24단계: 장부 내역 수정 (2026-10-22)
- 장부의 확정 거래를 누르거나 연필 아이콘으로 **이름·금액·날짜·분류·메모** 수정 (`EditTransactionDialog`)
  - 날짜는 달력으로 고르고(오늘까지), 원래 시각은 유지. 지금 보는 정산 주기 밖으로 옮기면 스낵바로 안내
  - 작성자·공간·취소 여부·거래 종류(지출/수입/이체)는 바꾸지 않음
- `UpdateTransactionUseCase`: 바뀐 내용이 있을 때만 저장. 함께 쓰는 공통 생활비면 `updatedAt` 갱신 + `PENDING_UPLOAD`로 공유 장부에 올리고, 다른 멤버 휴대폰은 실시간 리스너가 더 최근 수정으로 덮어씀. 개인 용돈은 업로드하지 않음
- 정리: 개인 용돈 기록의 작성자로 남아 있던 예전 예시 이름 '홍길동'을 앱 시작 때 지금 이름으로 변경 (공통 생활비는 다른 멤버 기록이 섞여 있어 그대로)
- 검증: 단위 88건(`UpdateTransactionUseCaseTest` 4건 추가, 작성자 정리 검증 포함), 계측 29건(`EditTransactionDialogTest` 3건: 값 채움·저장, 금액 비우면 저장 불가, 날짜만 바꾸고 시각 유지) 통과. 에뮬레이터에서 금액 23,500 → 24,000 수정·목록 반영·스낵바 확인 후 원래대로 되돌림
- **미확인**: 두 기기에서 공통 생활비 수정이 실시간으로 반영되는지 (MANUAL_TEST_CHECKLIST 3번)

---

## 25단계: 휴대폰 알림 1차 — 새 결제 · 예산 · 자동 기록 멈춤 (2026-10-27)
- **새 결제 대기**: 결제 알림·문자가 대기내역에 들어오면 알림. `[공용에 저장] [개인에 저장]` 버튼으로 앱을 열지 않고 저장(`QuickSavePendingUseCase`, 분류는 추천 → 그 공간에서 배운 분류 → 첫 분류), 저장 후 `…에 저장했어요`로 바꿨다가 4초 뒤 사라짐. 취소·이체는 버튼 없이 앱에서 확인. 2건 이상 묶음, 앱에서 처리한 항목의 알림 자동 삭제(`PendingAlertCleaner`), 백그라운드 은행 불러오기는 `새 결제 N건`
- **예산 80% · 100%**: 공간마다 정산 주기마다 단계별 한 번(`CheckBudgetAlertUseCase` + 앱이 살아 있는 동안 거래 변화를 감시하는 `BudgetAlertMonitor`)
- **자동 기록 멈춤**: 결제 알림 읽기 권한을 쓰다가 끄면 12시간마다 확인해 한 번 알림(`StatusCheckWorker`), 은행 자동 불러오기 연속 3회 실패 시 한 번 알림. 다시 켜지거나 성공하면 알림 삭제
- 채널 3개(새 결제 / 예산 / 자동 기록 상태), 잠금화면에서 금액·가게 숨김, 알림을 누르면 해당 탭(대기내역·홈·장부·설정)으로. 설정에 `알림` 카드(권한 요청 · 종류별 설정)
- 검증: 단위 97건(`AlertUseCasesTest` 9건 추가), 계측 29건 통과. 에뮬레이터에서 알림 권한 허용 → 예시 결제 알림 표시·버튼 2개 확인 → `개인에 저장` → 알림이 `내 개인 용돈에 저장했어요`로 바뀐 뒤 사라지고 장부에 저장됨 → 40만 원 테스트 지출로 `내 개인 용돈 예산의 80%를 썼어요` 알림 확인 후 테스트 거래 삭제
- **미확인**: 알림 읽기 권한을 끈 뒤 12시간 확인 알림, 은행 자동 불러오기 연속 실패 알림, 실제 기기 잠금화면 표시 (MANUAL_TEST_CHECKLIST 6-1)
- 2단계 후보: 함께 쓰는 멤버 소식(서버 푸시 필요), 미처리 대기내역 저녁 알림, 정산 주기 시작 요약

---

## 26단계: 공용·개인 분류 따로 관리 (2026-10-28)
- 설정의 분류 섹션이 상단에서 고른 장부의 분류만 보여 다른 장부 분류를 고치려면 장부를 바꿔야 했음 → `분류 관리`에 `공용 분류 | 개인 분류` 탭 (`CategoryManagementSection`, 처음에는 지금 장부)
- `groupedForSpace`로 공간별 분류 묶음을 `categoryGroupsBySpace`에 담아 전달
- `AddCategoryUseCase`가 `AddCategoryResult`를 돌려줌: 같은 장부·같은 대분류 안 중복 이름 막기, 다른 장부의 대분류(또는 세부 분류) 아래 세부 분류 막기, 세부 분류는 대분류의 유형·색을 따름, 새 분류는 목록 맨 뒤
- `shortLabel()`(공용/개인)을 `ui/SpaceLabels.kt`로 옮겨 대기내역과 같이 사용
- 테스트: `CategoryUseCasesTest` 6건, `CategoryManagementSectionTest` 3건
- 남은 일: 분류는 서버로 동기화하지 않음 (공용 분류를 함께 쓰는 사람과 맞추기)

---

## 27단계: 공용 분류 동기화 (2026-10-28)
- 문제: 분류가 휴대폰에만 있어 상대가 만든 공용 분류가 내 휴대폰에 없고, 공용 거래는 휴대폰마다 다른 로컬 분류 id로 올라가 상대 휴대폰에서 엉뚱한 분류로 보일 수 있었음
- `CategoryEntity`에 `remoteId`(고유) · `updatedAt` 추가, DB v3 (`MIGRATION_2_3`: 기존 분류는 장부·대분류·이름으로 정한 값)
- 기본 분류는 `CategoryRemoteIds.named`로 모든 휴대폰에서 같은 원격 ID → 두 사람의 `식비`가 하나로
- `shared_spaces/{초대번호}/categories/{remoteId}`: 공유 장부 분류를 먼저 받아 합친 뒤 내 변경을 올림, 실시간 수신, `updatedAt` LWW, 삭제는 숨김, 처음 연결 때 같은 이름 분류 합치기 (`SharedCategorySync`)
- 공용 분류 추가·수정·삭제 → `PENDING_UPLOAD` + 동기화 요청. 개인 분류는 올리지 않음. 이름은 50자까지
- 거래에 `categoryRemoteId`·`subCategoryRemoteId`를 함께 올리고 받을 때 내 분류 id로 바꿈 (없으면 그 분류를 바로 받아옴, 예전에 받은 거래도 바로잡음)
- 분류 동기화가 실패해도 거래 동기화는 계속 (서버 규칙 배포 전에도 안전)
- `firestore.rules`: `categories` 하위 컬렉션 (멤버만, 필드 검증). 회원 탈퇴 시 혼자 남은 방장은 분류 문서도 삭제
- 검증: 단위 114건(`SharedCategorySyncTest` 7건, 분류 동기화 표시 3건, 기본 분류 원격 ID 1건), 계측 33건(마이그레이션 v2→v3 1건), 규칙 32건(공용 분류 4건). 에뮬레이터 기존 데이터로 v2→v3 마이그레이션 확인(분류 16개에 서로 다른 원격 ID)
- 새 규칙을 `<firebase-project-id>`에 배포 (dry-run으로 서버 컴파일 확인 후 `firebase deploy --only firestore:rules`, 2026-10-28)
- **미확인**: 실제 두 휴대폰 사이 동기화 (두 휴대폰 모두 이 버전으로 업데이트 필요, MANUAL_TEST_CHECKLIST 5-1)

---

## 28단계: 로그인해 둔 상태에서도 초대 자동 수락 (2026-10-28)
- 문제: 초대장은 구글 로그인할 때만 확인해서, 이미 로그인해 둔 사람은 초대를 받아도 로그아웃 후 다시 로그인해야 연결됨
- `RemoteSyncManager`: 초대 수락 부분을 `findUsableInvitation`·`acceptInvitation`으로 떼어 로그인과 함께 사용, `acceptPendingInvitationIfSignedIn` 추가 (15초 안에는 다시 조회하지 않음, 실패하면 다음에 바로 다시 확인)
- `AcceptPendingInvitationUseCase`: 로그인 상태일 때만 확인, 수락하면 함께 쓰기로 저장하고 공유 장부 동기화 시작. 내가 바꾼 이름으로 수락
- 앱을 열거나 앱으로 돌아올 때(`ON_RESUME`) 확인, 수락하면 `{초대한 사람}님의 초대를 받아 공유 장부에 연결됐어요.` 안내
- 검증: 단위 테스트 `AcceptPendingInvitationUseCaseTest` 3건
- **미확인**: 실제 두 휴대폰에서 로그인해 둔 상태로 초대 → 자동 연결 (MANUAL_TEST_CHECKLIST 2)

---

## 29단계: 거래 유형 바꾸기 (2026-11-02)
- 문제: 장부에 저장한 거래는 유형을 못 바꿨고, 대기 카드의 `집계 제외` 토글은 지출↔이체만 오가서 수입을 이체로 바꾸면 지출로 돌아옴
- 장부 내역 수정에 `지출 | 수입 | 이체/제외` 추가 (`UpdateTransactionUseCase`에 `type`), 공통 생활비는 기존 수정처럼 공유 장부에도 반영
- 대기 카드의 `집계 제외` 토글을 `유형` 세그먼트로 교체
- `CategoryDefaults.pickForType`: 지출↔수입이면 그 유형의 분류로, 이체/제외면 지금 분류 유지. 내역 수정에서 원래 유형으로 되돌리면 원래 분류로
- 이체 쌍: 한쪽을 지출·수입으로 바꿔 저장하면 상대 항목이 함께 사라지던 문제 수정, 둘 다 이체일 때만 함께 처리
- 검증: 단위 121건(유형 변경 1건, `pickForType` 1건, 이체 쌍 2건 추가), `EditTransactionDialogTest` 5건(유형 변경 2건 추가). 에뮬레이터에서 대기 카드 지출→수입→이체→지출, 수입으로 저장 후 장부에서 이체로 변경 확인
- **미확인**: 두 휴대폰 사이 유형 변경 동기화 (MANUAL_TEST_CHECKLIST 6-2)

---

## 30단계: 알림이 안 오는 경우 막기 (2026-11-02)
- 문제: 알림 권한을 설정 화면에서만 요청해 켜지 않은 사람은 아무 알림도 못 받았고, 못 보낸 예산·자동 기록 알림을 보낸 것으로 기록해 켠 뒤에도 다시 오지 않았음. 앱은 종류별로 꺼진 알림과 배터리 최적화를 몰랐음
- 알림 권한: 튜토리얼 뒤 홈에 처음 들어올 때 한 번 요청 (DataStore `notification_permission_asked`, 이미 쓰던 사람도 업데이트 후 한 번)
- `rememberEnableNotifications`: Android가 권한 창을 다시 띄워 주면 요청, 두 번 거절했으면 알림 설정 화면으로
- 대기내역: 새 결제 알림을 받을 수 없으면 `🔔 새 결제 알림 켜기`. 돌아올 때(`ON_RESUME`) 권한 상태를 다시 확인
- `notifyBudget`·`notifyCollectionStopped`가 실제로 보냈는지 돌려주고, 보낸 경우에만 기록
- `AndroidAppNotifier.canNotify(context, 채널)`: 꺼진 채널이면 보내지 않음. 설정 > 알림에 `일부 알림 꺼짐` 표시
- 설정 > 알림: 배터리 최적화 대상이면 `배터리 사용 제한` + `배터리 설정`(앱 정보 화면). `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`는 Play 정책상 사용 앱이 제한되어 쓰지 않음
- 검증: 단위 124건(못 보낸 알림 재전송 3건 추가), 계측 39건(`NotificationSettingsContentTest` 4건 추가). 에뮬레이터에서 권한 창 표시, 거절 후 대기내역·설정 표시, 재요청, 두 번 거절 후 알림 설정 이동, `새 결제` 채널 끔 표시, 배터리 줄과 앱 정보 이동 확인
- **미확인**: 삼성 실기기의 배터리 제한·절전 앱 동작, 켠 뒤 예산 알림이 실제로 다시 오는지 (MANUAL_TEST_CHECKLIST 6-1). `isIgnoringBatteryOptimizations`는 삼성의 절전 앱 목록까지 알려주지 않을 수 있음

---

## 31단계: 함께 쓰기 허가제 (2026-11-03)
- 문제: `userTier`는 앱이 직접 쓰는 값이라 누구나 설정에서 `함께 쓰기`로 바꾸고 방을 만들 수 있었음
- Firestore `pro_members/{소문자 이메일}`을 허가 명단으로 추가. 앱은 쓸 수 없고 Firebase 콘솔에서만 관리. 이메일은 공개 저장소에 두지 않음
- `firestore.rules`: 방·거래·분류의 모든 읽기·쓰기, 초대 수락에 허가 필요. 초대장은 상대도 허가받아야 만들 수 있음. 초대장 조회·삭제와 내 프로필은 허가와 무관 (회원 탈퇴 유지)
- `RemoteSyncManager`: 로그인·초대 수락·초대 보내기 전에 허가 확인, 허가가 없으면 저장된 플랜과 관계없이 `FREE`
- `UpdateUserTierUseCase`: `함께 쓰기`로 바꾸기 전에 허가 확인 (확인하지 못해도 바꾸지 않음). `SyncOnAppStartUseCase`: 허가가 취소됐으면 `혼자 쓰기`로, 인터넷 오류로 확인하지 못하면 그대로
- 검증: 규칙 39건(허가 7건 추가, 예전 규칙으로 돌리면 5건 실패), 단위 126건 통과
- 허가 명단에 현재 구글 계정 2개를 추가한 뒤 새 규칙을 실제 프로젝트에 배포 (dry-run으로 서버 컴파일 확인, 게시된 규칙이 저장소 파일과 같음을 확인, 2026-11-03)
- **미확인**: 실제 폰·계정으로 허가받지 않은 계정 차단과 허가 취소 (MANUAL_TEST_CHECKLIST 2). 계측 테스트는 실행하지 않음

---

## 32단계: 수입을 쓸 수 있는 금액에 더하기 (2026-11-12)
- 문제: 남은 예산을 `목표 예산 - 지출`로만 계산해 수입이 들어와도 쓸 수 있는 금액이 늘지 않았고, 수입 합계는 계산만 하고 화면에 보이지 않았음
- `CalculateBudgetSummaryUseCase`: `쓸 수 있는 금액 = 목표 예산 + 이번 주기 수입`(취소·이체 제외). 남은 예산, 사용률, 하루 권장 지출을 이 금액 기준으로 계산 (`BudgetSummary.availableBudgetAmount` 추가)
- 홈 예산 카드: 수입이 있으면 `수입 (예산에 더함) +금액` 줄 표시, 초과 문구 `목표 초과 금액` → `예산 초과 금액`
- 예산 80%·100% 알림(`CheckBudgetAlertUseCase`): 수입까지 더한 금액 기준. 목표 예산이 없는 공간은 수입이 있어도 알리지 않음. 넘었을 때 알림 문구는 수입이 있으면 `목표+수입 ○○원보다 …`
- 검증: 단위 128건 통과 (수입으로 초과 예산 회복 1건, 수입이 알림을 늦추는 1건 추가, 기존 요약 테스트 기대값 수정)
- **미확인**: 실제 폰 화면 (MANUAL_TEST_CHECKLIST 6-2)

---

## 33단계: 거래 내역 CSV 내보내기 (2026-11-22)
- 설정 > `내역 내보내기 (CSV)`: 장부(공통 생활비 · 개인 용돈 · 전체), 기간(정산 주기 한 달 단위 시작 ~ 끝, `이번 달`·`지난 달`·`최근 3개월`·`최근 6개월` 빠른 선택, 36개월 전까지)을 골라 `CSV로 저장`
- 파일 저장 창(`ActivityResultContracts.CreateDocument("text/csv")`)에서 고른 위치에만 씀 (`ExportFileWriter` → `AndroidExportFileWriter`), 저장소 권한 없음. 파일 이름 제안: `가계부_<장부>_<시작 달>[_<끝 달>].csv`
- `ExportTransactionsCsvUseCase`: 장부마다 자기 월 기준일로 기간 계산, 오래된 순서. 취소된 거래는 `취소` 열에 표시, 지우는 중인 거래는 제외, 숨긴 분류 이름도 표시
- `TransactionCsv`: UTF-8 BOM + CRLF, 쉼표·따옴표·줄바꿈 처리, `= + - @`로 시작하는 칸은 `'`를 붙여 엑셀 수식 실행 방지
- 검증: 단위 133건(내보내기 5건 추가), `CsvExportContentTest` 4건(에뮬레이터에서 직접 실행해 통과, Gradle 계측 실행은 에뮬레이터 메모리 부족으로 프로세스가 끊겨 확인 못 함). 에뮬레이터에서 예시 데이터를 넣고 저장 창 → Downloads에 저장 → 파일 내용(BOM, 2건)과 안내 문구 확인
- **미확인**: 실제 폰에서 저장한 파일을 엑셀·구글 시트로 열기 (MANUAL_TEST_CHECKLIST 6-3)

---

## 34단계: 비상금 (2026-12-22)
- 월과 상관없이 잔액이 이어지는 주머니 하나. 이 휴대폰의 `pocket_entries`(DB v4, `MIGRATION_3_4`)에만 저장하고 동기화·분석·CSV에는 넣지 않음
- 홈 상단 세 번째 칸 `비상금` → `PocketScreen`(잔액, 넣기·꺼내기, 전체 기록 수정·삭제). 직접 꺼낼 때는 잔액까지만
- 넣기 `내 용돈에서 | 장부와 상관없이`, 꺼내기 `바로 씀 | 내 용돈으로`. 용돈과 연결한 돈은 지출·수입으로 세지 않고 쓸 수 있는 금액에서 빼거나 더함 (예산 카드 `비상금으로 옮김` 줄, 80%·100% 알림도 같은 기준). 공통 생활비와는 연결하지 않음
- 대기내역 `저장할 곳`에 비상금 추가(`SecondPocket.DESTINATION_ID`), 취소 카드에 `비상금에 환불로 넣기`. 비상금을 고른 이체 항목은 일괄 승인에서 제외

---

## 35단계: 지출·수입 분석 (2026-12-22)
- 장부 탭 `내역 | 분석`. 유형, 기간(이번 달·3개월·6개월·직접), 분류, 가게 이름·메모 검색
- 여러 달은 월별 막대그래프 + 분류 목록, 막대를 누르면 그 달의 도넛 + 분류별 금액·비율·증감 목록으로 이동하고 뒤로 가면 비교로 돌아옴. `이번 달`은 바로 도넛
- 지난 기간과 비교할 때 이번 주기가 진행 중이면 지난 기간도 같은 날짜까지만 (`CalculateLedgerAnalysisUseCase`)
- 검증(34·35단계): 단위 142건 통과(9건 추가), 에뮬레이터에서 마이그레이션 4건·분석과 비상금 화면 3건·대기내역 화면 5건 통과. 에뮬레이터에서 v3 앱 위에 덮어 설치 후 DB v4 확인, 예시 내역으로 밝은·어두운 화면 확인
- **미확인**: 실제 폰 (MANUAL_TEST_CHECKLIST 6-4, 6-5)

---

## 36단계: CSV 예약 저장 (2026-12-25)
- 설정 > `내역 예약 저장 (CSV)`: `매일 | 매주(요일) | 매월(1~30일·말일)`, 시각, 담을 기간(직전 기간 · 이번 달 처음부터 · 최근 3개월), 장부, 폴더(폴더 선택 창에서 한 번 고름)
- `CsvSchedule`(다음 저장 시각·밀린 예약·담을 날짜 계산), `RunCsvScheduleUseCase`(저장), `CsvExportWorker`(1회 작업을 이어 붙임), `AndroidExportFolderWriter`(고른 폴더에만 씀), 설정은 별도 DataStore(`household_csv_schedule`)
- 휴대폰이 꺼져 놓친 예약은 원래 날짜의 파일로 나중에 저장. 저장하지 못하면 알림 한 번, 폴더를 다시 고르면 밀린 파일을 바로 저장
- 직접 내보내기와 CSV 만드는 부분을 `buildTransactionsCsv`로 함께 씀
- 검증: 단위 155건 통과(13건 추가), `CsvScheduleContentTest` 4건·`CsvExportContentTest` 4건 통과. 에뮬레이터에서 앱 프로세스를 끝낸 상태로 예약 시각에 저장, 폴더가 없을 때 알림, 폴더를 다시 골라 밀린 파일 저장, 밝은·어두운 화면 확인. Android가 작업을 묶어 1~2분 늦게 실행되는 것도 확인
- **미확인**: 실제 폰의 절전 상태에서 얼마나 늦는지, 휴대폰을 껐다 켠 뒤의 예약 (MANUAL_TEST_CHECKLIST 6-3-1)

---

## 37단계: 고정비 (2026-12-25)
- 공통 생활비 홈: 합계 카드(생활비 + 고정비, 월 이동) → `생활비 | 고정비` → 고른 쪽 내용. 고정비는 정해둔 항목별로 쓴 금액만 합산하고 월별 막대그래프를 보여줌. 용돈·비상금 화면은 그대로
- 고정비로 쓴 돈은 생활비의 남은 예산, 하루 권장 지출, 80%·100% 알림에서 제외
- 공용 분류의 `고정비` 대분류(정해진 원격 ID) + 세부 분류로 저장해 기존 분류 동기화를 그대로 씀 (DB 버전·Firestore 규칙 변경 없음). 항목은 홈 > 고정비 > `항목 편집`에서 추가·수정·삭제하고 설정 > 분류 관리에는 보이지 않음
- 대기내역의 공용 지출에 `종류: 생활비 | 고정비`(항목이 있을 때만). 항목마다 결제 이름을 적으면 가맹점 규칙으로 저장해 미리 고름 (이 휴대폰에만)
- 검증: 단위 168건 통과(13건 추가), 에뮬레이터에서 `FixedCostHomeTest` 4건·대기내역 5건·분류 관리 3건·분석 3건 통과. 항목 추가 → 직접 입력 → 예시 알림을 고정비로 저장 → 합계 → 항목 삭제(`그 외`), 밝은·어두운 화면 확인
- **미확인**: 두 휴대폰 사이의 고정비 동기화, 실제 결제 알림에서 결제 이름으로 미리 고르기 (MANUAL_TEST_CHECKLIST 6-6)

---

## 38단계: 공용 비상금과 분석 영역 필터 (2026-12-26)
- 공통 생활비 홈 `생활비 | 고정비 | 비상금`. 공용 비상금은 두 사람이 함께 보는 잔액으로 달이 바뀌어도 이어지고, 합계 카드에 비상금으로 쓴 돈(초록)을 더함. 기존 비상금은 `내 비상금`으로 이름만 바꿈
- 넣기 `생활비에서 | 따로 넣기`, 꺼내 쓰기 `바로 씀 | 생활비로 옮김`. 넣은 돈은 지출로 세지 않고, 생활비와 오간 돈만 남은 예산과 80%·100% 알림에 반영
- 공통 생활비 거래 + 전용 공용 분류(`SharedPocket`, `SharedPocketMove`, 정해진 원격 ID)로 저장해 기존 동기화를 그대로 씀 (DB 버전·Firestore 규칙 변경 없음)
- 대기내역의 공용 지출 `종류`에 비상금 추가(공용 비상금을 한 번 쓴 뒤부터). 비상금으로 저장한 가게는 분류로 배우지 않음
- 장부 > 분석 > 지출에 `전체 | 생활비 | 고정비 | 비상금` 필터(여러 개 선택). 여러 영역은 쌓은 막대와 영역 목록, 고정비만은 항목별, 비상금만은 쓴 내역
- 검증: 단위 181건 통과(13건 추가), 에뮬레이터에서 `FixedCostHomeTest` 6건·분석 4건·대기내역 5건·거래 수정 5건·분류 관리 3건 통과. 넣기 → 꺼내 쓰기 → 예시 알림을 비상금으로 저장 → 분석 필터, 밝은·어두운 화면 확인
- **미확인**: 두 휴대폰 사이의 공용 비상금 동기화 (MANUAL_TEST_CHECKLIST 6-7)

---

## 39단계: 저축 (2026-12-27)
- 공통 생활비 홈 `생활비 | 고정비 | 비상금 | 저축`. 적금·청약 같은 항목마다 모은 돈이 달이 바뀌어도 쌓이고, 쓴 돈에는 넣지 않고 합계 카드 아래 줄에 `이번 달 모은 돈`(보라)으로 따로 표시
- 모으기 `따로 넣기 | 생활비에서`, 꺼내기 `따로 꺼냄 | 생활비로 옮김`. 생활비와 오간 돈만 남은 예산과 80%·100% 알림에 반영
- 모두 `TRANSFER` 거래 + 전용 공용 분류(`Saving`, `SavingMove`, 정해진 원격 ID)로 저장해 기존 동기화를 그대로 씀 (DB 버전·Firestore 규칙 변경 없음)
- 대기내역의 공용 `종류`에 저축 추가(항목이 있을 때, 이체/제외로 들어온 적금 이체도). 저축은 이체여도 결제 이름을 배움
- 장부 > 분석에 `저축`(공통 생활비만): 달마다·항목별로 넣은 돈
- 고정비 항목 화면을 `SharedItemsScreen`으로 옮겨 저축과 함께 씀 (`SaveSharedItemUseCase`, `DeleteSharedItemUseCase`)
- 검증: 단위 193건 통과(12건 추가), 에뮬레이터에서 `FixedCostHomeTest` 9건·분석 5건·대기내역 5건·거래 수정 5건·분류 관리 3건 통과. 항목 추가 → 모으기 → 꺼내기 → 예시 이체를 저축으로 저장 → 분석, 밝은·어두운 화면 확인
- **미확인**: 두 휴대폰 사이의 저축 동기화, 실제 적금 이체 알림 (MANUAL_TEST_CHECKLIST 6-8)

---

## 40단계: 은행 빠른조회 삭제와 Google Play 준비 (2026-12-30)
- **은행 빠른조회 삭제**: 화면, 주기 작업, 실패 알림, 암호화 저장소, OkHttp·Jsoup을 모두 뺌. 조회에 실패하면 예시 거래 3건을 실제 내역처럼 대기내역에 넣던 문제도 함께 없어짐. 예전 기록을 읽기 위해 `IngestionSource.KB_QUICK_WEB_BETA` 값만 남김
- 이미 설치한 폰에 남은 계좌 정보·암호화 키·예약 작업은 앱을 켤 때 `RemovedBankInquiryCleaner`가 지움
- **문자 권한을 디버그 빌드로 옮김** (`app/src/debug/AndroidManifest.xml`). 출시 빌드에는 `RECEIVE_SMS`가 없고 문자 버튼과 문구도 숨김 (`SmsCapture`)
- **알림 읽기 동의 창**: 권한을 켜기 바로 전에 수집·저장·공유 내용을 알리고 동의받음 (대기내역, 설정)
- **개인정보처리방침**: 설정 > 앱 정보, `docs/privacy-policy.html`. 두 문구가 같은지 `PrivacyPolicyTest`로 확인. 웹용 계정 삭제 안내는 `docs/delete-account.html`
- **스토어 자료**: `store/PLAY_STORE_GUIDE.md`(등록 순서, 설명 문구, 데이터 보안 답변), `store/graphics/`
- 예시 데이터의 문자(SMS) 항목을 KB Pay 알림으로 바꾸고, 달과 상관없이 `10월 개인 용돈`으로 나오던 제목을 `이번 달 개인 용돈`으로 고침
- 검증: 단위 190건 통과(삭제한 기능의 테스트 4건 제거, 방침 문구 테스트 1건 추가), 에뮬레이터 화면 테스트 43건 통과(`PrivacyDialogsTest` 3건 추가). `lintVitalRelease` 통과, 출시 빌드에 문자 권한과 빠른조회 코드가 없고 16KB 정렬 확인. 출시 APK로 튜토리얼 → 예시 데이터 → 동의 창 거절·동의 → 방침 읽기까지 직접 확인. 예전 버전의 계좌 정보 파일이 업데이트 후 지워지는 것도 확인
- **미확인**: 업로드 키로 서명한 빌드, Play에서 설치한 앱의 구글 로그인과 동기화(Play 앱 서명 SHA-1 등록 필요), 실제 결제 알림

---

## 41단계: 백업·복원과 동기화 덮어쓰기 수정 (2026-12-30)
- **백업과 복원** (설정 > 백업과 복원): 장부 DB와 설정을 zip 파일 하나로 저장하고, 새로 설치한 앱에서 불러옴. 디버그 키로 설치한 앱을 Play 버전으로 바꿀 때 용돈·내 비상금·집밥 기록을 옮기려는 것
- 로그인 정보와 초대번호는 파일에 넣지 않음. 함께 쓰던 공통 생활비는 이미 서버에 있는 거래를 복원하지 않고 로그인한 뒤 다시 받음(예전 내용이 되살아나지 않도록). 올리지 못한 거래는 복원
- 파일을 검사하고 이전 DB 버전이면 올린 다음, 앱을 다시 열 때 Koin 시작 전에 파일을 교체 (`PendingRestore`). 손상된 파일이면 지금 기록은 그대로
- **동기화 덮어쓰기 수정**: 올릴 내역이 없으면 공통 생활비 전체를 다시 올려, 앱이 꺼진 동안 상대가 고치거나 지운 내역이 되돌아갈 수 있었음(첫 커밋부터). 전체는 공유 장부에 새로 연결될 때만 올리고, 서버의 `updatedAt`이 더 나중이면 덮어쓰지 않음. 올리는 사이에 다시 고친 내역은 다음에 또 올림
- 검증: 단위 197건 통과(7건 추가), 에뮬레이터에서 `AndroidBackupRepositoryTest` 6건·`BackupCardTest` 2건·`SharedUploadTest` 5건과 기존 화면 테스트 통과. 디버그 앱에서 백업 → 앱 삭제 → 출시 앱 설치 → 복원까지 직접 확인(용돈·내 비상금·공통 생활비 금액, 대기내역, 화면 스타일 일치). 백업이 아닌 파일은 거절
- **미확인**: 실제 휴대폰에서의 백업·복원, 복원한 뒤 로그인해 공통 생활비를 다시 받는 것, 두 휴대폰 사이의 덮어쓰기 수정 (MANUAL_TEST_CHECKLIST 6-8-1, 6-9)
