package app.workoutplanner.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import app.workoutplanner.data.WorkoutModel
import app.workoutplanner.planner.tr
import java.time.LocalDate

/** 파일 고르는 창에서 보일 종류. 파일 앱마다 json 종류를 다르게 봐서 다 열고, 내용은 읽을 때 확인 */
private val ANY_FILE = arrayOf("*/*")

/** 폰을 바꾸거나 앱을 다시 깔 때: 설정·계획·기록을 파일 하나로 */
@Composable
internal fun BackupScreen(model: WorkoutModel, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    var sure by rememberSaveable { mutableStateOf(false) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { it?.let(model::exportTo) }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(model::importFrom) }

    Title(tr("기록 옮기기", "Move your data"), tr("폰을 바꾸거나 앱을 다시 깔기 전에 저장해 두세요", "Save a copy before switching phones or reinstalling"))
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Card {
            Section(tr("내보내기", "Back up"))
            Hint(tr("설정, 이번 주 계획, 지금까지 한 운동을 파일 하나로 저장해요. 파일에 운동 기록이 들어 있으니 다른 사람에게 보내지 마세요", "Saves your settings, this week's plan and workout history to one file. It contains your workout history, so keep it private"))
            Pill(tr("파일로 저장", "Save to a file"), { save.launch("workout-planner-${LocalDate.now()}.json") })
        }
        Card {
            Section(tr("가져오기", "Restore"))
            Hint(tr("저장해 둔 파일로 바꿔요. 지금 이 폰에 있는 설정과 기록은 없어져요", "Replaces the settings and history on this phone with the ones in your file"))
            Pill(tr("파일에서 가져오기", "Restore from a file"), { sure = true }, ghost = true)
        }
        model.backupNote?.let { Why(it) }
        Pill(tr("돌아가기", "Back"), onClose, ghost = true)
    }
    if (sure) AlertDialog(
        onDismissRequest = { sure = false },
        title = { DialogTitle(tr("지금 기록을 바꿀까요?", "Replace your current data?")) },
        text = { Text(tr("이 폰의 설정과 기록이 파일 내용으로 바뀌고, 되돌릴 수 없어요. 남겨 두려면 먼저 내보내기를 하세요", "Settings and history on this phone will be replaced. This can't be undone. Back up first if you want to keep them")) },
        confirmButton = { TextButton({ sure = false; open.launch(ANY_FILE) }) { Text(tr("파일 고르기", "Choose file")) } },
        dismissButton = { TextButton({ sure = false }) { Text(tr("취소", "Cancel")) } },
    )
}

/** 새로 깐 앱의 첫 질문에서 바로 가져오기 (지울 기록이 없어 다시 안 물음) */
@Composable
internal fun ImportLink(model: WorkoutModel) {
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(model::importFrom) }
    LinkText(tr("전에 쓰던 기록 파일 가져오기", "Restore from a backup file"), 12) { open.launch(ANY_FILE) }
    model.backupNote?.let { Why(it) }
}
