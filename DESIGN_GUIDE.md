# HouseholdBook UI/UX 디자인 가이드 (`DESIGN_GUIDE.md` — Apple iOS HIG 에디션)

이 문서는 **HouseholdBook** 안드로이드 애플리케이션에 적용된 **Apple Human Interface Guidelines (iOS HIG / Cupertino)** 기반 디자인 시스템, 컬러 토큰, 전용 컴포넌트([IosComponents.kt](app/src/main/java/com/budget/householdbook/core/designsystem/IosComponents.kt)) 및 시각적 레퍼런스 링크를 관리하는 문서입니다.
- 기능/도메인 명세: [GUIDE.md](GUIDE.md)
- 기술 스택 명세: [TECH_STACK.md](TECH_STACK.md)
- 파일 위치: iOS 전용 컴포넌트는 `core/designsystem/IosComponents.kt`, 컬러·테마·서체 토큰은 `ui/theme/` (`Color.kt`, `Theme.kt`, `Type.kt`)에 있습니다.

---

## 1. Apple Human Interface Guidelines (HIG) 시각적 레퍼런스 링크

본 앱의 UI는 Material 3의 두꺼운 테두리/그림자 대신 **Apple iOS (지갑/건강/설정 앱)** 특유의 정갈한 여백, `#F2F2F7` 그룹형 배경, `0.5dp` 헤어라인 구분선, 슬라이딩 세그먼트 피커를 채택했습니다.

