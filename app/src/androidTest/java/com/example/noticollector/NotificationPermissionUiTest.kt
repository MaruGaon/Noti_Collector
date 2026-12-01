package com.example.noticollector

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.noticollector.ui.theme.NotiCollectorTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 권한 안내 화면([NotificationPermissionScreen]) 및 미허용 복귀 안내 다이얼로그([AccessRequiredDialog])의
 * UI 표시와 버튼 동작을 검증하는 Compose UI 테스트.
 */
@RunWith(AndroidJUnit4::class)
class NotificationPermissionUiTest {
    @get:Rule
    val composeRule = createComposeRule()

    /** TC-01: 전체 화면 권한 안내에 권한 설명과 로컬 저장 안내가 표시되고 확인 클릭 시 콜백이 호출된다. */
    @Test
    fun tc01_permissionScreen_displaysGuideAndTriggersConfirm() {
        var confirmed = false
        composeRule.setContent {
            NotiCollectorTheme {
                NotificationPermissionScreen(onConfirm = { confirmed = true })
            }
        }

        composeRule.onNodeWithText("노티 수집 권한 안내").assertIsDisplayed()
        composeRule.onNodeWithText("필수 접근 권한").assertIsDisplayed()
        composeRule.onNodeWithText("• 알림 접근").assertIsDisplayed()
        composeRule.onNodeWithText(
            "기기에서 수신되는 알림의 제목, 본문, 첨부 이미지를 이 휴대폰에 저장하기 위해 반드시 필요합니다."
        ).assertIsDisplayed()
        composeRule.onNodeWithText(
            "수집된 모든 알림은 이 기기 내부에만 저장되며 외부로 전송되지 않습니다."
        ).assertIsDisplayed()

        composeRule.onNodeWithText("확인").assertIsDisplayed().performClick()
        assertTrue(confirmed)
    }

    /** TC-06, TC-07: 권한 미허용 복귀 시 서비스 이용 알림 다이얼로그가 표시되고 확인 클릭 시 종료 콜백이 호출된다. */
    @Test
    fun tc06_tc07_accessRequiredDialog_displaysMessageAndTriggersDismiss() {
        var dismissed = false
        composeRule.setContent {
            NotiCollectorTheme {
                AccessRequiredDialog(onDismiss = { dismissed = true })
            }
        }

        composeRule.onNodeWithText("서비스 이용 알림").assertIsDisplayed()
        composeRule.onNodeWithText(
            "필수 권한을 허용해야 서비스 정상 이용이 가능합니다.\n알림 접근 설정에서 반드시 허용해 주세요."
        ).assertIsDisplayed()

        composeRule.onNodeWithText("확인").assertIsDisplayed().performClick()
        assertTrue(dismissed)
    }
}
