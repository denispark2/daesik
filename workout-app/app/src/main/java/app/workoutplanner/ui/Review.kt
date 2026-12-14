package app.workoutplanner.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.workoutplanner.planner.tr
import app.workoutplanner.review.ReviewSender
import kotlinx.coroutines.launch

/** 후기 쓰기: 별점(꼭) + 글 + 이름(안 써도 됨). 보내면 구글 시트에 한 줄씩 쌓임 */
@Composable
internal fun ReviewScreen(onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    var stars by rememberSaveable { mutableIntStateOf(0) }
    var text by rememberSaveable { mutableStateOf("") }
    var name by rememberSaveable { mutableStateOf("") }
    var sending by rememberSaveable { mutableStateOf(false) }
    var sent by rememberSaveable { mutableStateOf(false) }
    var failed by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    Title(tr("후기 쓰기", "Write a review"), tr("써 주신 후기는 앱 만드는 사람만 봐요", "Only the app's maker reads your review"))
    if (sent) {
        Card {
            Section(tr("고마워요! 후기 잘 받았어요", "Thank you! We got your review"))
            Hint(tr("더 나은 운동 플래너를 만드는 데 쓸게요", "We'll use it to make the planner better"))
        }
        Pill(tr("돌아가기", "Back"), onClose)
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Card {
            Ask(tr("앱은 어땠어요?", "How was the app?"))
            Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                (1..5).forEach { n ->
                    Text(
                        if (n <= stars) "★" else "☆", fontSize = 36.sp, color = if (n <= stars) C.ok else C.edge,
                        modifier = Modifier.clip(ITEM_SHAPE).clickable(role = Role.Button) { stars = n; failed = false }
                            .semantics { contentDescription = tr("별 ${n}개", "$n stars") }.padding(4.dp),
                    )
                }
            }
            Hint(if (stars == 0) tr("별을 눌러 점수를 골라 주세요", "Tap a star to rate") else tr("별 ${stars}개", "$stars of 5 stars"))
            Ask(tr("좋았던 점, 불편했던 점", "What you liked or didn't"))
            OutlinedTextField(
                text, { text = it.take(ReviewSender.MAX_TEXT) },
                placeholder = { Text(tr("예: 비 오는 날 계획이 알아서 바뀌어서 편했어요", "e.g. Loved that rainy days get replanned")) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 140.dp).padding(top = 6.dp),
            )
            Ask(tr("이름 (안 써도 돼요)", "Name (optional)"))
            OutlinedTextField(name, { name = it.take(ReviewSender.MAX_NAME) }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
        }
        if (!ReviewSender.ready) Why(tr("아직 후기 받는 곳이 연결 안 됐어요", "Reviews aren't set up yet"))
        if (failed) Why(tr("못 보냈어요. 인터넷 연결을 확인하고 다시 눌러 주세요", "Couldn't send. Check your connection and try again"))
        Column {
            Pill(
                if (sending) tr("보내는 중…", "Sending…") else tr("후기 보내기", "Send review"),
                {
                    sending = true; failed = false
                    scope.launch {
                        val ok = ReviewSender.send(stars, text, name)
                        sending = false
                        if (ok) sent = true else failed = true
                    }
                },
                enabled = stars > 0 && !sending && ReviewSender.ready,
            )
            Pill(tr("취소", "Cancel"), onClose, ghost = true)
        }
    }
}
