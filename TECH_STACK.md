# HouseholdBook 기술 스택 및 아키텍처 명세 (`TECH_STACK.md`)

이 문서는 **HouseholdBook** 프로젝트의 빌드 환경, 라이브러리 버전 표준, 의존성 주입(DI), 오프라인 퍼스트(Offline-First) 데이터베이스, 백그라운드 수집/동기화 등 **기술적 구현 명세**를 별도로 관리하는 문서입니다.
- 도메인 요구사항 및 기능 정책: [GUIDE.md](GUIDE.md)
- UI/UX 디자인 및 와이어프레임 명세: [DESIGN_GUIDE.md](DESIGN_GUIDE.md)

---

## 1. 플랫폼 및 빌드 환경 표준 (Build & SDK Standards)

현재 프로젝트의 최신 Gradle/AGP 환경에서 **빌드 충돌 없는 안정성(Stability-First)**을 최우선으로 설정합니다.

| 항목 | 설정 값 | 선정 이유 및 기술적 규칙 |
| :--- | :--- | :--- |
| **Gradle / AGP** | `Gradle 9.5.0` / `AGP 9.3.3` | 프로젝트 기본 구성 유지 |
| **Kotlin** | `2.2.10` (`kotlin-compose` 플러그인) | Compose Compiler 내장 플러그인 사용 |
| **Java / JVM Target** | **`JavaVersion.VERSION_17`** | 최신 Room, Coroutines, KSP 빌드 호환성 보장 (기존 `11`에서 상향) |
| **minSdk** | **`26` (Android 8.0)** | 별도 Desugaring 없이 `java.time.LocalDate`, `YearMonth`, `ZonedDateTime`을 네이티브로 사용하여 월 기준일(`billingStartDay`) 계산의 정확성 보장 |
| **targetSdk / compileSdk** | `37` | Android 최신 권한 및 백그라운드 정책 대응 |

---

## 2. 핵심 기술 스택 및 라이브러리 선정 (Core Libraries)

### 2.1. 의존성 주입 (DI): `Koin Compose` (안정성 최우선)
- **선정 이유**: `AGP 9.3.3` + `Gradle 9.5` + `Kotlin 2.2.10` 최신 환경에서 Dagger/Hilt의 ASM 바이트코드 변환 및 KSP 버전 결합 이슈를 원천 배제하고, 순수 Kotlin 기반으로 100% 충돌 없이 동작하는 **Koin (`io.insert-koin:koin-androidx-compose`)**을 표준 DI로 채택합니다.
- **모듈 구성 (`di/AppModule.kt`)**: 4개 모듈을 `appModules` 리스트로 묶어 `HouseholdBookApp`에서 로드합니다.
  - `databaseModule`: `AppDatabase`(Room, `Migrations.ALL` 적용) 및 각 `DAO` 싱글톤
  - `repositoryModule`: 데이터 소스(`UserPreferencesRepository`, `SecureCredentialManager`, `KbQuickInquiryScraper`, `BackgroundWorkScheduler`, `RemoteSyncManager`)와 `domain/repository` 인터페이스 구현체를 `single` + `bind`로 연결 (예: `singleOf(::RoomPendingQueueRepository) { bind<PendingQueueRepository>() }`, `UserPreferencesRepository` → `SettingsRepository`, `FirebaseSharedSyncRepository` → `SharedSyncRepository`, `AndroidMealWidgetRefresher` → `MealWidgetRefresher`)
  - `useCaseModule`: 상태 없는 `domain/usecase` 클래스와 ViewModel용 번들(`PendingQueueUseCases` 등)을 `factoryOf(::...)`로 등록
  - `viewModelModule`: `viewModelOf(::MainViewModel)` (생성자에 UseCase 번들 주입)

### 2.2. 로컬 데이터베이스 (Offline-First SSOT): `Room` + `KSP`
- **구성**:
  - `androidx.room:room-runtime`
  - `androidx.room:room-ktx` (Coroutines & `Flow` 쿼리 지원)
  - `androidx.room:room-compiler` (`ksp` 플러그인으로 코드 생성)
- **설계 원칙**:
  - `FREE` 티어와 `PRO` 티어 모두 **모든 UI 화면은 오직 로컬 Room DB의 `Flow`만 구독**합니다 (Single Source of Truth).
  - **스키마 버전 관리**: 현재 `version = 4`. `exportSchema = true` + KSP 인자 `room.schemaLocation`으로 `app/schemas/`에 버전별 JSON을 남기고, `core/database/Migrations.kt`의 단계별 마이그레이션만 사용합니다 (데이터를 지우는 `fallbackToDestructiveMigration` 사용 안 함).
    - v1 → v2: `transactions.remoteId` 고유 인덱스 추가 (기존 중복값은 지우지 않고 `-{id}`를 붙여 구분)
    - v2 → v3: `categories.remoteId`(고유) · `categories.updatedAt` 추가. 기존 분류는 `CategoryRemoteIds.named(장부, 대분류 이름, 이름)`으로 채움 (겹치면 숨긴 쪽에 `-{id}`)
    - v3 → v4: `pocket_entries`(비상금 기록) 테이블 추가. 기존 테이블은 그대로
    - 검증: `androidTest/.../MigrationTest.kt` (`room-testing`의 `MigrationTestHelper`, 스키마 JSON을 androidTest 에셋으로 포함)
  - 정산 시작일(`billingStartDay`: 1일~28일 또는 말일 `99`) 변경 시에도 데이터 마이그레이션이 필요 없도록, 거래 일시는 항상 `Long` (UTC Epoch Millis)으로 저장하고 `BETWEEN :startMillis AND :endMillis` 범위 쿼리로 집계합니다.

