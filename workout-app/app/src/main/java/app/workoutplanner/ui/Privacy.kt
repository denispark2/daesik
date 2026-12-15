package app.workoutplanner.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.workoutplanner.planner.tr

/**
 * 개인정보처리방침. 웹에 올릴 글(privacy/index.html)과 같은 내용 → 하나를 고치면 둘 다 고칠 것.
 * 앱이 실제로 하는 것만 적음: 읽는 기록·보내는 곳이 바뀌면 여기도 바꾸기.
 */
private val PARTS: List<Pair<String, String>> get() = listOf(
    tr("건강 기록", "Health data") to tr(
        "허용하면 Health Connect에서 운동 기록(종류, 제목, 메모, 세부 동작, 시작·끝 시각)과 잠 기록(잔 시간)을 읽기만 해요.\n" +
            "• 운동: 계획한 운동을 했는지 확인하고, 남은 계획을 맞춰요\n" +
            "• 잠: 평소보다 적게 잔 날 쉬기를 권해요\n" +
            "• 백그라운드 읽기: 앱을 열지 않아도 운동이 끝난 뒤 기록을 확인해요\n" +
            "건강 기록은 폰 안에서만 쓰고, 개발자나 다른 회사에 보내거나 광고에 쓰지 않아요.",
        "With your permission, the app reads (never writes) workouts (type, title, notes, segments, start and end time) and sleep duration from Health Connect.\n" +
            "• Workouts: to check off planned workouts and adjust the rest of your plan\n" +
            "• Sleep: to suggest rest after a short night\n" +
            "• Background reading: to check your workout after it ends without opening the app\n" +
            "Health data is used only on your phone. It is never sent to the developer or any company, or used for ads.",
    ),
    tr("위치", "Location") to tr(
        "허용하면 대략적인 위치를 받아 폰에 저장하고, 날씨를 받을 때 소수점 둘째 자리(약 1km)로 줄여 Open-Meteo에 보내요. 지역 이름을 보여 주려고 폰의 주소 찾기 기능(보통 Google)에도 물어봐요. 위치를 허용하지 않아도 앱을 쓸 수 있어요.",
        "With your permission, the app saves your approximate location on your phone and sends it to Open-Meteo, rounded to two decimals (about 1 km), to get the forecast. Your phone's address lookup (usually Google) is used to show the area name. The app works without location.",
    ),
    tr("후기", "Reviews") to tr(
        "「후기 쓰기」로 보낼 때만 별점, 쓴 글, 이름(쓴 경우), 앱·안드로이드 버전, 언어를 개발자의 Google 시트로 보내고, 개발자의 카카오톡으로 별점·글·이름을 알려요. 건강 기록과 위치는 보내지 않아요.",
        "Only when you send a review: your rating, text, name (if given), app and Android version, and language go to the developer's Google Sheet, and the rating, text and name are sent to the developer's KakaoTalk as an alert. Health data and location are not included.",
    ),
    tr("보관과 삭제", "Storage and deletion") to tr(
        "설정, 계획, 운동 기록은 폰의 앱 저장 공간에 있고 앱을 지우면 같이 지워져요. 폰의 Google 백업을 켜 두었다면 내 Google 계정에 백업될 수 있고, 폰의 백업 설정에서 끄거나 지울 수 있어요. 직접 내보낸 파일은 저장한 곳에서 지워 주세요.\n" +
            "건강 권한은 Health Connect에서, 위치 권한은 폰 설정에서 언제든 끌 수 있어요. 보낸 후기는 개발자에게 지워 달라고 하면 지워요.",
        "Settings, plans and workout history stay in the app's storage on your phone and are removed when you uninstall. If Google backup is on, they may be backed up to your own Google account; you can turn that off or delete it in your phone's backup settings. Delete exported files where you saved them.\n" +
            "You can turn off health access in Health Connect and location in phone settings at any time. Ask the developer to delete a review you sent and it will be deleted.",
    ),
    tr("보안", "Security") to tr(
        "날씨와 후기는 암호화된 연결(HTTPS)로만 주고받아요. 회원가입, 광고, 사용 추적은 없어요.",
        "Forecasts and reviews are sent only over encrypted connections (HTTPS). There are no accounts, ads or usage tracking.",
    ),
    tr("문의", "Contact") to tr(
        "앱의 「후기 쓰기」나 구글 플레이 앱 페이지에 있는 개발자 이메일로 보내 주세요.",
        "Use Write a review in the app, or the developer email on the app's Google Play page.",
    ),
)

/** 내 설정 안에서 */
@Composable
internal fun PrivacyScreen(onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    Title(tr("개인정보처리방침", "Privacy policy"), tr("2026년 12월 15일부터", "Effective December 15, 2026"), size = 28)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        PARTS.forEach { (title, body) -> Card { Section(title); Hint(body) } }
        Pill(tr("돌아가기", "Back"), onClose, ghost = true)
    }
}

/** Health Connect 권한 화면에서 열었을 때: 이것만 한 화면 */
@Composable
internal fun PrivacyPage(onClose: () -> Unit) = Column(
    Modifier.fillMaxSize().background(C.bg).statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 25.dp),
) {
    PrivacyScreen(onClose)
    Spacer(Modifier.height(24.dp))
}
