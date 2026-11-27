<div align="center">

<img src="app/src/main/ic_launcher-playstore.png" width="96" alt="차곡 로고" />

# 차곡

**차곡차곡 쌓이는 가계부**

카드·은행 결제 알림을 자동으로 기록하는 안드로이드 가계부 앱

![Kotlin](https://img.shields.io/badge/Kotlin-2.2-7F52FF?logo=kotlin&logoColor=white)
![Jetpack Compose](https://img.shields.io/badge/Jetpack_Compose-Material_3-4285F4?logo=jetpackcompose&logoColor=white)
![Android](https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white)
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
| 🏠 **홈** | 이번 달 총 지출과 수입, 월 예산 사용률, 카테고리별 지출(상위 6개), 최근 내역 5건, 미분류 지출 안내 |
| 🧾 **내역** | 날짜별(오늘 / 어제 / 날짜) 그룹 목록, 전체·지출·수입·미분류 필터, 가맹점·메모·#태그 검색, 내역 추가·수정·삭제(실행 취소) |
| ⚙️ **설정** | 계정, 앱 잠금, 동기화 상태, 알림 설정, 수집 상태 점검, 빠른 입력 타일·위젯 추가 |

### 결제 알림 자동 기록

- 대상 앱(KB Pay, 신한카드·신한 SOL, 카카오뱅크, 토스, 카카오페이, 네이버페이, 농협, iM뱅크)의 알림에서 **금액·가맹점·지출/수입을 자동으로 추출**합니다.
- 잔액·누적·한도 금액은 건너뛰고, 취소 알림은 제외하며, 가맹점을 찾지 못하면 `확인 필요`로 저장합니다.
- 금액·가맹점·시각(분 단위)으로 만든 해시로 **같은 결제가 두 번 저장되지 않도록** 막습니다.
- 목록에 없는 앱도 결제 알림처럼 보이면 **후보 앱**으로 표시되고, 추가하면 함께 수집합니다. 후보 앱은 패키지명과 횟수만 저장합니다.

### 알림

| 알림 | 내용 |
| --- | --- |
| 예산 알림 | 월 전체·카테고리 예산의 80%, 100%에 도달하면 알림 |
| 이상 지출 알림 | 평소보다 큰 결제, 10분 안에 같은 가맹점·같은 금액으로 기록된 결제 |
| 결제 분류 알림 | 미분류 새 결제를 알림의 카테고리 버튼으로 바로 분류하고, 가맹점을 자동 분류 규칙으로 저장 |
| 주간 리포트 | 매주 월요일 오전 9시, 지난주 지출과 전주 대비 증감, 가장 많이 쓴 카테고리 |

### 그 밖의 특징

- 이메일·비밀번호 로그인 (Supabase Auth)
- 빠른 설정 타일과 홈 화면 위젯으로 현금 지출 바로 입력
- 지문·얼굴·PIN·패턴 앱 잠금 (즉시 / 1분 / 5분 후), 잠금 시 스크린샷 차단과 위젯 금액 가림
- 수집 기록의 카드번호·계좌번호·이름·잔액 자동 마스킹, 폰 안에만 7일 보관
- 알림 접근이 꺼지면 경고 알림, 배터리 최적화·알림 권한 상태 점검
- 오프라인 우선 동기화: 아직 올리지 못한 폰의 수정은 서버 데이터로 덮어쓰지 않음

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
| 빌드 | Android Gradle Plugin 9.5.3, Gradle 9.6.0 |
| SDK | minSdk 26, targetSdk 37, compileSdk 37 |

## 프로젝트 구조

```
chagok-app/
├── app/src/main/
│   ├── java/com/project/autoledger/
│   │   ├── MainActivity.kt             # 진입점: 로그인·잠금 분기, 하단 탭
│   │   ├── PayNotificationListener.kt  # 결제 알림 수신, 대상 앱 판별
│   │   ├── Ingest.kt                   # 알림 처리 결과 저장, 중복 방지, 수집 기록
│   │   ├── Parser.kt                   # 알림 문구에서 금액·가맹점·유형 추출
│   │   ├── Mask.kt                     # 수집 기록 개인정보 마스킹
│   │   ├── Db.kt                       # Room DB (엔티티, DAO, 마이그레이션)
│   │   ├── Supa.kt                     # Supabase 클라이언트
│   │   ├── Sync.kt                     # 동기화 엔진 (올리기·받아오기)
│   │   ├── SyncWorker.kt               # 동기화 작업 예약
│   │   ├── Alerts.kt                   # 예산·이상 지출·분류 알림, 주간 리포트
│   │   ├── Health.kt                   # 수집 상태 점검과 경고
│   │   ├── AppLock.kt                  # 생체 인증 앱 잠금
│   │   ├── QuickAdd.kt                 # 빠른 입력 화면, 빠른 설정 타일
│   │   ├── Widget.kt                   # 홈 화면 지출 위젯
│   │   ├── HomeScreen.kt               # 홈 탭
│   │   ├── TxScreen.kt                 # 내역 탭, 내역 추가·수정 시트
│   │   ├── SettingsScreen.kt           # 설정 탭
│   │   ├── CaptureScreen.kt            # 수집 점검 (수집 기록, 후보 앱)
│   │   ├── LoginScreen.kt              # 로그인 화면
│   │   ├── Theme.kt                    # 앱 테마, 공통 UI 컴포넌트
│   │   └── Util.kt                     # 금액·날짜 표시, 월 계산, 카테고리 이모지
│   ├── res/                            # 위젯 레이아웃, 타일 아이콘, 문자열
│   └── AndroidManifest.xml
└── app/src/test/                       # Parser 단위 테스트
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

### 3. 실행

```bash
./gradlew assembleDebug   # 디버그 APK 빌드
./gradlew test            # 단위 테스트 (Parser)
```

또는 Android Studio에서 `app`을 실행합니다.

### 4. 첫 실행 후 설정

1. 이메일 계정으로 로그인합니다.
2. 설정 → 수집 상태에서 **알림 접근**, **배터리 절전 제한 없음**, **알림 권한**을 켭니다.
3. 설정 → 수집 점검의 테스트 버튼으로 결제 알림 인식과 마스킹을 확인합니다.

## 데이터베이스

### Supabase

앱이 사용하는 Supabase 테이블은 다음과 같습니다.

| 테이블 | 용도 | 주요 컬럼 |
| --- | --- | --- |
| `transactions` | 거래 내역 | `id`, `amount`, `type`(expense / income), `merchant`, `category_id`, `card_name`, `occurred_at`, `memo`, `tags`, `source`, `dedupe_hash`, `updated_at`, `deleted_at` (`user_id + dedupe_hash` 고유) |
| `categories` | 카테고리 | `id`, `name`, `color` |
| `category_rules` | 자동 분류 규칙 | `user_id`, `keyword`, `category_id` (`user_id + keyword` 고유) |
| `budgets` | 예산 | `key`(`total` 또는 카테고리 ID), `amount` |

> 스키마 SQL은 저장소에 포함되어 있지 않습니다. 위 표는 코드에서 사용하는 컬럼 기준입니다.

### 로컬 (Room, `ledger.db`)

| 테이블 | 용도 |
| --- | --- |
| `tx` | 거래 내역과 동기화 상태 |
| `cat` / `budget` | 서버에서 받아온 카테고리·예산 |
| `capture` | 마스킹된 수집 기록 (7일 보관, 서버 미전송) |
| `candidate` | 후보 앱 패키지명과 감지 횟수 |

## 권한

| 권한 | 용도 |
| --- | --- |
| `INTERNET` | Supabase 로그인과 동기화 |
| `POST_NOTIFICATIONS` | 예산·이상 지출·분류·주간 리포트·수집 경고 알림 |
| 알림 접근 | 결제 알림 읽기 |
| 빠른 설정 타일 | 빠른 입력 타일 |

## 카테고리 이모지

🍚 식비 · ☕ 카페 · 🏪 편의점 · 🚇 교통 · 🛍️ 쇼핑 · 🏠 생활 · 💊 의료 · 🎬 문화/여가 · 📺 구독 · ✨ 기타