### 2.3. 설정 및 보안 저장소: `DataStore` & `Android Keystore`
- **Jetpack DataStore (`androidx.datastore:datastore-preferences`)**:
  - 현재 선택된 장부 공간 ID (`currentSpaceId`), 유저 티어 (`UserTier: FREE / PRO`), 끼니별 집밥 절약 단가 (`아침/점심/저녁/간식 금액`) 등 비민감 설정값을 반응형 `Flow`로 관리합니다.
- **보안 저장소 (`Android Keystore` + `AES/GCM/NoPadding` Cipher)**:
  - `[Beta]` KB국민은행 무로그인 빠른조회에 필요한 민감 파라미터(계좌번호, 생년월일, 빠른조회 비밀번호 등)는 평문 저장을 금지하며, `core/security/SecureCredentialManager`를 통해 암호화하여 저장합니다.

### 2.4. UI 및 네비게이션: `Jetpack Compose (Material 3)`
- **Compose BOM (`2026.02.01`)**:
  - `material3`, `ui`, `ui-tooling-preview`
  - `androidx.compose.material:material-icons-extended`: 상위/세부 카테고리 아이콘 및 끼니 아이콘 선택기 제공
- **Lifecycle & State**:
  - `androidx.lifecycle:lifecycle-runtime-compose` (`collectAsStateWithLifecycle`)
  - `androidx.lifecycle:lifecycle-viewmodel-compose`
- **Type-Safe Navigation (`androidx.navigation:navigation-compose` + `kotlinx-serialization-json`)**:
  - 문자열 라우트 대신 `@Serializable` data object 라우트(`DashboardRoute`, `PendingQueueRoute`, `LedgerRoute`, `MealSaverRoute`, `SettingsRoute`)를 사용합니다 (`ui/navigation/HouseholdDestinations.kt`).
  - `TopLevelDestination` enum이 라우트·탭 이름·헤더 제목·아이콘을 묶고, `HouseholdNavHost`(`composable<Route> { }`)가 화면을 연결합니다. 현재 탭은 `currentBackStackEntryAsState()` + `hasRoute()`로 판별해 헤더 제목과 플로팅 캡슐 탭 바(`IosFloatingCapsuleTabBar`) 선택 상태에 반영합니다.
  - 탭 전환(`navigateToTopLevel`)은 `popUpTo(시작 화면) { saveState = true }` + `launchSingleTop` + `restoreState`로 탭별 스크롤 상태를 보존하고, 화면 전환 애니메이션은 `EnterTransition.None`으로 꺼서 기존처럼 즉시 바뀝니다. 홈이 아닌 탭에서 뒤로 가기를 누르면 홈으로 돌아갑니다.

### 2.5. 자동 수집 및 `[Beta]` 은행 무로그인 빠른조회 스택
0. **금융기관 목록 (`domain/model/FinancialInstitutions.kt`)**:
   - 은행 23곳 + 카드사 3곳의 ID·표시 이름·분류·앱 패키지·문자 별칭·빠른조회 지원 상태를 한곳에서 관리합니다. 패키지 이름은 Google Play 스토어 상세 페이지로 확인했습니다 (2026-10).
   - 알림은 패키지로, 문자는 본문 별칭(긴 것부터 비교: `KB국민카드`가 `KB국민`보다 우선)으로 금융기관을 판별하고, `FinancialParserEngine`은 판별된 금융기관 이름만 가맹점명에서 지웁니다.
   - 사용자가 끈 금융기관은 `IngestRawNotificationUseCase`에서 걸러냅니다.
   - 같은 단계에서 알림 출처(앱 패키지 / `sms` / 패키지 없는 예시 알림은 `app:{이름}`)를 `seenSources`에 기록하고, `excludedSourceIds`에 든 출처는 건너뜁니다. 알림 리스너는 실제 앱 이름을 `PackageManager`로 읽으며, Android 11+ 패키지 공개 범위를 위해 `AndroidManifest.xml`의 `<queries>`에 지원 금융 앱 패키지를 선언합니다 (`FinancialInstitutions.kt`와 같게 유지).
   - 다른 출처의 같은 결제 알림은 `EnqueueParsedDraftUseCase`에서 최근 3분 대기 항목(상태 무관, `getRecentSince`)과 비교해 거릅니다 (`DuplicateAlertDetector`).
