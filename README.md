# 노티 수집 (Noti Collector)

안드로이드 기기에서 수신되는 알림을 로컬 데이터베이스에 자동으로 저장하고, 앱별·날짜별·키워드별로 조회 및 관리할 수 있는 Android 앱입니다.

---

## 주요 기능

- **실시간 알림 수집**: `NotificationListenerService`를 통해 수신되는 알림의 앱 이름, 제목, 본문, 수신 시각을 자동 저장합니다.
  - 진행 중인 알림(`FLAG_ONGOING_EVENT`) 및 그룹 요약 알림(`FLAG_GROUP_SUMMARY`) 제외
  - 같은 앱의 60초 이내 동일 내용 중복 알림 방지 및 이미지 보충 저장 지원
- **알림 이미지 저장 및 갤러리 다운로드**:
  - 본문 첨부 이미지(`EXTRA_PICTURE`, `EXTRA_PICTURE_ICON`, `MessagingStyle` 이미지)를 최대 1920px WebP로, 우측 썸네일(`Large Icon`)을 최대 192px WebP로 압축해 별도 테이블에 저장합니다.
  - 알림 카드의 이미지를 **길게 눌러** 기기 갤러리(`Pictures/NotiCollector`)에 PNG로 저장할 수 있습니다.
- **조회 · 검색 · 탐색**:
  - **모두 / 앱별** 보기 모드 전환 및 화면별 독립 스크롤 위치 유지
  - 알림 제목·본문 실시간 키워드 검색 (250ms 디바운스)
  - 날짜 구분선(`오늘` / `어제` / 날짜) 타임라인 및 상단 날짜 탭으로 **캘린더 날짜 이동**
  - 알림 카드 탭 시 캐시된 `PendingIntent`로 원본 알림 화면 실행 (만료 시 해당 앱 실행 폴백)
  - 50건 단위 무한 스크롤 페이징 및 **맨 위로 이동(↑)** 버튼
- **알림 기록 삭제 및 실행 취소(Undo)**:
  - 개별 알림 카드 **오른쪽 스와이프** 삭제, **앱별** 삭제, **전체 삭제** 지원
  - 삭제 시 하단 **Snackbar**로 안내하며 오른쪽 끝 **삭제 취소** 버튼으로 즉시 복구할 수 있습니다.
- **옵션(설정) 화면 (One UI 스타일)**:
  - **알림 저장 앱 관리**: 앱 검색 및 앱별 알림 수집 ON/OFF 개별 설정
  - **알림 보관 기간**: `제한 없음(기본)`, `30일`, `60일`, `1년`, `3년` 설정 시 만료된 알림 자동 삭제
  - **화면 테마**: `시스템 설정(기본)`, `라이트 모드`, `다크 모드` 전환 (상태바·내비게이션 바 아이콘 색상 연동)
- **로컬 보안 저장**: 데이터베이스(`notifications.db`, Room v9)를 클라우드 백업 제외 경로(`noBackupFilesDir`)에 저장해 기기 외부로 전송되지 않습니다.

---

## 기술 스택

- **Language**: Kotlin (JVM Target 11)
- **UI**: Jetpack Compose, Material 3 (Edge-to-Edge, Dynamic Color)
- **Architecture**: MVVM + Intent 기반 단방향 데이터 흐름 (UDF)
- **DI**: Hilt
- **Database**: Room (SQLite, Schema v9)
- **Async**: Kotlin Coroutines & Flow

---

## 개발 환경 및 요구 사항

- **minSdk**: 24 (Android 7.0)
- **compileSdk / targetSdk**: 37
- Android Studio에서 프로젝트를 연 뒤 Gradle Sync 및 빌드를 진행하세요.

---

## 프로젝트 구조

