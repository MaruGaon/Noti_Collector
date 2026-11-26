package com.example.noticollector

import android.app.Application
import dagger.hilt.android.HiltAndroidApp

/**
 * 앱 전역에서 Hilt 의존성 주입(DI) 컨테이너를 초기화하는 Application 클래스.
 * AndroidManifest.xml에 등록되어 앱 프로세스 시작 시 가장 먼저 생성된다.
 */
@HiltAndroidApp
class NotiCollectorApplication : Application()