1. **푸시 알림 수집 (`NotificationListenerService`)**:
   - Android 프레임워크 기본 API 사용 (`AndroidManifest.xml`에 `BIND_NOTIFICATION_LISTENER_SERVICE` 권한과 함께 등록).
   - 프로세스 종료 후 알림 유실 방지를 위해 `onListenerDisconnected()`에서 `requestRebind()` 호출 필수.
2. **SMS 수집 (`BroadcastReceiver`)**:
   - `android.provider.Telephony.SMS_RECEIVED` 인텐트 필터 등록 (`RECEIVE_SMS` 런타임 권한은 사용자가 SMS 수집 옵션을 켰을 때만 요청하여 권한 거부 시에도 앱 알림 수집은 정상 작동하도록 격리).
3. **`[Beta]` KB국민은행 무로그인 빠른조회 스크래핑 (`OkHttp` + `Jsoup` / `WebView` Fallback)**:
   - `com.squareup.okhttp3:okhttp`: 빠른조회 페이지 HTTP POST 요청 및 세션/인코딩(`UTF-8` / `EUC-KR`) 처리.
   - `org.jsoup:jsoup`: 응답 HTML 테이블에서 거래일시, 출금액, 입금액, 잔액, 적요를 추출.
   - 은행별 연동은 `data/ingestion/kbquick/QuickInquiryProvider.kt` 인터페이스로 추상화하고, `KbQuickInquiryRepositoryImpl`이 저장된 자격증명의 `institutionId`에 맞는 provider를 골라 실행합니다 (현재 `KbQuickInquiryScraper`만 등록). 금융사 웹페이지의 보안 스크립트나 동적 렌더링 변경에 대응해야 하면 Headless `WebView` 기반 provider로 교체할 수 있습니다.
   - 자격증명 모델은 `QuickInquiryCredentials`(은행 ID + 계좌번호 + 생년월일 + 비밀번호 4자리)이며, 은행 ID는 평문, 나머지는 Keystore AES/GCM으로 암호화해 저장합니다.

### 2.6. Pro 티어 멀티유저 동기화 및 백그라운드 작업
1. **현재 동기화 방식 (`data/sync/RemoteSyncManager.kt`)**:
   - 거래 저장·취소·삭제 직후 `syncIfEligible()`을 호출해 `PRO` + 공유 활성화 상태일 때만 Firestore에 반영합니다.
   - 업로드 대상은 **`공통 생활비` 공간의 `PENDING_UPLOAD` 내역뿐**이며, `PENDING_DELETE` 내역은 원격 문서를 지운 뒤 로컬에서 제거합니다.
   - `shared_spaces/{inviteCode}/transactions`에 `SnapshotListener`를 연결해 상대방 변경(추가·수정·삭제)을 Room에 반영합니다. 충돌은 `updatedAt` 기준 LWW(Last-Write-Wins)로 해결합니다.
   - 초대번호는 `generateInviteCode()`가 `SecureRandom`으로 `HB-XXXX-XXXX` 형식(31자 × 8자리)을 발급합니다.
   - Firestore 구조: `users/{uid}`(프로필·플랜), `invitations/{inviteCode}__{partnerEmail}`(초대장), `shared_spaces/{inviteCode}`(방 정보 + `memberEmails` 접근 명단 + `joinedEmails` 초대를 수락한 멤버 + `memberNames` 이메일→이름), `shared_spaces/{inviteCode}/transactions/{remoteId}`(공통 생활비 내역), `shared_spaces/{inviteCode}/categories/{remoteId}`(공용 분류).
   - **공용 분류 동기화**: 분류의 로컬 id는 휴대폰마다 다르므로 `CategoryEntity.remoteId`로 같은 분류를 찾습니다. 기본 분류는 `CategoryRemoteIds.named(장부, 대분류 이름, 이름)`으로 모든 휴대폰에서 같은 값, 새 분류는 무작위 값.
     - 동기화 순서: 이번 실행에서 처음이거나 올릴 분류(`syncStatus = PENDING_UPLOAD`)가 있으면 공유 장부의 분류를 먼저 읽어 합친 뒤(`SharedCategorySync.applyRemote`) 없거나 내 쪽이 더 최근인 분류를 일괄 업로드 → 그다음 거래 업로드. 분류 동기화가 실패해도(예: 서버 규칙이 예전 버전) 거래 동기화는 계속하고 다음에 다시 시도.
     - 충돌은 `updatedAt` LWW. 삭제는 `isArchived`로 올림(문서는 지우지 않음). 처음 맞출 때 내 휴대폰에서 따로 만든 같은 이름 공용 분류는 로컬 id를 그대로 두고 원격 ID만 공유 장부 것으로 바꿔 하나로 합침.
     - 거래 문서에 `categoryRemoteId`·`subCategoryRemoteId`를 함께 올리고(예전 앱용 `categoryId`도 유지), 받을 때 원격 ID로 내 분류 id를 찾음. 아직 없는 분류면 그 분류(와 대분류) 문서를 바로 받아 넣음. 이미 받아 둔 거래도 원격 ID로 찾은 분류가 다르면 바로잡음.
     - `shared_spaces/{inviteCode}/categories`에도 `SnapshotListener`를 연결해 상대 변경을 반영.
   - 동기화 전 `ensureRoomMembership()`으로 방 문서의 `memberEmails`에 내 이메일이 있는지 확인하고, 방이 없으면 내가 방장인 새 방을 만듭니다. 멤버가 아니면 업로드·수신을 하지 않습니다.
   - 초대 시 상대 이메일을 먼저 `memberEmails`에 추가한 뒤 초대장을 만들고, 상대가 로그인하면 `PENDING` 초대장을 찾아 자동 연결(`ACCEPTED`)합니다. 이미 로그인해 둔 상대는 앱을 열거나 앱으로 돌아올 때(`ON_RESUME`, 15초 간격 제한) `RemoteSyncManager.acceptPendingInvitationIfSignedIn`이 같은 방식으로 수락합니다. 초대번호만 입력해서 다른 방에 들어가는 방식은 없습니다.
   - 클라우드 기능은 **구글 계정으로 로그인한 사용자만** 사용합니다 (Credential Manager의 구글 계정 선택 창, 익명 로그인 없음). 설정의 `Google로 계속하기` 한 번으로 로그인하며 이메일·이름을 직접 입력받지 않습니다. 장부에 보일 이름은 구글 프로필 이름이 기본이고 `이름 변경`으로 바꿀 수 있습니다 (`users/{uid}.displayName`과 방 문서 `memberNames`에 반영).
