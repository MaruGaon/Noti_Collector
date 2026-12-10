package com.example.noticollector

import android.content.Context
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

private const val PREFS_NAME = "noti_collector_prefs"
private const val KEY_RETENTION_PERIOD = "retention_period"

/**
 * 수집된 알림 기록을 로컬 DB에 보관할 최대 기간 옵션.
 *
 * @property days 보관 일수 (`null`이면 기한 제한 없이 계속 보관)
 */
enum class NotificationRetentionPeriod(val days: Int?) {
    /** 제한 없음 (기본 설정) */
    UNLIMITED(null),
    /** 30일 */
    DAYS_30(30),
    /** 60일 */
    DAYS_60(60),
    /** 1년 (365일) */
    YEAR_1(365),
    /** 3년 (1095일) */
    YEAR_3(1095);

    /**
     * [nowMillis] 기준으로 삭제 대상이 되는 경계 시각(Epoch ms)을 반환한다.
     * [UNLIMITED]이면 `null`을 반환한다.
     *
     * @param nowMillis 만료 기준 시각 계산의 기준이 되는 현재 시각(Epoch ms, 기본값 현재 시스템 시각)
     */
    fun cutoffMillis(nowMillis: Long = System.currentTimeMillis()): Long? =
        days?.let { nowMillis - TimeUnit.DAYS.toMillis(it.toLong()) }
}

/**
 * 사용자가 선택한 알림 보관 기간([NotificationRetentionPeriod])을
 * `SharedPreferences`에 영구 저장하고 [StateFlow]로 노출하는 싱글톤 저장소.
 */
@Singleton
class NotificationRetentionStore @Inject constructor(
    @param:ApplicationContext context: Context,
) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _period = MutableStateFlow(readSavedPeriod())

    /** 현재 적용 중인 알림 보관 기간 StateFlow */
    val period: StateFlow<NotificationRetentionPeriod> = _period.asStateFlow()

    /** 현재 저장된 보관 기간 값을 즉시 반환한다. */
    fun current(): NotificationRetentionPeriod = _period.value

    /**
     * 새 보관 기간을 저장하고 구독 중인 UI에 즉시 반영한다.
     *
     * @param period `SharedPreferences`에 저장하고 적용할 새 알림 보관 기간([NotificationRetentionPeriod])
     */
    fun set(period: NotificationRetentionPeriod) {
        if (_period.value == period) return
        prefs.edit { putString(KEY_RETENTION_PERIOD, period.name) }
        _period.value = period
    }

    private fun readSavedPeriod(): NotificationRetentionPeriod {
        val raw = prefs.getString(KEY_RETENTION_PERIOD, null) ?: return NotificationRetentionPeriod.UNLIMITED
        return NotificationRetentionPeriod.entries.firstOrNull { it.name == raw }
            ?: NotificationRetentionPeriod.UNLIMITED
    }
}
