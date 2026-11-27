# 차곡 (chagok-app)

카드·은행·페이 앱의 결제 알림을 읽어 지출과 수입을 자동으로 기록하는 안드로이드 가계부 앱입니다.
기록은 폰 안의 Room DB에 먼저 저장하고, 인터넷이 연결되면 Supabase로 동기화합니다. 같은 Supabase 프로젝트를 쓰는 차곡 웹앱과 데이터를 함께 사용합니다.

## 주요 기능

### 결제 알림 자동 기록
- `NotificationListenerService`(`PayNotificationListener`)로 결제 알림을 받습니다.
- 대상 앱: KB Pay, 신한카드·신한 SOL, 카카오뱅크, 토스, 카카오페이, 네이버페이, 농협, iM뱅크입니다. 패키지명 접두어로 판별합니다.
- 목록에 없는 앱이라도 결제 알림처럼 보이면 '후보 앱'으로 표시합니다. 이때 패키지명과 횟수만 저장합니다. 사용자가 추가하면 그 앱도 수집합니다.
- `Parser`가 알림 문구에서 금액, 가맹점, 지출·수입 구분을 뽑아냅니다.
  - 잔액·누적·한도 앞의 금액은 건너뜁니다.
  - 취소 알림은 제외합니다.
  - 가맹점을 찾지 못하면 '확인 필요'로 저장합니다.
- 금액, 가맹점, 분 단위 시각으로 만든 SHA-256 해시로 같은 결제가 두 번 저장되지 않게 막습니다.

### 수집 점검과 개인정보 보호
- 수집 기록 화면에서 각 알림의 처리 결과를 볼 수 있습니다. 결과는 저장됨, 가맹점 확인 필요, 중복, 취소(제외), 해석 실패 중 하나입니다.
- 기록에 남는 알림 문구는 `Mask`가 카드번호, 계좌번호, 이름, 잔액을 가린 뒤 저장합니다. 이 기록은 폰 안에만 있고 서버에 올라가지 않으며, 7일 뒤 자동으로 삭제됩니다.
- 알림 접근이 꺼지면 경고 알림을 보냅니다(최대 12시간에 한 번, 6시간마다 점검).
- 설정에서 알림 접근, 배터리 최적화 예외, 알림 권한 상태를 확인할 수 있습니다.

### 내역 관리
- 홈 화면: 월 총 지출과 수입, 월 예산 대비 사용량, 카테고리별 지출, 최근 내역, 미분류 지출 건수 안내
- 내역 화면: 월 이동, 전체·지출·수입 필터, 가맹점·메모·#태그 검색
- 직접 추가, 수정, 삭제 가능(삭제는 실행 취소 가능)
- 카테고리, 메모, 태그 입력

### 빠른 입력
- 빠른 설정 타일(`QuickAddTileService`)과 홈 화면 위젯(`SpendWidget`)에서 현금 지출을 바로 기록합니다.
- 위젯에는 이번 달 지출과 예산 사용률이 표시됩니다. 앱 잠금이 켜져 있으면 금액을 가립니다.

### 알림
| 종류 | 내용 |
| --- | --- |
| 예산 알림 | 전체·카테고리 예산의 80%, 100% 도달 시 |
| 이상 지출 알림 | 평소보다 큰 결제, 10분 안에 같은 가맹점·같은 금액으로 들어온 결제 |
| 결제 분류 알림 | 미분류 새 결제를 알림 버튼으로 바로 분류하고, 가맹점별 분류 규칙을 서버에 저장 |
| 주간 리포트 | 매주 월요일 오전 9시, 지난주 지출과 전주 대비 증감, 가장 많이 쓴 카테고리 |

### 앱 잠금
- 생체 인증, 기기 PIN·패턴으로 앱을 잠급니다.
- 앱을 벗어난 뒤 다시 잠그는 시간을 즉시, 1분 후, 5분 후 중에서 고를 수 있습니다.
- 잠금이 켜져 있으면 `FLAG_SECURE`가 적용되어, 최근 앱 화면에서 내용이 가려지고 스크린샷이 막힙니다.

### 동기화
- 로그인은 Supabase Auth 이메일·비밀번호 방식입니다.
- `SyncWorker`(WorkManager)가 네트워크가 연결된 상태에서 동기화합니다.
  - 폰에서 바뀐 내역을 올립니다.
  - 서버에서 바뀐 내역, 카테고리, 예산을 받아옵니다.
- 앱을 열 때마다 동기화하고, 실패하면 최대 5회 재시도합니다.
- 아직 올리지 못한 폰의 수정은 서버 데이터로 덮어쓰지 않습니다.
- 다른 계정으로 로그인하면 이전 계정의 폰 내 데이터를 지웁니다.

## 기술 스택