2. **WorkManager (`androidx.work:work-runtime-ktx`) — `data/work/`**:
   - `BackgroundWorkScheduler`(Koin single)가 모든 예약을 담당합니다.
   - `SyncWorker`: `syncIfEligible()`이 오프라인 등 일시적 오류로 실패하면 `NetworkType.CONNECTED` 조건의 1회 작업(`household_shared_sync_once`, KEEP, 지수 백오프 30초)을 예약해 인터넷 연결 즉시 `PENDING_UPLOAD / PENDING_DELETE`를 반영합니다. 놓친 변경 보정을 위해 6시간 주기 작업(`household_shared_sync_periodic`)도 앱 시작 시 등록합니다. 혼자 쓰기·로그인 안 됨 등 재시도로 해결되지 않는 경우는 바로 종료하고, 최대 8회까지만 재시도합니다.
   - `QuickInquiryWorker`: 설정의 **KB 계좌 내역 자동 불러오기 [Beta]**를 켜면 3/6/12/24시간 주기(`household_kb_quick_inquiry`, UPDATE)로 빠른조회를 실행해 신규 내역을 대기 큐에 적재합니다. 계좌 정보가 없으면 켤 수 없고, 실패 시 3회까지 재시도합니다.
   - `CsvExportWorker`: CSV 예약 저장. 다음 저장 시각까지 기다리는 1회 작업(`household_csv_export`)이 실행된 뒤 스스로 다음 작업을 이어 붙입니다(APPEND_OR_REPLACE). 설정을 바꾸면 REPLACE, 앱 시작 때는 KEEP으로 빠진 예약만 채웁니다. 정확한 알람 권한을 쓰지 않아 절전 중에는 늦게 실행될 수 있습니다.
   - Worker는 `KoinComponent`로 UseCase를 주입받습니다 (기본 WorkerFactory 사용): `SyncWorker` → `SyncPendingSharedChangesUseCase`, `QuickInquiryWorker` → `IsKbAutoInquiryReadyUseCase` + `RunKbQuickInquiryUseCase`. 알림 리스너·SMS 리시버는 `IngestRawNotificationUseCase`, 위젯은 `RecordHomeCookedMealUseCase`·`GetMealWidgetSummaryUseCase`를 사용합니다.
3. **Firebase 연동 및 빌드 독립성**:
   - `app/google-services.json`이 있을 때만 `com.google.gms.google-services` 플러그인을 적용합니다 (`app/build.gradle.kts`).
   - 런타임에는 `RemoteSyncManager.isFirebaseConfigured()`로 Firebase 초기화 여부를 확인하고, 설정이 없으면 로컬 전용으로 동작합니다. (별도 `RemoteSyncDataSource` 인터페이스 분리는 예정)
