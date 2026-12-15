<div align="center">

<img src="app/src/main/ic_launcher-playstore.png" width="96" alt="차곡 로고" />

# 차곡

**차곡차곡 쌓이는 가계부**

카드·은행 결제 알림을 자동으로 기록하는 안드로이드 가계부 앱

![Kotlin](https://img.shields.io/badge/Kotlin-2.2-7F52FF?logo=kotlin&logoColor=white)
![Jetpack Compose](https://img.shields.io/badge/Jetpack_Compose-Material_3-4285F4?logo=jetpackcompose&logoColor=white)
![Android](https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white)
![Wear OS](https://img.shields.io/badge/Wear_OS-4285F4?logo=wearos&logoColor=white)
![Room](https://img.shields.io/badge/Room-2.8-3DDC84?logo=android&logoColor=white)
![Supabase](https://img.shields.io/badge/Supabase-3FCF8E?logo=supabase&logoColor=white)

</div>

---

## 소개

차곡은 카드·은행·페이 앱의 결제 알림을 읽어 지출과 수입을 자동으로 기록하는 개인용 가계부 안드로이드 앱입니다.
기록은 폰 안의 Room DB에 먼저 저장되어 인터넷이 없어도 동작하고, 연결되면 Supabase와 동기화됩니다.
[chagok-web](https://github.com/MyLittleRengar/chagok-web)과 같은 Supabase 프로젝트를 사용하므로, 앱에서 수집한 내역을 웹에서도 그대로 볼 수 있습니다.

## 주요 기능

| 탭 | 기능 |
| --- | --- |
| 🏠 **홈** | 월 이동(‹ ›), 총 지출·수입, 월 예산 사용률, 오늘 쓸 수 있는 금액(하루 권장·오늘 사용), 요약 통계(일 평균·최대 지출·최다 카테고리), 카테고리별 지출, 최근 내역, 월간 회고, 미분류 지출 안내, 금액 가리기. 보일 카드와 순서는 설정에서 변경 |
| 🧾 **내역** | 목록·달력 보기, 오늘 / 어제 / 그저께 / 날짜 그룹, 가맹점·메모·#태그 검색(지난달 내역까지), 상세 필터(기간·금액 범위·카테고리), 정렬(최신순·오래된 순·금액 큰 순·작은 순), 스와이프로 삭제·분류, 여러 건 선택 후 일괄 삭제·분류·이체 표시, 실행 취소, 즐겨찾기로 저장, 가맹점·카테고리 상세(최근 12개월 추이, 건당 평균, 가맹점 순위) |
| 📊 **통계** | 지난 기간과 비교, 최근 6개 기간 월별 추이와 평균, 카테고리 순위, 요일별 지출, 가장 큰 지출 TOP 5 |
| 🎯 **계획** | 월 전체·카테고리별 예산, 저축 목표(입금·출금, 기한까지 매달 모을 금액), 반복 지출·수입(매월 며칠 자동 등록), 이번 기간 예정표(반복·할부·대출, 예산에서 예정 지출을 뺀 금액), 자산(계정별 잔액, 순자산, 잔액 한번에 갱신, 비상금 지표) |
| ⚙️ **설정** | 계정, 동기화, 앱 잠금, 화면 테마(기기 설정·라이트·다크), 금액 가리기, 홈 화면 카드, 알림 설정, 알림함, 수집 상태, 문자 수집, 수집 점검, 빠른 입력·위젯, 시계 연동, 백업 파일 저장, 접근성, 시작 안내 다시 보기 |

### 결제 알림 자동 기록

- 대상 앱(KB Pay, 신한카드·신한 SOL, 카카오뱅크, 토스, 카카오페이, 네이버페이, 농협, iM뱅크)의 알림에서 **금액·가맹점·지출/수입을 자동으로 추출**합니다.
- 잔액·누적·한도 금액은 건너뛰고, 취소 알림은 제외하며, 가맹점을 찾지 못하면 `확인 필요`로 저장합니다.
- 금액·가맹점·시각(분 단위)으로 만든 해시로 **같은 결제가 두 번 저장되지 않도록** 막습니다.
- 목록에 없는 앱도 결제 알림처럼 보이면 **후보 앱**으로 표시되고, 추가하면 함께 수집합니다. 후보 앱은 패키지명과 횟수만 저장합니다.
- **문자 수집**(선택): 앱 알림이 오지 않는 카드 승인 문자를 읽어 기록합니다. 인증번호·광고 문자는 읽지 않고, 문자 원문은 저장하지 않습니다.
- **공유로 입력**: 다른 앱의 결제 문구를 차곡으로 공유하면 금액·가맹점을 읽어 저장합니다.

### 알림

| 알림 | 내용 |
| --- | --- |
| 예산 알림 | 월 전체·카테고리 예산의 80%, 100%에 도달하면 알림 |
| 오늘의 한도 | 매일 정한 시각에 오늘 쓸 수 있는 금액, 오늘 지출이 하루 권장 금액을 넘으면 알림 |
| 이상 지출 알림 | 평소보다 큰 결제, 10분 안에 같은 가맹점·같은 금액으로 기록된 결제 |
| 큰 입금 알림 | 월급처럼 큰 입금(50만·100만·200만·300만원 이상 중 선택)이 기록되면 예산과 저축 목표 점검 안내 |
| 결제 분류 알림 | 미분류 새 결제를 알림의 카테고리 버튼으로 바로 분류하고, 가맹점을 자동 분류 규칙으로 저장 |
| 주간 리포트 | 선택한 요일·시각에 최근 7일 지출과 그 전 7일 대비 증감, 가장 많이 쓴 카테고리 |

보낸 알림은 **알림함**에 모여 다시 볼 수 있습니다.

### 위젯과 바로가기

| 종류 | 내용 |
| --- | --- |
| 지출 위젯 | 이번 달 지출과 예산 사용량 |
| 오늘 위젯 | 오늘 지출과 오늘 쓸 수 있는 금액 |
| 예산 위젯 | 카테고리별 예산 사용률 |
| 달력 위젯 | 한 달 지출을 날짜별로 표시 |
| 즐겨찾기 위젯 | 자주 쓰는 지출을 버튼 한 번으로 기록 |
| 빠른 설정 타일 | 현금 지출 빠른 입력 |
| 앱 아이콘 바로가기 | 빠른 입력, 내역, 통계, 계획 |

앱 잠금을 켜면 위젯의 금액은 가려집니다.

### Wear OS 시계 앱

- `wear` 모듈: 시계에서 이번 달 지출, 오늘 지출, 예산 사용률과 남은 금액을 보고, 즐겨찾기를 눌러 바로 기록합니다.
- 폰 앱과 Wearable Data Layer로 연결되며, 폰 앱과 같은 서명으로 설치해야 연결됩니다.

### 그 밖의 특징

- 이메일·비밀번호 로그인과 2단계 인증(TOTP, 인증 앱 6자리 코드) 확인 (Supabase Auth)
- 첫 실행 시 시작 안내: 알림 접근, 알림 권한, 배터리 절전 해제, 한 달 시작일(월급일 기준), 월 예산
- 지문·얼굴·PIN·패턴 앱 잠금 (즉시 / 1분 / 5분 후), 잠금 시 최근 앱 화면 가림·스크린샷 차단
- 이체 표시: 계좌 간 이동은 지출·수입 통계에서 제외
- 반복·할부·대출 예정 일정을 기기 캘린더 앱에 추가
- 백업 파일 저장(모든 데이터를 JSON 파일로 저장, 복원은 웹 설정에서)
- 강제 종료 오류를 기기에 남겼다가 다음 실행 때 서버(`error_log`)로 전송
- 수집 기록의 카드번호·계좌번호·이름·잔액 자동 마스킹, 폰 안에만 7일 보관
- 알림 접근이 꺼지면 경고 알림, 배터리 최적화·알림 권한 상태 점검
- 오프라인 우선 동기화: 아직 올리지 못한 폰의 수정은 서버 데이터로 덮어쓰지 않음, 웹에서 바꾼 내용은 앱을 열 때 자동으로 가져옴
- 태블릿·폴더블에서는 내비게이션 레일과 2열 홈 레이아웃
- 큰 글꼴·TalkBack 대응 (금액·달력 날짜를 읽기 쉬운 문장으로 제공)
- 릴리스 빌드: `keystore.properties`가 있으면 서명, R8 최적화와 직렬화 유지 규칙(`keepRules/chagok.keep`)

## 기술 스택

| 구분 | 사용 기술 |
| --- | --- |
| 언어 | Kotlin 2.2.10 |
| UI | Jetpack Compose (BOM 2026.02.01), Material 3 |
| 로컬 DB | Room 2.8.4 (KSP) |
| 백그라운드 작업 | WorkManager 2.10.0 |
| 백엔드 / 인증 | Supabase (supabase-kt 3.2.6: Postgrest, Auth), Ktor OkHttp 3.3.1 |
| 직렬화 | kotlinx.serialization 1.9.0 |
| 보안 | AndroidX Biometric 1.1.0 |
| 시계 | Wear Compose 1.5.0, Play Services Wearable |
| 빌드 | Android Gradle Plugin 9.5.3, Gradle 9.6.0 |
| SDK | 폰: minSdk 26, targetSdk 37, compileSdk 37 · 시계: minSdk 30, targetSdk 37 |

## 프로젝트 구조

```
chagok-app/
├── app/src/main/
│   ├── java/com/project/autoledger/
│   │   ├── MainActivity.kt             # 진입점: 로그인·2단계 인증·잠금·시작 안내 분기, 하단 탭(태블릿은 레일)
│   │   ├── ChagokApp.kt                # Application (오류 기록, 기간·테마·금액 가리기·홈 설정 초기화)
│   │   ├── PayNotificationListener.kt  # 결제 알림 수신, 대상 앱 판별
│   │   ├── Sms.kt                      # 카드 승인 문자 수집
│   │   ├── ShareActivity.kt            # 공유로 받은 결제 문구 저장
│   │   ├── Ingest.kt                   # 알림 처리 결과 저장, 중복 방지, 수집 기록
│   │   ├── Parser.kt                   # 알림 문구에서 금액·가맹점·유형 추출
│   │   ├── Mask.kt                     # 수집 기록 개인정보 마스킹
│   │   ├── Db.kt                       # Room DB (엔티티, DAO, 마이그레이션)
│   │   ├── Supa.kt                     # Supabase 클라이언트
│   │   ├── Sync.kt                     # 동기화 엔진 (올리기·받아오기)
│   │   ├── SyncWorker.kt               # 동기화 작업 예약
│   │   ├── Alerts.kt                   # 예산·오늘의 한도·이상 지출·큰 입금·분류 알림, 주간 리포트
│   │   ├── Health.kt                   # 수집 상태 점검과 경고
│   │   ├── AppLock.kt                  # 생체 인증 앱 잠금
│   │   ├── AppPrefs.kt                 # 홈 화면 카드 순서·표시 설정
│   │   ├── Period.kt                   # 월 시작일 기준 기간 계산
│   │   ├── HomeScreen.kt               # 홈 탭
│   │   ├── NoteCard.kt                 # 월간 회고 카드
│   │   ├── TxScreen.kt                 # 내역 탭, 필터·일괄 편집, 내역 추가·수정 시트
│   │   ├── Calendar.kt                 # 내역 달력
│   │   ├── SwipeRow.kt                 # 스와이프 삭제·분류
│   │   ├── Detail.kt                   # 가맹점·카테고리 상세
│   │   ├── StatsScreen.kt              # 통계 탭
│   │   ├── PlanScreen.kt               # 계획 탭 (예산)
│   │   ├── GoalsScreen.kt              # 저축 목표
│   │   ├── RecurringScreen.kt          # 반복 지출·수입
│   │   ├── SchedulePane.kt             # 이번 기간 예정표
│   │   ├── AssetsPane.kt               # 자산·순자산·비상금 지표
│   │   ├── CalendarAdd.kt              # 기기 캘린더에 일정 추가
│   │   ├── Favorites.kt                # 자주 쓰는 지출
│   │   ├── InboxScreen.kt              # 알림함
│   │   ├── SettingsScreen.kt           # 설정 탭
│   │   ├── CaptureScreen.kt            # 수집 점검 (수집 기록, 후보 앱)
│   │   ├── OnboardingScreen.kt         # 시작 안내
│   │   ├── LoginScreen.kt              # 로그인 화면
│   │   ├── MfaScreen.kt                # 2단계 인증 코드 입력
│   │   ├── QuickAdd.kt                 # 빠른 입력 화면, 빠른 설정 타일
│   │   ├── Widget.kt                   # 지출·오늘·예산·달력 위젯
│   │   ├── FavWidget.kt                # 즐겨찾기 위젯
│   │   ├── WearSync.kt                 # 시계 연동 (폰 쪽)
│   │   ├── Backup.kt                   # 백업 파일 저장
│   │   ├── ErrorLog.kt                 # 강제 종료 오류 기록·전송
│   │   ├── A11y.kt                     # 접근성 설정
│   │   ├── Theme.kt                    # 앱 테마, 금액 가리기, 공통 UI 컴포넌트
│   │   └── Util.kt                     # 금액·날짜 표시, 월 계산, 카테고리 이모지
│   ├── keepRules/chagok.keep           # R8 유지 규칙
│   ├── res/                            # 위젯 레이아웃, 바로가기, 타일 아이콘, 문자열
│   └── AndroidManifest.xml
├── app/src/test/                       # Parser 단위 테스트
└── wear/                               # Wear OS 시계 앱
```

## 시작하기

### 1. 설치

```bash
git clone https://github.com/MyLittleRengar/chagok-app.git
```

Android Studio에서 `chagok-app` 폴더를 엽니다.

### 2. 환경 변수

프로젝트 루트에 `local.properties` 파일을 만들고 Supabase 정보를 입력합니다. 이 파일은 `.gitignore`에 포함되어 저장소에 올라가지 않습니다.

```properties
SUPABASE_URL=https://your-project.supabase.co
SUPABASE_ANON_KEY=your-anon-key
```

릴리스 서명이 필요하면 프로젝트 루트에 `keystore.properties`(`storeFile`, `storePassword`, `keyAlias`, `keyPassword`)를 만듭니다. 이 파일이 없으면 서명 없이 빌드됩니다.

### 3. 실행

```bash
./gradlew assembleDebug   # 디버그 APK 빌드 (폰·시계)
./gradlew :app:assembleRelease   # 폰 릴리스 빌드
./gradlew test            # 단위 테스트 (Parser)
```

또는 Android Studio에서 `app`을 실행합니다.

### 4. 첫 실행 후 설정

1. 이메일 계정으로 로그인합니다. 2단계 인증을 켠 계정은 인증 앱의 6자리 코드를 입력합니다.
2. 시작 안내에 따라 **알림 접근**, **알림 권한**, **배터리 절전 제한 없음**, 한 달 시작일, 월 예산을 설정합니다. 건너뛴 항목은 설정 → 수집 상태에서 다시 할 수 있습니다.
3. 설정 → 수집 점검의 테스트 버튼으로 결제 알림 인식과 마스킹을 확인합니다.
4. (선택) 문자 수집, 위젯, 빠른 설정 타일, 시계 연동을 설정합니다.

## 데이터베이스

### Supabase

앱이 사용하는 Supabase 테이블과 함수는 다음과 같습니다.

| 테이블 | 용도 | 주요 컬럼 |
| --- | --- | --- |
| `transactions` | 거래 내역 | `id`, `amount`, `type`(expense / income / transfer), `merchant`, `category_id`, `card_name`, `occurred_at`, `memo`, `tags`, `source`, `dedupe_hash`, `updated_at`, `deleted_at` (`user_id + dedupe_hash` 고유) |
| `categories` | 카테고리 | `id`, `name`, `color` |
| `category_rules` | 자동 분류 규칙 | `user_id`, `keyword`, `category_id` (`user_id + keyword` 고유) |
| `budgets` | 예산 | `key`(`total` 또는 카테고리 ID), `amount` |
| `goals` | 저축 목표 | `id`, `name`, `target_amount`, `saved_amount`, `deadline`, `emoji` |
| `recurring` | 반복 지출·수입 | `id`, `name`, `amount`, `type`, `category_id`, `day_of_month`, `start_month`, `active` |
| `installments` | 할부·대출 | `id`, `name`, `kind`, `monthly_amount`, `total_months`, `paid_count`, `day_of_month`, `start_month` |
| `accounts` | 자산·부채 계정 | `id`, `name`, `kind`, `balance`, `emoji` |
| `favorites` | 자주 쓰는 지출 | `id`, `merchant`, `amount`, `type`, `category_id` |
| `period_notes` | 월간 회고 | `period`, `body` |
| `user_settings` | 사용자 설정 | `month_start_day` (`user_id` 고유) |
| `error_log` | 앱 오류 기록 | `source`, `message`, `detail` |

| RPC 함수 | 용도 |
| --- | --- |
| `run_recurring` | 오늘까지 등록됐어야 할 반복 항목을 내역으로 등록 |
| `set_balance` | 계정 잔액 갱신 (`p_account`, `p_balance`, `p_date`) |

> 스키마 SQL은 저장소에 포함되어 있지 않습니다. 위 표는 코드에서 사용하는 컬럼과 함수 기준입니다.

### 로컬 (Room, `ledger.db`, 버전 6)

| 테이블 | 용도 |
| --- | --- |
| `tx` | 거래 내역과 동기화 상태 |
| `cat` / `budget` | 서버에서 받아온 카테고리·예산 |
| `fav` | 즐겨찾기 (위젯·시계에서 바로 기록) |
| `inbox` | 알림함 |
| `capture` | 마스킹된 수집 기록 (7일 보관, 서버 미전송) |
| `candidate` | 후보 앱 패키지명과 감지 횟수 |

## 권한

| 권한 | 용도 |
| --- | --- |
| `INTERNET` | Supabase 로그인과 동기화 |
| `POST_NOTIFICATIONS` | 예산·오늘의 한도·이상 지출·큰 입금·분류·주간 리포트·수집 경고 알림 |
| `RECEIVE_SMS` | 카드 승인 문자 수집 (설정에서 켰을 때만 요청) |
| 알림 접근 | 결제 알림 읽기 |
| 빠른 설정 타일 | 빠른 입력 타일 |

## 카테고리 이모지

🍚 식비 · ☕ 카페 · 🏪 편의점 · 🚇 교통 · 🛍️ 쇼핑 · 🏠 생활 · 💊 의료 · 🎬 문화/여가 · 📺 구독 · ✨ 기타
