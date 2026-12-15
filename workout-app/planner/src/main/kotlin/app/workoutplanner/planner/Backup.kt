package app.workoutplanner.planner

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer

/**
 * 기록 내보내기 파일 (폰을 바꾸거나 앱을 다시 깔 때). 저장소의 글자 그대로 담아서 예전 모양도 읽을 때 새 모양으로 바뀜.
 * 안 담는 것: 위치·날씨(다시 받음), 걸어 둔 알림 번호, 고르는 중인 계획.
 */
@Serializable
data class Backup(
    val app: String = APP,
    val version: Int = VERSION,
    val exportedAt: String,
    val rules: String,
    val plan: String? = null,
    val history: String? = null,
    val checked: Set<String> = emptySet(),
    val upgrades: Set<String> = emptySet(),
    val adviceSeen: Set<String> = emptySet(),
) {
    fun toJson(): String = PlanJson.json.encodeToString(serializer(), this)

    companion object {
        const val APP = "workout-planner"
        const val VERSION = 1

        /** 이 앱의 온전한 파일만 돌려줌. 하나라도 못 읽으면 null → 지금 기록을 안 건드림 */
        fun read(text: String): Backup? = runCatching {
            val b = PlanJson.json.decodeFromString(serializer(), text.removePrefix("﻿"))
            require(b.app == APP && b.version in 1..VERSION)
            PlanJson.rules(b.rules)
            b.plan?.let { PlanJson.plan(it) }
            b.history?.let { PlanJson.json.decodeFromString(ListSerializer(PlannedSession.serializer()), it) }
            b
        }.getOrNull()
    }
}