4. **보안 규칙 (`firestore.rules`)**:
   - 모든 규칙은 `sign_in_provider == 'google.com'` + `email_verified` 인 구글 로그인 사용자만 허용합니다 (익명 로그인 차단).
   - **구글 로그인 방식**: Credential Manager(`androidx.credentials` + `googleid`)의 `GetSignInWithGoogleOption`으로 Google ID 토큰을 받고 `GoogleAuthProvider.getCredential()` → `FirebaseAuth.signInWithCredential()`로 로그인합니다. 웹 클라이언트 ID는 google-services 플러그인이 만드는 `default_web_client_id` 리소스를 실행 중에 찾아 쓰며, 없으면(=Firebase에 SHA-1 미등록 상태로 받은 `google-services.json`) 설정 안내 문구를 보여줍니다. R8용 keep 규칙은 `keepRules/rules.keep`에 있습니다.
   - `pro_members/{소문자 이메일}`: 함께 쓰기 허가 명단. 앱은 쓰기·목록 조회가 불가능하고 Firebase 콘솔에서만 관리합니다. 내 문서는 누구나, 다른 사람 문서는 허가받은 사람만 `get`할 수 있습니다. 공유 장부(`shared_spaces`와 하위 문서)의 모든 읽기·쓰기와 초대 수락은 이 명단에 있어야 하고, 초대장은 상대도 명단에 있어야 만들 수 있습니다. 초대장 조회·삭제와 `users/{uid}`는 허가와 관계없이 동작해 허가가 취소된 계정도 회원 탈퇴를 할 수 있습니다.
   - `users/{uid}`: 본인만 읽기·쓰기. `uid`/`email` 필드는 토큰 값과 같아야 합니다. `userTier`는 사용자가 쓰는 값이라 권한 판단에 쓰지 않습니다.
   - `shared_spaces/{inviteCode}`: 방 문서는 `memberEmails`에 포함된 멤버만 조회·수정합니다. 멤버 명단 변경은 **방장은 자유롭게(방장 제외 불가)**, 방장이 아닌 멤버는 초대(추가)·자기 참여 기록·아직 참여하지 않은 초대 취소·자기 나가기만 할 수 있고, 참여한 다른 멤버를 내보낼 수 없습니다. `joinedEmails`는 항상 `memberEmails` 안에 있어야 합니다 (`joinedEmails`가 없는 예전 방도 허용). 새 방은 `HB-XXXX-XXXX` 형식(`isValidInviteCode`)일 때만, 나 혼자 멤버·방장으로 만들 수 있습니다. 방장은 `ownerEmail`로 판단하며(`ownerUid`는 참고용), 방장 정보는 **방장 넘기기**(지금 방장만, 이미 참여한 멤버에게만, 같은 변경에서 명단은 그대로)와 새 방장이 `ownerUid`를 자기 uid로 채우는 경우에만 바뀝니다. 방 삭제는 방장만 할 수 있고(회원 탈퇴 시 혼자 남은 방장의 정리), 멤버는 최대 10명입니다. 하위 `transactions`도 멤버만 읽고 쓰며 `remoteId`·`spaceId`·`amount`·`updatedAt`을 검증합니다. 하위 `categories`도 멤버만 읽고 쓰며 `remoteId`(문서 ID와 같음)·`spaceId`(공통 생활비만)·`name`(1~50자)·`transactionType`·`isArchived`·`updatedAt`·`parentRemoteId`를 검증합니다.
   - `invitations/{inviteCode}__{email}`: 방 멤버만, 이미 `memberEmails`에 추가된 상대에게만 만들 수 있습니다. 초대한 사람·초대받은 사람만 볼 수 있고, 초대받은 사람은 수락/거절 상태만 바꿀 수 있습니다.
   - **회원 탈퇴**(`RemoteSyncManager.deleteAccount`)는 서버 함수 없이 앱에서 처리합니다: Credential Manager로 구글 계정 재확인(`FirebaseUser.reauthenticate`) → 방 정리 → `invitations`(`inviterUid == 나`, `partnerEmail == 나` 쿼리) 일괄 삭제 → `users/{uid}` 삭제 → `FirebaseUser.delete()`. 이 휴대폰 기록까지 지우는 경우 `ActivityManager.clearApplicationUserData()`(`AndroidLocalDataResetter`)를 씁니다.
   - 규칙 파일은 앱 코드와 함께 바뀌므로, 앱 배포 전 `firebase deploy --only firestore:rules`로 게시해야 합니다. 예전 경로(`shared_spaces/__user_profiles__`, `__invitations__`, 방 문서 없는 예전 방)는 새 규칙에서 접근할 수 없습니다.
   - 남은 과제: 허가는 사람이 콘솔에서 직접 관리합니다 (결제를 붙이면 검증 후 Cloud Functions가 `pro_members`에 기록). 초대장은 로그인 시 자동 수락되므로, 수락 확인 화면 추가를 검토해야 합니다.

---