| Apple HIG 공식 가이드 & 레퍼런스 | 본 앱에 적용된 컴포넌트 | 바로가기 링크 |
| :--- | :--- | :--- |
| **Apple HIG — Color (iOS System Colors)** | `systemBlue(#007AFF)`, `systemGreen(#34C759)`, `systemRed(#FF3B30)`, `systemOrange(#FF9500)`, `systemGroupedBackground(#F2F2F7)` | [Apple HIG - Color 공식 문서](https://developer.apple.com/design/human-interface-guidelines/color) |
| **Apple HIG — Segmented Controls** | 상단 `[우리집 공통 생활비 \| 내 개인 용돈]` 및 장부 `[전체 \| 지출 \| 수입 \| 이체]` 슬라이딩 피커 (`IosSegmentedControl`) | [Apple HIG - Segmented Controls](https://developer.apple.com/design/human-interface-guidelines/segmented-controls) |
| **Apple HIG — Lists and Tables (`insetGrouped`)** | 그림자 없이 `#F2F2F7` 배경 위에 떠 있는 `14.dp` 곡률의 순백색 그룹 카드 + `0.5dp` 헤어라인 구분선 (`IosInsetGroupedCard`) | [Apple HIG - Lists and Tables](https://developer.apple.com/design/human-interface-guidelines/lists-and-tables) |
| **Apple HIG — Buttons (`tinted` & `filled`)** | 외곽선(Border) 없이 12% 투명도의 틴트 배경을 갖는 버튼(`IosTintedButton`)과 단색 채움 버튼(`IosFilledButton`) | [Apple HIG - Buttons](https://developer.apple.com/design/human-interface-guidelines/buttons) |
| **Apple HIG — Tab Bars (`UITabBar`)** | Material 기본 하단 바 대신 iOS 18 스타일 **플로팅 캡슐 독(`IosFloatingCapsuleTabBar`)** + 선택 탭 알약(Pill) 하이라이트 + Filled/Outlined 아이콘 대비 + `systemRed` 정사각형 배지(`16.dp`, 곡률 `4.dp`) 적용 (상세: 2장) | [Apple HIG - Tab Bars](https://developer.apple.com/design/human-interface-guidelines/tab-bars) |
| **Dribbble — iOS Finance & Wallet UI** | Apple Card / Apple Wallet 감성의 예산 게이지 및 거래 리스트 | [Dribbble - iOS Wallet & Expense UI 보기](https://dribbble.com/search/ios-wallet-expense-app) |

---

## 2. 기존 Material 3 대비 Apple HIG 변경점 비교

| 요소 | 변경 전 (Material 3 기본) | 변경 후 (Apple iOS HIG 스타일) |
| :--- | :--- | :--- |
| **배경 & 카드 (Surface)** | 회색 그림자(Elevation 2dp)가 들어간 두꺼운 카드 | **그림자 0dp** + iOS Grouped Background(`#F2F2F7` / Dark `#000000`)와 순백색 카드(`#FFFFFF` / Dark `#1C1C1E`), 곡률 `14.dp` |
| **상단 공간 전환 & 필터** | 체크 아이콘이 붙는 Material `FilterChip` 나열 | 회색 트랙(`#E5E5EA`) 내부에서 흰색 썸(Thumb)이 움직이는 **`IosSegmentedControl` (`UISegmentedControl`)** |
| **액션 버튼 (`삭제/분할/수정/저장`)** | 검은색/회색 테두리가 둘러진 `OutlinedButton` | 테두리 없이 부드러운 틴트 배경(`tintColor.copy(alpha = 0.12f)`)을 사용하는 **`IosTintedButton`** + **`IosFilledButton`** |
| **리스트 구분선** | 두꺼운 `1.dp` Divider 또는 개별 카드 남발 | 하나의 `IosInsetGroupedCard` 내부에서 **`0.5.dp` `IosHairlineDivider`(`#C6C6C8`)**로 정교하게 행 구분 |
| **하단 탭 바 (`IosFloatingCapsuleTabBar`)** | 화면 바닥에 꽉 찬 직사각형 바 또는 색상만 바뀌는 탭 | **[방안 B] iOS 18 스타일 플로팅 캡슐 독(`RoundedCornerShape(32.dp)`)** + 선택 탭 알약 하이라이트 + **Filled/Outlined 아이콘 대비** + `systemRed(#FF3B30)` 배지 |

---

## 3. Apple iOS 시맨틱 컬러 토큰 ([Color.kt](app/src/main/java/com/budget/householdbook/ui/theme/Color.kt))

| 토큰명 | Light Mode | Dark Mode | 용도 |
| :--- | :--- | :--- | :--- |
| **`IosSystemBlue`** | `#007AFF` | `#0A84FF` | **공통 생활비 (`SHARED`)** 메인 틴트 컬러 및 수입 표시 |
| **`IosSystemGreen`** | `#34C759` | `#30D158` | **개인 용돈 (`PERSONAL`)** 메인 틴트 컬러 |
| **`IosSystemRed`** | `#FF3B30` | `#FF453A` | 지출 금액, 예산 초과 경고, 파괴적 액션(`삭제`) 및 탭 바 알림 배지 |
| **`IosSystemOrange`** | `#FF9500` | `#FF9F0A` | **집밥 절약 카운터** 포인트 컬러 (Apple Fitness 링 감성) |
| **`IosSystemGray`** | `#8E8E93` | `#8E8E93` | 보조 설명 텍스트, 섹션 헤더(`IosSectionHeader`), 비활성 탭 아이콘 |
| **`IosSystemGray5`** | `#E5E5EA` | `#2C2C2E` | `IosSegmentedControl` 트랙 배경 및 비활성 `IosPillChip` 배경 |
| **`IosSystemGray6`** | `#F2F2F7` | `#000000` | 전체 화면 기본 배경 (`systemGroupedBackground`) |
| **`IosCardSurface`** | `#FFFFFF` | `#1C1C1E` | `IosInsetGroupedCard` 표면 색상 (`secondarySystemGroupedBackground`) |

---

## 4. 한글 버튼/칩 반응형 레이아웃 필수 규칙 (세로 줄바꿈 절대 금지)

1. **`Row` 내 좌측 텍스트 `Modifier.weight(1f)` 필수**:
   - 좌측에 제목/설명 `Column`이 있고 우측에 버튼(`일괄 승인`, `단가 설정`, `검수하기` 등)이 올 때는 반드시 좌측 `Column`에 `Modifier.weight(1f)`를 지정하여 우측 버튼의 가로 폭이 절대 침범받지 않도록 합니다.
2. **모든 버튼 및 칩 텍스트 한 줄 고정 (`maxLines = 1, softWrap = false`)**:
   - [IosComponents.kt](app/src/main/java/com/budget/householdbook/core/designsystem/IosComponents.kt)의 `IosTintedButton`, `IosFilledButton`, `IosPillChip`, `IosSegmentedControl`은 내부적으로 `maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis`가 강제되어 있어 어떤 기기 해상도에서도 글자가 세로(`일\n괄\n승\n인`)로 꺾이지 않습니다.

---

## 5. 카테고리 & 세부 카테고리 UI 가독성 규칙 (방안 1 + 방안 3 적용)

카드 내부나 다이얼로그에 10~20개의 상위/세부 카테고리 칩(`FlowRow`)을 한꺼번에 늘어놓는 '칩 구름(Chip Cloud)' 현상을 방지하기 위해 다음 2가지 규칙을 표준으로 사용합니다.

1. **[방안 1] 선택(Picker) UI — 1줄 요약 바 + 2단(2-Pane) iOS 바텀시트 (`IosCategorySelectorField`)**:
   - **적용 화면**: [PendingQueueScreen.kt](app/src/main/java/com/budget/householdbook/ui/queue/PendingQueueScreen.kt) (검수 카드, 단건 수정 모달, 분할 등록 모달), [LedgerScreen.kt](app/src/main/java/com/budget/householdbook/ui/ledger/LedgerScreen.kt) (직접 입력 모달)
   - 평소에는 카드/모달 내부에 **`분류   [ 🍔 식비 › 🛵 배달/외식   변경 › ]`** 형태의 깔끔한 **단 1줄(`38.dp`)** 만 표시합니다.
   - 터치 시 하단에서 **2단 분할(2-Pane) `ModalBottomSheet`**가 올라오며, **좌측(42%)에서 상위 카테고리**를 탭하면 **우측(58%)에서 세부 카테고리**를 즉시 체크(`✓`)하고 원탭으로 닫힙니다.
2. **[방안 3] 조회/관리(Display) UI — 칩 나열 대신 들여쓰기된 iOS Sub-Row 리스트 정렬**:
   - **적용 화면**: [DashboardScreen.kt](app/src/main/java/com/budget/householdbook/ui/dashboard/DashboardScreen.kt) (`카테고리 및 세부 카테고리별 지출`), [SettingsAndCategoryScreen.kt](app/src/main/java/com/budget/householdbook/ui/settings/SettingsAndCategoryScreen.kt) (`카테고리 및 세부 분류`)
   - 상위 카테고리 행 아래에 캡슐 칩을 흩뿌리지 않고, **좌측 들여쓰기(`· 🥬 식재료/장보기` / `↳ 🛵 배달/외식`) + 우측 정렬(`145,000원 (88%)` 또는 수정/삭제 아이콘)** 구조의 정돈된 Sub-Row 테이블로 표시하여 시선이 위에서 아래로 편안하게 흐르도록 유지합니다.

---

## 6. Apple iOS Dark Mode (OLED Pure Black & Elevated Surface) 아키텍처

1. **3단계 테마 전환 (`ThemeMode` — [Models.kt](app/src/main/java/com/budget/householdbook/domain/model/Models.kt))**:
   - `SYSTEM("📱 기기 설정")`, `LIGHT("☀️ 밝은 화면")`, `DARK("🌙 어두운 화면")` 3가지 모드를 지원하며, [UserPreferencesRepository.kt](app/src/main/java/com/budget/householdbook/core/datastore/UserPreferencesRepository.kt)의 DataStore에 영구 저장됩니다.
   - **빠른 전환**: 상단 네비게이션 바([MainActivity.kt](app/src/main/java/com/budget/householdbook/MainActivity.kt)) 우측의 `밝게 / 어둡게` 캡슐 버튼으로 어느 탭에서든 원터치 전환이 가능하며, **설정 탭** 상단의 `화면 스타일` 세그먼트 컨트롤에서도 변경할 수 있습니다.
2. **iOS 다크 모드 계층별 명도 대비 (Elevation by Luminance)**:
   - 다크 모드에서는 그림자 대신 표면의 밝기 차이로 깊이를 표현합니다:
     - **기본 배경 (`systemGroupedBackground`)**: `#000000` (`IosSystemGray6Dark`, OLED Pure Black)
     - **1단 그룹 카드 (`secondarySystemGroupedBackground`)**: `#1C1C1E` (`IosCardSurfaceDark`)
     - **2단 컨트롤 트랙 (`tertiarySystemGroupedBackground`)**: `#2C2C2E` (`IosSystemGray5Dark`)
     - **3단 세그먼트 활성 썸 (`IosSegmentedThumbDark`)**: `#3A3A3C` — 카드(`#1C1C1E`) 및 트랙(`#2C2C2E`) 위에서도 선택된 탭이 선명하게 부각됩니다.
   - 안드로이드 시스템 상태바·내비게이션바 아이콘 색상도 `WindowCompat.getInsetsController`를 통해 라이트/다크 전환 시 실시간으로 동기화됩니다.

---

## 7. 추가 화면 요소 (2026-10-18)

1. **월 정산 기준일 입력 (`BillingStartDayField` — `core/designsystem/BillingStartDayField.kt`)**:
   - `[날짜 지정 | 매월 말일]` `IosSegmentedControl` + 날짜 지정 시 `1 ~ 28일` 숫자 입력. 홈 `목표·기준일 편집` 다이얼로그와 설정 탭 예산 카드에서 같은 컴포넌트를 씁니다.
   - 표기는 `BillingCycleCalculator.startDayLabel()`로 통일합니다 (`매월 25일`, `매월 말일`).
2. **취소 원본 선택 (`CancelTargetPickerDialog` — `ui/queue/PendingQueueScreen.kt`)**:
   - `결제 취소 확인 필요` 카드 상단에 `systemRed` 12% 틴트 안내 박스 + `원본 결제 선택` 채움 버튼.
   - 다이얼로그는 후보 결제를 둥근 행(`10.dp`)으로 나열하고, 오른쪽에 금액과 `전체 취소`(`systemRed`) / `부분 취소`(`systemOrange`) 라벨, 선택 시 체크 아이콘을 표시합니다.
3. **집밥 절약 홈 화면 위젯 (`MealSaverWidgetProvider` — `res/layout/widget_meal_saver.xml`)**:
   - 4×2 셀, 곡률 `22.dp` 카드(라이트 `#FFFFFF` / 다크 `#1C1C1E`, `values-night/widget_colors.xml`).
   - 상단 `🍚 집밥 절약 · {공간 이름}`, `systemOrange` 굵은 절약 금액, `이번 주기 N끼 직접 해결 · 기간`, 하단 `아침/점심/저녁/간식` 버튼 4개(`systemOrange` 12% 틴트, 곡률 `12.dp`, 한 줄 고정).
   - 버튼은 앱을 열지 않고 현재 선택된 공간에 바로 +1 기록하며, 카드의 나머지 영역을 누르면 앱이 열립니다.

4. **알림을 읽어올 금융사 선택 (`InstitutionPickerDialog` — `ui/settings/`)**:
   - 설정 > 결제 알림 카드에 `알림을 읽어올 금융사` 행(요약: `은행 23곳 · 카드 3곳 · 그 외 포함`) + `선택` 틴트 버튼.
   - 다이얼로그는 `전체 선택 / 전체 해제` 틴트 버튼 2개, 분류별 회색 소제목(시중은행·특수은행·인터넷은행·지방은행·상호금융·우체국·카드·간편결제·기타) 아래 체크박스 행, 저장 버튼에 선택 개수(`27곳 저장`) 표시.
5. **알림 읽기 동의 창 (`NotificationAccessDisclosureDialog` — `ui/settings/`)**:
   - 제목은 질문(`결제 알림을 읽어도 될까요?`), 첫 문단은 무엇을 언제 수집하는지 굵게, 그 아래 저장·공유 방법을 짧은 목록으로. 버튼은 `동의하고 켜기` / `동의하지 않음`이고, 바깥을 누르거나 뒤로 가면 동의하지 않은 것으로 처리.
   - 다른 안내와 섞지 않고 Android 설정을 열기 바로 전에만 보여줍니다.
6. **앱별 알림 제외 (`NotificationSourceExclusionDialog` — `ui/settings/`)**:
   - 설정 > 결제 알림 카드의 `앱별 알림 제외` 행(요약: `제외한 앱 없음 · 중복 알림 자동 거르기 켜짐`) + `관리` 틴트 버튼.
   - 다이얼로그 상단에 `같은 결제 알림 자동으로 거르기` 스위치, 아래로 알림을 보낸 앱(문자 맨 위, 나머지 이름 순) 목록. 각 행은 앱 이름 + 금융기관 이름(회색) + 스위치(켜짐 = 읽기).
   - 대기내역 삭제 다이얼로그에 `앞으로 '앱 이름' 알림은 읽지 않기` 체크박스 추가.
7. **새 알림 내역을 담을 공간**: 같은 카드 아래 `[보던 공간 | 공통 생활비 | 내 용돈]` `IosSegmentedControl` (세그먼트에 들어가도록 공간의 짧은 이름 사용).
8. **대기내역 화면 (`ui/queue/PendingQueueScreen.kt`)**:
   - 대기내역은 모든 공간의 항목을 함께 보여주는 수신함이므로 **상단 공간 전환(`IosSegmentedControl`)을 숨기고**, 상단 카드에 `개인 2건 · 공용 1건` 요약을 표시합니다.
   - 카드 구성: 출처 배지 → 가맹점·원문 / 금액 → `유형 [지출 | 수입 | 이체/제외]` 세그먼트 → `저장할 곳 [개인 | 공용]` 세그먼트(추천 공간 미리 선택) → 분류 1줄 바 → `삭제 · 분할 · 수정 · {공간}에 저장` 버튼.
   - 공간 선택(어디에 담을지)과 유형(합계에 어떻게 넣을지)은 서로 다른 결정이라 한 줄에 섞지 않습니다. 저장 버튼 글자는 고른 공간에 따라 `개인에 저장` / `공용에 저장`으로 바뀝니다.
   - 세그먼트·분류를 바꾸면 즉시 대기 항목에 저장되어 카드가 DB 값으로 다시 그려집니다 (스크롤·일괄 승인 때 선택이 사라지지 않도록). 수정 다이얼로그도 같은 `[개인 | 공용]` 세그먼트를 씁니다.
9. **장부 거래 행 (`ui/ledger/LedgerScreen.kt`)**:
   - 취소(↶ 아이콘) 직후 스낵바에 `되돌리기` 버튼(길게 표시)을 붙여 실수로 누른 경우 바로 원래대로 돌릴 수 있습니다 (`MainViewModel.undoSnackbar`).
   - 이미 취소된 행은 취소선 + `[취소됨]`과 함께 아이콘 대신 `취소 되돌리기` 텍스트 버튼(primary 색)을 보여줍니다.
   - 삭제(🗑)는 되돌릴 수 없으므로 확인 다이얼로그를 거치며, 결제가 취소된 경우라면 삭제 대신 취소를 쓰도록 안내합니다.
10. **함께 쓰는 멤버 관리 (`SharedMembersDialog` — `ui/settings/`)**:
   - 설정 > 내 구글 계정 카드의 `함께 쓰는 멤버 관리` 틴트 버튼으로 엶. 상단에 초대번호, 멤버 행(이름 · `(나)` · 상태 배지 `방장`(primary) / `함께 쓰는 중`(systemBlue) / `수락 대기`(systemOrange), 아래에 이메일), 행 오른쪽에 `초대 취소` 또는 `내보내기`(systemRed 텍스트 버튼).
   - 하단 `새로 초대하기` 틴트 버튼, 방장이 아니면 `이 공유 장부에서 나가기`(systemRed 틴트). 방장에게는 나갈 수 없다는 안내 문구.
   - `내보내기`·`나가기`는 무엇이 남고 무엇이 사라지는지 설명하는 확인 다이얼로그(systemRed 확인 버튼)를 거칩니다. 초대 취소는 되돌릴 일이 적어 바로 실행합니다.
11. **처음 실행 튜토리얼 (`OnboardingScreen` — `ui/onboarding/`)**:
   - 탭 바 없이 전체 화면. 상단 오른쪽 `건너뛰기`(systemGray 텍스트 버튼, 마지막 장에서는 숨김), 가운데 `HorizontalPager`, 아래 페이지 점(선택 시 `22.dp` 알약 + 장별 색), 맨 아래 `다음` 채움 버튼.
   - 한 장의 구성: `128.dp` 원(장별 색 14% 틴트) 안 이모지 → 제목 `25.sp` Bold → 설명 `15.sp` systemGray(가운데 정렬) → 핵심 기능 알약(장별 색 12% 틴트, 한 줄 고정)을 세로로 쌓음.
   - 제목·설명은 `Typography.bodyLarge`를 바탕으로 해 한국어 구절 단위 줄바꿈을 적용하고, 문장은 의미 단위로 직접 `
`을 넣어 단어 중간에서 끊기지 않게 합니다.
   - 마지막 장: `시작하기`(채움) + `예시 데이터로 둘러보기`(틴트) 두 버튼을 세로로.
12. **방장 넘기기 · 회원 탈퇴 (`SharedMembersDialog`, `DeleteAccountDialog` — `ui/settings/`)**:
   - 멤버 관리 다이얼로그: 방장이고 함께 쓰는 멤버가 있으면 `새로 초대하기` 아래 `방장 넘기기` 틴트 버튼 → `누구에게 방장을 넘길까요?` 목록(이름 + 회색 이메일, 함께 쓰는 중인 멤버만) → 확인 다이얼로그(확인 버튼은 primary, 되돌리기 어려운 삭제·내보내기와 구분).
   - 회원 탈퇴는 자주 쓰지 않으므로 계정 카드 맨 아래 오른쪽에 `회원 탈퇴` 회색 작은 텍스트 버튼으로 둡니다.
   - 탈퇴 다이얼로그: 굵은 `{이메일} 계정으로 탈퇴합니다.` → 지워지는 것·남는 것 글머리표 → systemRed 8% 틴트 박스의 `이 휴대폰의 기록도 모두 지우기` 체크박스(기본 꺼짐, 켜면 설명이 경고 문구로 바뀜) → 회색 본인 확인 안내 → 실패하면 이유를 systemRed 글자로 다이얼로그 안에 표시. 진행 중에는 `탈퇴하기` 버튼 안에 작은 진행 표시, 버튼·바깥 터치로 닫기 비활성화.
13. **한국어 줄바꿈과 글자 언어**: `Type.kt`의 기본 글자 스타일은 `localeList = ko-KR`로 고정합니다. Android의 어절 단위 줄바꿈(`WordBreak.Phrase`)은 글자 언어가 한국어일 때만 동작하므로, 휴대폰 언어가 영어여도 단어 중간에서 끊기지 않게 하기 위함입니다. 다이얼로그 본문처럼 `fontSize`만 지정한 `Text`도 `style = MaterialTheme.typography.bodyMedium` 등을 바탕으로 해야 이 설정이 적용됩니다.
14. **아낀 금액 직접 입력 (`CustomMealSavingDialog` — `ui/mealsaver/`)**:
   - 홈 `집밥 절약 기록` 카드와 집밥절약 탭의 끼니 버튼 4개 아래에 전체 폭 `✏️ 아낀 금액 직접 입력` 틴트 버튼(systemOrange).
   - 다이얼로그: 회색 안내 문구 → `아낀 금액 (원)` 숫자 입력(아래에 `8,500원`처럼 금액 표시, 100만 원 초과 시 systemRed 안내) → `+1천 · +5천 · +10천` 빠른 더하기 틴트 버튼 3개 → `무엇을 아꼈나요? (선택)` → systemOrange `기록하기`(금액이 없거나 너무 크면 비활성).
   - 집밥절약 탭에서는 위 `메뉴 메모` 칸에 적어 둔 내용을 `무엇을 아꼈나요?`에 미리 채웁니다. 기록 목록에서는 횟수 없이 `✏️ 직접 입력`으로 표시합니다.
15. **계정 카드 · 초대 (`AccountComponents.kt` — `ui/settings/`)**:
   - 섹션 이름은 `계정`. 로그인 전: 굵은 `로그인하고 가족과 함께 쓰기` + 회색 설명 + 채움 버튼 `Google로 계속하기`(누르면 바로 구글 계정 선택 창, 이메일·이름 입력 없음).
   - 로그인 후(`AccountProfileRow`): 44dp 원(primary 15% 틴트) 안에 이름 첫 글자 → 굵은 이름 / 회색 이메일 / 작은 회색 상태(`함께 쓰기 · 함께 쓰는 장부와 동기화됨`) → 오른쪽에 `이름 변경`(primary)·`로그아웃`(systemRed) 텍스트 버튼.
   - 초대(`InvitePartnerDialog`): `구글 계정 이메일` + `부를 이름 (선택)` 두 칸, 이메일 형식이 맞을 때만 `초대 보내기` 활성. 초대번호·멤버 이름 목록 직접 편집 칸은 두지 않습니다.
   - 문구 원칙: 개발 용어(Firebase, 초대번호, 플랜, 프리미엄)와 이모지 섞인 긴 안내 대신 짧은 `~해요`체. 이용 방식 이름은 `혼자 쓰기` / `함께 쓰기`.
16. **장부 내역 수정 (`EditTransactionDialog` — `ui/ledger/`)**:
   - 장부 행을 누르거나 행 오른쪽 아이콘 줄 맨 앞의 연필(회색)을 누르면 엽니다 (연필 → 취소 ↶ → 삭제 🗑 순).
   - 구성: 회색 한 줄(`지출`, 공통 생활비면 `지출 · 엄마님이 기록`) → `이름 (가게·내역)` → `금액 (원)`(아래에 `23,500원`) → `날짜`(달력 아이콘, 누르면 달력) → `분류` 1줄 선택 바 → `메모 (선택)` → `저장`(이름이 비었거나 금액이 0이면 비활성).
   - 날짜는 `2026년 10월 18일 (일)` 형식. 달력은 오늘까지만 고를 수 있고, 저장하면 원래 시각(시·분)은 그대로 둡니다. 달력의 월·요일 표기는 휴대폰 언어를 따릅니다.
   - 날짜를 바꿔 지금 보는 정산 주기 밖으로 옮겨지면 스낵바로 `다른 정산 주기에서 볼 수 있어요`를 알립니다.
17. **휴대폰 알림 (`core/notification/AndroidAppNotifier.kt`)**:
   - 작은 아이콘 `drawable/ic_notification.xml`(장부 윤곽 + 제본선 + 체크, 단색), 강조색 초록 `#34C759`.
   - 새 결제: 제목 = 가게 이름, 내용 = `-5,800원 · 어디에 저장할까요?`(수입은 `+`, 이체는 `이체`), 버튼 `공용에 저장` · `개인에 저장`. 버튼이 없는 항목은 `· 대기내역에서 확인해 주세요`. 저장 후 `내 개인 용돈에 저장했어요 / 장부에서 확인할 수 있어요`로 바꿨다가 4초 뒤 사라짐(소리 없음).
   - 예산: `{공간} 예산의 80%를 썼어요` / `남은 예산 94,200원 · 하루 3,248원 쓸 수 있어요`, 100%면 `{공간} 예산을 넘었어요` / `목표 …보다 … 더 썼어요`.
   - 자동 기록 멈춤: `결제 자동 기록이 멈췄어요` / `결제 알림 읽기 권한이 꺼져 있어요. 눌러서 다시 켜 주세요.`
   - 잠금화면 공개용 문구: `새 결제 1건` / `예산 알림` (금액·가게 이름 없음).
   - 설정 > `알림` 카드: `알림 켜짐/꺼짐`(일부 종류를 끄면 `일부 알림 꺼짐` + `새 결제·예산 알림이 꺼져 있어요…`) + 회색 설명 + 오른쪽 `알림 켜기`(벨 아이콘) 또는 `종류별 설정` 틴트 버튼. 배터리 최적화 대상이면 구분선 아래 `배터리 사용 제한` 줄과 `배터리 설정` 버튼.
   - 대기내역 상단 카드: 새 결제 알림을 받을 수 없으면 앰버 틴트 `🔔 새 결제 알림 켜기` 버튼 (`⚙️ 결제 알림 자동 인식 권한 켜기`와 같은 모양).
18. **분류 관리 (`CategoryManagementSection` — `ui/settings/`)**:
   - 섹션 제목 `분류 관리` + 오른쪽 `+ 대분류 추가`. 카드 맨 위 세그먼트 `공용 분류 | 개인 분류`, 아래 회색 설명 `{장부 이름} 장부에서(만) 쓰는 분류예요. 여기서 바꿔도 {다른 쪽} 분류는 그대로예요.`
   - 추가 창 제목 `공용 대분류 추가` / `개인 대분류 추가` + `{장부 이름} 장부에만 추가돼요.`
   - 분류가 없으면 `아직 분류가 없어요. 오른쪽 위 '+ 대분류 추가'로 만들어 보세요.`
   - 수정·삭제 아이콘의 접근성 이름은 `{분류 이름} 수정` / `{분류 이름} 삭제`.
19. **내 비상금 (`PocketScreen` — `ui/pocket/`)**:
   - 홈 상단 세 칸 `👤 용돈 | 👥 생활비 | 🐷 내 비상금`. 잔액 카드(`30.sp` Bold, 마이너스면 `systemRed`)에 `넣기`(채움)·`꺼내기`(틴트) 버튼, 아래에 전체 기록.
   - 입력 창은 고른 방식에 따라 예산이 어떻게 되는지 한 줄로 알려줍니다 (`내 용돈의 남은 예산이 그만큼 줄어요.`).
19-1. **고정비 (`FixedCostSection` — `ui/dashboard/`)**:
   - 공통 생활비 홈: 합계 카드(월 이동, `이번 달 쓴 돈` `30.sp` Bold, 생활비·고정비·비상금 비율 막대와 금액) → 세그먼트 `생활비 | 고정비 | 비상금 | 저축` → 고른 쪽 내용. 합계 카드는 어느 쪽을 골라도 그대로 둡니다.
   - 생활비는 분류 색 1번(파랑), 고정비는 2번(주황), 공용 비상금은 3번(초록)으로 막대와 월별 그래프를 맞춥니다 (`areaColor`).
   - 아직 결제가 없는 항목은 회색 `아직 없음` + `지난번에는 27일에 나갔어요`.
19-2. **공용 비상금 (`SharedPocketSection` — `ui/dashboard/`)**: 잔액 카드(`30.sp` Bold, 이번 달 넣은 돈·쓴 돈, `넣기`·`꺼내 쓰기`)와 기록 목록. 입력 창과 기록 줄은 내 비상금과 함께 쓰고 문구만 `PocketWording`으로 바꿉니다.
19-3. **분석 영역 필터**: `IosPillChip`에 영역 색 점(`dotColor`)을 붙입니다. 공통 생활비 지출의 도넛은 영역 색을 따르고 같은 영역의 분류는 옅어집니다 (`categoryColors`). 색만으로 구분하지 않도록 이름과 금액을 항상 함께 보여줍니다.
19-4. **저축 (`SavingSection` — `ui/dashboard/`)**: 합계 카드에서는 구분선 아래 한 줄(보라 점 + `이번 달 모은 돈` + `+금액`)로 쓴 돈과 떼어 둡니다. 저축 화면은 모은 돈 카드(`30.sp` Bold, `모으기`·`꺼내기`) → 항목별 금액 → 기록. 색은 밝은 화면 `#8E5BD9`, 어두운 화면 `#9A6CE0`(`savingColor`)이고, 분석에서는 항목 순서대로 옅어집니다.
20. **분석 그래프 (`ui/ledger/AnalysisCharts.kt`)**:
   - 분류 색은 금액이 큰 순서로 5개까지: 밝은 화면 `#257DE0 #F47230 #00B894 #F2A600 #EE7FAC`, 어두운 화면 `#338CED #E76624 #00A888 #D28E05 #E24D8B`. 색약에서도 이웃 조각이 구분되는지 검사한 순서이므로 바꾸면 다시 확인합니다. 6번째부터는 회색 `그 외`.
   - 색만으로 구분하지 않도록 분류 이름·비율·금액을 항상 함께 적고, 글자에는 그래프 색을 쓰지 않습니다.
   - 막대는 칸 전체가 누르는 영역. 진행 중인 달은 옅게(45%) + `진행 중`. 6개월보다 길면 옆으로 밀어서 봅니다.
   - 늘어난 금액: 지출이면 빨강, 수입이면 초록 (줄면 반대).