```text
├── app/src/
│   ├── main/java/com/example/noticollector/
│   │   ├── MainActivity.kt                  # 단일 Activity, 권한 안내, 메인 목록·검색·캘린더 이동·Snackbar 삭제 취소 UI
│   │   ├── NotiCollectorApplication.kt      # Hilt Application 진입점
│   │   ├── NotificationCollectorService.kt  # NotificationListenerService 기반 실시간 알림 수집 서비스
│   │   ├── NotificationDatabase.kt          # Room DB 설정(noBackupFilesDir) 및 v1→v9 마이그레이션
│   │   ├── NotificationHistory.kt           # Room Entity 3종(알림, 수집 규칙, 이미지) 및 DAO
│   │   ├── NotificationHistoryViewModel.kt  # 상태 관리, 페이징, 검색 디바운스, 보류 삭제, 이미지·아이콘 캐싱
│   │   ├── NotificationLaunchStore.kt       # 알림 원본 클릭 PendingIntent 메모리 LRU 캐시
│   │   ├── NotificationOptionsScreen.kt     # One UI 스타일 옵션 메인, 보관 기간, 화면 테마 선택 화면
│   │   ├── NotificationPictures.kt          # 알림 이미지·Large Icon 추출, WebP 압축 및 갤러리 저장 유틸리티
│   │   ├── NotificationRetentionStore.kt    # 알림 보관 기간 SharedPreferences 저장소
│   │   ├── NotificationSettingsScreen.kt    # 앱별 알림 수집 ON/OFF 및 앱 검색 화면
│   │   ├── NotificationThemeStore.kt        # 화면 테마(시스템/라이트/다크) SharedPreferences 저장소
│   │   └── ui/theme/                        # Material 3 테마, LocalIsDarkTheme, 색상, 타이포그래피
│   └── androidTest/java/com/example/noticollector/
│       ├── NotificationHistoryTest.kt       # Room 인메모리 DB 기반 DAO 계측 테스트
│       └── NotificationPermissionUiTest.kt  # 권한 안내 화면 및 미허용 다이얼로그 Compose UI 테스트
└── docs/
    ├── app_flow_diagram.svg                 # 앱 진행 및 데이터 흐름 다이어그램
    ├── code_guide.md                        # 기능별 코드 가이드 레퍼런스
    ├── db_schema.jpg                        # Room DB ERD 스키마 이미지
    ├── screen_flow_diagram.svg              # 화면 전환 플로우 다이어그램
    ├── test_cases.md                        # 상세 테스트 케이스 명세서 (Markdown)
    └── test_cases.xlsx                      # 상세 테스트 케이스 명세서 (Excel)
```

---

## 화면 전환 플로우

![화면 전환 플로우](docs/screen_flow_diagram.svg)

---

## 앱 진행 및 데이터 흐름도

![앱 진행 및 데이터 흐름도](docs/app_flow_diagram.svg)

---

## 데이터베이스 구조 (Room v9)

* `notifications` (`SavedNotification`): 수집된 알림 기록 (유니크·시간순·앱별 복합 인덱스)
* `notification_apps` (`NotificationCollectionRule`): 앱별 수집 ON/OFF 및 `enabled_since` 기준 시각
* `notification_pictures` (`SavedNotificationPicture`): 첨부 이미지(`picture`) 및 우측 썸네일(`large_icon`) WebP BLOB (`ON DELETE CASCADE`)

![데이터베이스 구조](docs/db_schema.jpg)

---

## 사용 방법

1. 앱을 처음 실행하면 표시되는 **권한 안내** 화면에서 **확인**을 눌러 시스템 설정에서 **노티 수집**의 알림 접근 권한을 허용합니다.
2. 이후 수신되는 알림과 첨부 이미지가 자동으로 기기 내부에 저장됩니다.
3. 검색창 오른쪽 메뉴 아이콘(⋮)에서 **알림 저장 앱 관리**, **알림 보관 기간**, **화면 테마**를 설정할 수 있습니다.
4. 목록 상단의 날짜를 탭해 캘린더로 특정 날짜의 알림으로 바로 이동하거나, 알림 이미지를 길게 눌러 갤러리에 저장할 수 있습니다.
5. 알림을 삭제한 직후에는 하단 Snackbar의 **삭제 취소** 버튼으로 바로 복구할 수 있습니다.