5. **휴대폰 알림 (`core/notification/`)**:
   - 도메인 인터페이스 `AppNotifier`(보내기)·`AlertStateRepository`(언제 보냈는지, DataStore `household_alert_state`) + Android 구현 `AndroidAppNotifier`·`AlertStateDataStore`. 판단 로직은 `domain/usecase/AlertUseCases.kt` (JVM 단위 테스트).
   - 새 결제: `IngestRawNotificationUseCase`가 대기 큐에 넣은 직후 알림. 버튼은 `NotificationActionReceiver`(goAsync) → `QuickSavePendingUseCase` → `ApprovePendingItemUseCase`.
   - 앱 프로세스가 살아 있는 동안 `HouseholdBookApp`에서 시작하는 감시: `BudgetAlertMonitor`(공간별 이번 주기 거래 Flow → `CheckBudgetAlertUseCase`, 한 시간마다 주기 재계산), `PendingAlertCleaner`(대기 목록에서 사라진 항목의 알림 삭제).
   - `StatusCheckWorker`(12시간, WorkManager)가 알림 읽기 권한을 확인 → `CheckCollectionStatusUseCase`. `MainActivity.onResume`에서도 같은 확인(알림 없이 기록만). `QuickInquiryWorker`는 결과를 `RecordBankInquiryResultUseCase`에 기록.
   - 알림을 누르면 `MainActivity`(singleTop)가 `open_tab` 값으로 대기내역·장부·홈·설정 탭을 엶.
   - `AndroidAppNotifier.canNotify(context, 채널)`: 권한 + 앱 알림 + 채널이 모두 켜져 있어야 보냄. `notifyBudget`·`notifyCollectionStopped`는 실제로 보냈는지 돌려주고, 판단 로직은 보낸 경우에만 상태를 기록함.
   - 권한 요청은 `HouseholdBookRootScreen`에서 한 번(DataStore `notification_permission_asked`). 이후 `rememberEnableNotifications`는 Android가 창을 다시 띄워 주면 요청, 아니면 알림 설정 화면을 엶.
   - 배터리는 `PowerManager.isIgnoringBatteryOptimizations`로 확인하고 앱 정보 화면으로 안내. `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` 권한은 Play 정책상 쓸 수 있는 앱이 제한되어 사용하지 않음.

## 3. 버전 카탈로그 구성 표준 (`gradle/libs.versions.toml`)

AI 에이전트가 `gradle/libs.versions.toml`을 업데이트할 때 사용할 권장 구성입니다.

```toml
[versions]
agp = "9.3.3"
kotlin = "2.2.10"
ksp = "2.2.10-2.0.2"
coreKtx = "1.19.0"
lifecycleRuntimeKtx = "2.9.0"
activityCompose = "1.13.0"
composeBom = "2026.02.01"
navigationCompose = "2.9.0"
room = "2.7.2"
datastore = "1.1.7"
koin = "4.1.0"
coroutines = "1.10.2"
serializationJson = "1.8.1"
workManager = "2.10.1"
okhttp = "4.12.0"
jsoup = "1.19.1"
firebaseBom = "33.10.0"
googleServices = "4.4.2"
junit = "4.13.2"
junitVersion = "1.3.0"
espressoCore = "3.7.0"

[libraries]
# AndroidX Core & Lifecycle
androidx-core-ktx = { group = "androidx.core", name = "core-ktx", version.ref = "coreKtx" }
androidx-lifecycle-runtime-ktx = { group = "androidx.lifecycle", name = "lifecycle-runtime-ktx", version.ref = "lifecycleRuntimeKtx" }
androidx-lifecycle-runtime-compose = { group = "androidx.lifecycle", name = "lifecycle-runtime-compose", version.ref = "lifecycleRuntimeKtx" }
androidx-lifecycle-viewmodel-compose = { group = "androidx.lifecycle", name = "lifecycle-viewmodel-compose", version.ref = "lifecycleRuntimeKtx" }
androidx-activity-compose = { group = "androidx.activity", name = "activity-compose", version.ref = "activityCompose" }

# Compose
androidx-compose-bom = { group = "androidx.compose", name = "compose-bom", version.ref = "composeBom" }
androidx-compose-ui = { group = "androidx.compose.ui", name = "ui" }
androidx-compose-ui-graphics = { group = "androidx.compose.ui", name = "ui-graphics" }
androidx-compose-ui-tooling = { group = "androidx.compose.ui", name = "ui-tooling" }
androidx-compose-ui-tooling-preview = { group = "androidx.compose.ui", name = "ui-tooling-preview" }
androidx-compose-ui-test-manifest = { group = "androidx.compose.ui", name = "ui-test-manifest" }
androidx-compose-ui-test-junit4 = { group = "androidx.compose.ui", name = "ui-test-junit4" }
androidx-compose-material3 = { group = "androidx.compose.material3", name = "material3" }
androidx-compose-material-icons-extended = { group = "androidx.compose.material", name = "material-icons-extended" }

# Navigation & Serialization
androidx-navigation-compose = { group = "androidx.navigation", name = "navigation-compose", version.ref = "navigationCompose" }
kotlinx-serialization-json = { group = "org.jetbrains.kotlinx", name = "kotlinx-serialization-json", version.ref = "serializationJson" }

# Room Database (Offline-First SSOT)
androidx-room-runtime = { group = "androidx.room", name = "room-runtime", version.ref = "room" }
androidx-room-ktx = { group = "androidx.room", name = "room-ktx", version.ref = "room" }
androidx-room-compiler = { group = "androidx.room", name = "room-compiler", version.ref = "room" }

# DataStore
androidx-datastore-preferences = { group = "androidx.datastore", name = "datastore-preferences", version.ref = "datastore" }

# Dependency Injection (Koin - Conflict-Free with AGP 9.x)
koin-android = { group = "io.insert-koin", name = "koin-android", version.ref = "koin" }
koin-androidx-compose = { group = "io.insert-koin", name = "koin-androidx-compose", version.ref = "koin" }

# Coroutines & WorkManager
kotlinx-coroutines-android = { group = "org.jetbrains.kotlinx", name = "kotlinx-coroutines-android", version.ref = "coroutines" }
androidx-work-runtime-ktx = { group = "androidx.work", name = "work-runtime-ktx", version.ref = "workManager" }

# Network & HTML Scraping ([Beta] KB 무로그인 빠른조회용)
okhttp = { group = "com.squareup.okhttp3", name = "okhttp", version.ref = "okhttp" }
jsoup = { group = "org.jsoup", name = "jsoup", version.ref = "jsoup" }

# Firebase (Pro 티어 함께 쓰기)
firebase-bom = { group = "com.google.firebase", name = "firebase-bom", version.ref = "firebaseBom" }
firebase-auth = { group = "com.google.firebase", name = "firebase-auth" }
firebase-firestore = { group = "com.google.firebase", name = "firebase-firestore" }

# Testing
junit = { group = "junit", name = "junit", version.ref = "junit" }
androidx-junit = { group = "androidx.test.ext", name = "junit", version.ref = "junitVersion" }
androidx-espresso-core = { group = "androidx.test.espresso", name = "espresso-core", version.ref = "espressoCore" }
kotlinx-coroutines-test = { group = "org.jetbrains.kotlinx", name = "kotlinx-coroutines-test", version.ref = "coroutines" }

[plugins]
android-application = { id = "com.android.application", version.ref = "agp" }
kotlin-compose = { id = "org.jetbrains.kotlin.plugin.compose", version.ref = "kotlin" }
kotlin-serialization = { id = "org.jetbrains.kotlin.plugin.serialization", version.ref = "kotlin" }
ksp = { id = "com.google.devtools.ksp", version.ref = "ksp" }
google-services = { id = "com.google.gms.google-services", version.ref = "googleServices" }
```

