/**
 * 운동 플래너 후기 받기 (구글 시트에 붙은 Apps Script).
 * 앱의 「후기 쓰기」에서 보낸 후기를 '후기' 탭에 한 줄씩 쌓음.
 * 설치: workout-app/HANDOFF.md 「후기 받는 시트 만들기」 참고.
 */
const SHEET = '후기';
const HEAD = ['받은 시각', '별점', '후기', '이름', '앱 버전', '안드로이드', '언어'];

function doPost(e) {
  try {
    const d = JSON.parse(e.postData.contents);
    const stars = Math.round(Number(d.stars));
    if (!(stars >= 1 && stars <= 5)) return out({ ok: false, error: 'stars' });
    const ss = SpreadsheetApp.getActiveSpreadsheet();
    const sh = ss.getSheetByName(SHEET) || ss.insertSheet(SHEET);
    if (sh.getLastRow() === 0) sh.appendRow(HEAD);
    sh.appendRow([
      new Date(),
      stars,
      cell(d.text, 2000),
      cell(d.name, 40),
      cell(d.app, 20),
      cell(d.android, 20),
      cell(d.lang, 10),
    ]);
    return out({ ok: true });
  } catch (err) {
    return out({ ok: false, error: String(err) });
  }
}

/** 글자 수 자르고, =·+·-·@ 로 시작하면 수식으로 안 읽히게 앞에 ' 붙임 */
function cell(v, max) {
  const s = String(v == null ? '' : v).slice(0, max);
  return /^[=+\-@]/.test(s) ? "'" + s : s;
}

function out(o) {
  return ContentService.createTextOutput(JSON.stringify(o)).setMimeType(ContentService.MimeType.JSON);
}
