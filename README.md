# 노티 수집 (Noti Collector)

안드로이드 기기에서 수신되는 알림을 로컬 데이터베이스에 자동으로 저장하고, 앱별·키워드별로 조회 및 관리할 수 있는 Android 앱입니다.

---

## 주요 기능

- **실시간 알림 수집**: `NotificationListenerService`를 통해 수신되는 알림의 앱 이름, 제목, 본문, 수신 시각을 자동 저장합니다. (진행 중인 알림 및 그룹 요약 알림 제외)
- **알림 첨부 이미지 저장**: 알림에 포함된 이미지(`EXTRA_PICTURE`, `EXTRA_PICTURE_ICON`, `MessagingStyle` 이미지)를 최대 768px WebP로 압축해 함께 저장합니다.
- **조회 및 검색**:
  - **모두 / 앱별** 보기 모드 전환
  - 알림 제목·본문 실시간 키워드 검색
  - 50건 단위 무한 스크롤 페이징
- **앱별 수집 설정**: 설정 화면에서 특정 앱의 알림 수집 여부를 개별적으로 켜고 끌 수 있습니다.
- **알림 기록 삭제**:
  - 개별 알림 카드 **오른쪽 스와이프** 삭제
  - **앱별** 상세 화면 상단 **삭제** 버튼으로 해당 앱 기록 삭제
  - 상단 **전체 삭제** 버튼으로 저장된 모든 알림 기록 삭제
- **로컬 보안 저장**: 데이터베이스(`notifications.db`)를 클라우드 백업 제외 경로(`noBackupFilesDir`)에 저장합니다.

---

## 기술 스택

- **Language**: Kotlin (JVM Target 11)
- **UI**: Jetpack Compose, Material 3 (Edge-to-Edge)
- **Architecture**: MVVM + Intent 기반 단방향 상태 관리
- **DI**: Hilt
- **Database**: Room (SQLite)
- **Async**: Kotlin Coroutines & Flow

---

## 개발 환경 및 요구 사항

- **minSdk**: 24 (Android 7.0)
- **compileSdk / targetSdk**: 37
- Android Studio에서 프로젝트를 연 뒤 Gradle Sync 및 빌드를 진행하세요.

---

## 프로젝트 구조

```text
├── app/src/main/java/com/example/noticollector/
│   ├── MainActivity.kt                  # 메인 UI (알림 목록, 검색, 스와이프 삭제, 다이얼로그)
│   ├── NotiCollectorApplication.kt      # Hilt Application 진입점
│   ├── NotificationCollectorService.kt  # NotificationListenerService 기반 알림 수집 서비스
│   ├── NotificationDatabase.kt          # Room DB 설정 및 스키마 마이그레이션
│   ├── NotificationHistory.kt           # Room Entity 및 DAO (알림, 앱 설정, 이미지)
│   ├── NotificationHistoryViewModel.kt  # 상태 관리 및 비즈니스 로직
│   ├── NotificationPictures.kt          # 알림 이미지 추출 및 WebP 압축 유틸리티
│   ├── NotificationSettingsScreen.kt    # 앱별 수집 ON/OFF 설정 화면
│   └── ui/theme/                        # Material 3 테마, 색상, 타이포그래피
└── docs/
    ├── app_flow_diagram.svg             # 앱 진행 및 데이터 흐름 다이어그램
    └── db_schema.jpg                    # Room DB (v6) ERD 스키마 이미지
```

---

## 앱 진행 및 데이터 흐름도

![앱 진행 및 데이터 흐름도](docs/app_flow_diagram.svg)

---

## 데이터베이스 구조 (Room v6)

![데이터베이스 구조](docs/db_schema.jpg)

---

## 사용 방법

1. 앱을 실행한 뒤 상단 안내 카드의 **알림 접근 설정 열기**를 눌러 **노티 수집**의 알림 접근 권한을 허용합니다.
2. 이후 수신되는 알림이 자동으로 기기에 저장됩니다.
3. 검색창 오른쪽 메뉴 아이콘(⋮)에서 앱별 알림 수집 여부를 설정할 수 있습니다.