---

## 4. 레이어별 아키텍처 및 데이터 흐름 규칙 (Clean Architecture + UDF)

```mermaid
flowchart LR
    subgraph Ingestion["자동 수집 계층"]
        Noti["앱 푸시 알림 (KB/토스)"]
        SMS["SMS 문자"]
        KBWeb["[Beta] KB 빠른조회"]
    end

    subgraph DataLayer["Data Layer (Offline-First)"]
        Parser["파서 & 이체/취소 감지기"]
        RoomDB[("Room Local DB (SSOT)")]
        SyncMgr["Pro 티어 SyncManager (Firebase)"]
    end

    subgraph Domain["Domain Layer (순수 Kotlin)"]
        UseCases["UseCase (적재·승인·분할·취소·예산·집밥)"]
        RepoIf["Repository 인터페이스"]
    end

    subgraph UI["UI Layer (Jetpack Compose)"]
        VM["MainViewModel"]
        QueueUI["등록 대기 큐 화면"]
        DashUI["대시보드 / 장부 / 집밥 화면"]
    end

    Noti --> Parser
    SMS --> Parser
    KBWeb --> Parser
    Parser -->|"EnqueueParsedDraftUseCase"| UseCases
    QueueUI -->|"수정/분할/승인"| VM
    VM --> UseCases
    UseCases --> RepoIf
    RepoIf -.->|"Room/DataStore/Firebase 구현체"| RoomDB
    RoomDB -->|"ObserveHouseholdOverviewUseCase → StateFlow"| DashUI
    RoomDB <-->|"Pro 티어 & 온라인 시 양방향 동기화"| SyncMgr
```

### 4.1. 아키텍처 불변 규칙
1. **UI Layer (`ui/`)**:
   - 모든 화면(`Screen`)은 상태를 가진 `ViewModel` 연결 컴포넌트와 순수 상태만 전달받는 Stateless `Content` Composable로 분리하여 `@Preview` 및 UI 테스트가 용이하도록 작성합니다.