| 항목 | 내용 |
| --- | --- |
| 언어 | Kotlin 2.2.10 |
| UI | Jetpack Compose (BOM 2026.02.01), Material 3 |
| 로컬 DB | Room 2.8.4 (KSP) |
| 백그라운드 작업 | WorkManager 2.10.0 |
| 서버 | Supabase (supabase-kt 3.2.6: Auth, Postgrest), Ktor OkHttp 3.3.1 |
| 직렬화 | kotlinx.serialization 1.9.0 |
| 보안 | AndroidX Biometric 1.1.0 |
| 빌드 | Android Gradle Plugin 9.5.3, Gradle 9.6.0 (Wrapper), Gradle 데몬 JVM 툴체인 25 |
| Java 호환성 | source/target Java 11 |
| SDK | minSdk 26, targetSdk 37, compileSdk 37 |

## 프로젝트 구조

`app/src/main/java/com/project/autoledger/`

| 파일 | 역할 |
| --- | --- |
| `MainActivity.kt` | 진입점, 로그인·잠금 분기, 하단 탭(홈·내역·설정) |
| `PayNotificationListener.kt` | 결제 알림 수신과 대상 앱 판별 |
| `Ingest.kt` | 알림 해석 결과 저장, 중복 방지, 수집 기록 작성 |
| `Parser.kt` | 알림 문구에서 금액·가맹점·유형 추출 |
| `Mask.kt` | 수집 기록의 개인정보 마스킹 |
| `Db.kt` | Room DB `ledger.db`(버전 3): 엔티티·DAO·마이그레이션(내역, 카테고리, 예산, 수집 기록, 후보 앱) |
| `Sync.kt` / `SyncWorker.kt` | Supabase 동기화 엔진과 작업 예약 |
| `Supa.kt` | Supabase 클라이언트 |
| `Alerts.kt` | 예산·이상 지출·결제 분류 알림, 주간 리포트, 알림 버튼 처리 |
| `Health.kt` | 알림 접근·배터리·권한 상태 점검과 경고 |
| `AppLock.kt` | 생체 인증 앱 잠금 |
| `QuickAdd.kt` | 빠른 입력 화면과 빠른 설정 타일 |
| `Widget.kt` | 홈 화면 지출 위젯 |
| `HomeScreen.kt` | 홈 화면, 월 통계 계산 |
| `TxScreen.kt` | 내역 목록·편집 화면, 저장·삭제 처리(`TxActions`) |
| `SettingsScreen.kt`, `CaptureScreen.kt`, `LoginScreen.kt` | 설정, 수집 점검, 로그인 화면 |
| `Theme.kt` | 앱 테마와 공통 UI 컴포넌트(카드, 버튼, 로고 등) |
| `Util.kt` | 금액·날짜 표시, 월 계산(`YM`), 카테고리 이모지 |
| `ui/theme/` | Android Studio 템플릿으로 생성된 테마 파일 |

## 빌드 방법

1. 저장소를 클론하고 Android Studio로 엽니다.
2. 프로젝트 루트에 `local.properties` 파일을 만들고 Supabase 정보를 넣습니다. 이 파일은 `.gitignore`에 포함되어 저장소에 올라가지 않습니다.

   ```properties
   SUPABASE_URL=https://<프로젝트-ID>.supabase.co
   SUPABASE_ANON_KEY=<anon 공개 키>
   ```

3. Gradle 동기화 후 `app`을 실행합니다.

### 테스트

`app/src/test/.../ParserTest.kt`에 알림 해석 단위 테스트가 있습니다. 여러 줄 승인 알림, 잔액 숫자 건너뛰기, 취소 알림 무시, 입금 인식을 검사합니다.

```bash
./gradlew test
```

### Supabase에 필요한 테이블

앱 코드가 사용하는 테이블과 컬럼은 다음과 같습니다.

| 테이블 | 앱에서 사용하는 컬럼 |
| --- | --- |
| `transactions` | `id`, `amount`, `type`, `merchant`, `category_id`, `card_name`, `occurred_at`, `memo`, `tags`, `source`, `dedupe_hash`, `updated_at`, `deleted_at` (`user_id, dedupe_hash` 유니크 필요) |
| `categories` | `id`, `name`, `color`, `created_at` |
| `budgets` | `key`, `amount` |
| `category_rules` | `keyword`, `category_id` (`user_id, keyword` 유니크 필요) |

## 처음 실행 후 설정

1. 이메일 계정으로 로그인합니다.
2. 설정 → 수집 상태에서 다음 항목을 켜 둡니다.
   - 알림 접근
   - 배터리 절전 '제한 없음'
   - 알림 권한
3. 설정 → 수집 점검의 테스트 버튼으로 결제 알림 인식과 마스킹이 잘 되는지 확인합니다.

## 권한

| 권한 | 용도 |
| --- | --- |
| `INTERNET` | Supabase 로그인과 동기화 |
| `POST_NOTIFICATIONS` | 예산·이상 지출·분류·주간 리포트·수집 경고 알림 |
| 알림 접근 (`BIND_NOTIFICATION_LISTENER_SERVICE`) | 결제 알림 읽기 |
| 빠른 설정 타일 (`BIND_QUICK_SETTINGS_TILE`) | 빠른 입력 타일 |