2. **Domain Layer (`domain/`)**:
   - Android 프레임워크 의존성(`Context` 등)을 갖지 않는 순수 Kotlin 패키지로 유지합니다.
   - `BillingCycleCalculator`(월 기준일 주기 계산), 이체/카드대금 감지, `CancelMatcher`(취소 내역 매칭)는 모두 단위 테스트(Unit Test)가 가능하도록 Android 의존성 없는 순수 로직으로 유지합니다.
   - 현재 위치: `core/common/BillingCycleCalculator.kt`, `data/ingestion/parser/FinancialParserEngine.kt`(이체 감지 포함 — 별도 `TransferDetector` 클래스 없음), `data/ingestion/parser/CancelMatcher.kt`. 3분 이내 이체 쌍 감지는 `EnqueueParsedDraftUseCase`에서 수행합니다.
   - **UseCase (`domain/usecase/`)**: 대기 큐 적재·승인·분할·취소 연결, 거래, 카테고리, 예산 요약, 집밥, 동기화 규칙을 담당하며 `domain/repository/HouseholdRepositories.kt`의 인터페이스에만 의존합니다. 여러 저장을 묶는 원자성은 `TransactionRunner`(구현: `RoomTransactionRunner` = `withTransaction`)로 보장합니다.
   - Room Entity(`data/local/entity`)는 별도 매핑 없이 도메인 모델로 함께 사용합니다. 구글 로그인 창이 필요한 `SharedSyncRepository.signInWithGoogleAccount()`는 Activity를 `uiHost: Any?`로 받아 도메인에 Android 타입이 드러나지 않게 합니다.
   - 테스트: `app/src/test/.../HouseholdBookCoreTest.kt`, `CancelMatcherAndInviteCodeTest.kt`, `LastDayBillingCycleTest.kt`, `domain/usecase/PendingQueueUseCasesTest.kt`, `domain/usecase/BudgetMealAndSyncUseCasesTest.kt` (메모리 저장소 `FakeRepositories.kt` 사용)
3. **Data Layer (`data/`)**:
   - `Room` 트랜잭션을 적극 활용하여, 대기 큐에서 **[분할 승인(Split)]** 실행 시 `PendingTransaction 상태 변경(APPROVED)`과 `다중 TransactionEntity 삽입`이 원자적(Atomic)으로 처리되도록 보장합니다. UseCase는 `TransactionRunner.runInTransaction { }`을 호출하고, `RoomTransactionRunner`가 `database.withTransaction`으로 실행합니다.
   - `data/repository/RoomRepositories.kt`의 구현체는 DAO 위임만 하며 비즈니스 규칙을 두지 않습니다.

---

## 5. 출시 빌드 · 테스트 · CI

### 5.1. 출시 빌드 (`app/build.gradle.kts`)
- `release`에서 R8 코드 축소·난독화 사용 (`optimization { enable = true }`). 프로젝트 규칙은 `app/src/main/keepRules/*.keep`이며, 현재는 각 라이브러리(Room, WorkManager, Firebase, OkHttp, kotlinx-serialization)가 제공하는 규칙만으로 동작합니다. 출시 APK는 약 3.4MB (디버그 약 28MB).
- 서명: 루트의 `keystore.properties`(저장소 제외, 예시 `keystore.properties.example`)가 있으면 그 키로, 없으면 **로컬 확인용으로 디버그 키**로 서명합니다 (Play 업로드 불가, 빌드 시 경고 출력).

### 5.2. 테스트 구성
| 종류 | 위치 | 실행 |
| :--- | :--- | :--- |
| 단위 테스트 (도메인·UseCase) | `app/src/test/` | `./gradlew testDebugUnitTest` |
| DB 마이그레이션 | `app/src/androidTest/.../core/database/MigrationTest.kt` | 기기/에뮬레이터: `./gradlew connectedDebugAndroidTest` |
| Compose UI (대기내역·기준일 입력) | `app/src/androidTest/.../ui/`, `.../core/designsystem/` | 위와 같음 |
| Firestore 보안 규칙 | `firestore-tests/rules.test.mjs` | `cd firestore-tests && npm install && npm test` (Java 11+, Firebase 에뮬레이터 자동 실행) |
| 실제 계정이 필요한 흐름 | [MANUAL_TEST_CHECKLIST.md](MANUAL_TEST_CHECKLIST.md) | 사람이 직접 확인 |

> `connectedDebugAndroidTest`는 테스트 후 앱을 삭제하므로 기기에 남겨둘 데이터가 있으면 APK를 직접 설치하고 `adb shell am instrument -w com.budget.householdbook.test/androidx.test.runner.AndroidJUnitRunner`로 실행합니다.

### 5.3. CI (`.github/workflows/ci.yml`)
- `android`: JDK 25(Gradle 데몬 툴체인과 동일) → 디버그 빌드·단위 테스트·androidTest APK 빌드 → R8 출시 빌드 → `app/schemas/` 변경 누락 확인
- `firestore-rules`: Node 22 + JDK 21 → Firebase 에뮬레이터에서 보안 규칙 테스트
- 계측(UI·마이그레이션) 테스트는 에뮬레이터가 필요해 CI에서는 빌드만 확인합니다.
