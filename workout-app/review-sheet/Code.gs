/**
 * 운동 플래너 후기 받기 (구글 시트에 붙은 Apps Script).
 * 앱의 「후기 쓰기」에서 보낸 후기를 '후기' 탭에 한 줄씩 쌓고, 카톡 "나와의 채팅"으로 알림.
 * 설치: workout-app/HANDOFF.md 「후기 받는 시트 만들기」, 「카톡 알림 켜기」 참고.
 *
 * 스크립트 속성 (프로젝트 설정 → 스크립트 속성):
 *   KAKAO_REST_KEY       카카오 개발자 앱의 REST API 키 (필수)
 *   KAKAO_CLIENT_SECRET  클라이언트 시크릿 (카카오에서 켜져 있을 때만)
 *   WEB_APP_URL          이 웹 앱 주소 (…/exec). 카카오 Redirect URI 와 같아야 함
 * 아래 KAKAO_* 토큰 속성은 스크립트가 알아서 저장함 (손대지 말 것).
 */
const SHEET = '후기';
const HEAD = ['받은 시각', '별점', '후기', '이름', '앱 버전', '안드로이드', '언어', '카톡 알림'];

function doPost(e) {
  try {
    const d = JSON.parse(e.postData.contents);
    const stars = Math.round(Number(d.stars));
    if (!(stars >= 1 && stars <= 5)) return out({ ok: false, error: 'stars' });
    const ss = SpreadsheetApp.getActiveSpreadsheet();
    const sh = ss.getSheetByName(SHEET) || ss.insertSheet(SHEET);
    if (sh.getLastRow() === 0) sh.appendRow(HEAD);
    const text = cell(d.text, 2000);
    const name = cell(d.name, 40);
    sh.appendRow([new Date(), stars, text, name, cell(d.app, 20), cell(d.android, 20), cell(d.lang, 10), '']);
    const row = sh.getLastRow();
    // 카톡이 안 돼도 후기는 이미 저장됨. 결과만 마지막 칸에 적음
    let note;
    try {
      note = kakaoNotify(reviewMessage(stars, text, name), ss.getUrl()) ? '보냄' : '설정 안 됨';
    } catch (err) {
      note = '실패: ' + String(err).slice(0, 80);
    }
    sh.getRange(row, HEAD.length).setValue(note);
    return out({ ok: true });
  } catch (err) {
    return out({ ok: false, error: String(err) });
  }
}

/** 카카오 로그인 뒤 돌아오는 곳: ?code=…&state=… 를 받아 토큰 저장 */
function doGet(e) {
  const p = e.parameter || {};
  const props = PropertiesService.getScriptProperties();
  if (!p.code) return page('운동 플래너 후기 받는 주소예요.');
  if (!p.state || p.state !== props.getProperty('KAKAO_STATE')) return page('연결 실패: 처음부터 다시 해 주세요 (kakaoLoginUrl 다시 실행).');
  try {
    const t = tokenRequest({
      grant_type: 'authorization_code',
      redirect_uri: props.getProperty('WEB_APP_URL'),
      code: p.code,
    });
    saveTokens(t);
    props.deleteProperty('KAKAO_STATE');
    return page('카톡 연결됐어요. 이제 이 창은 닫고, 스크립트 편집기에서 testKakao 를 실행해 보세요.');
  } catch (err) {
    return page('연결 실패: ' + err);
  }
}

// ── 편집기에서 직접 실행하는 함수 ──────────────────────────────

/** 1) 실행 → 실행 로그에 나온 주소를 브라우저에서 열어 카카오 로그인·동의. 토큰 유지용 주 1회 자동 실행도 걸어 둠 */
function kakaoLoginUrl() {
  const props = PropertiesService.getScriptProperties();
  const key = props.getProperty('KAKAO_REST_KEY');
  const redirect = props.getProperty('WEB_APP_URL');
  if (!key || !redirect) throw new Error('스크립트 속성에 KAKAO_REST_KEY, WEB_APP_URL 을 먼저 넣어 주세요');
  const state = Utilities.getUuid();
  props.setProperty('KAKAO_STATE', state);
  if (!ScriptApp.getProjectTriggers().some(function (t) { return t.getHandlerFunction() === 'kakaoKeepAlive'; })) {
    ScriptApp.newTrigger('kakaoKeepAlive').timeBased().everyDays(7).create();
  }
  const url = 'https://kauth.kakao.com/oauth/authorize?response_type=code&scope=talk_message'
    + '&client_id=' + encodeURIComponent(key)
    + '&redirect_uri=' + encodeURIComponent(redirect)
    + '&state=' + encodeURIComponent(state);
  Logger.log('이 주소를 브라우저에서 여세요:\n' + url);
  return url;
}

/** 2) 실행 → 카톡 나와의 채팅에 시험 메시지가 오면 끝 */
function testKakao() {
  const ok = kakaoNotify('운동 플래너 후기 알림 시험이에요 ✅', SpreadsheetApp.getActiveSpreadsheet().getUrl());
  Logger.log(ok ? '보냈어요. 카톡을 확인하세요' : '카톡 연결이 아직 안 됐어요 (kakaoLoginUrl 부터)');
}

/** 주 1회 자동: 후기가 오래 안 와도 로그인(리프레시 토큰)이 끊기지 않게 새로 받아 둠 */
function kakaoKeepAlive() {
  if (PropertiesService.getScriptProperties().getProperty('KAKAO_REFRESH')) refreshAccess();
}

// ── 카카오 ─────────────────────────────────────────────────────

function reviewMessage(stars, text, name) {
  const s = '★★★★★☆☆☆☆☆'.slice(5 - stars, 10 - stars);
  const who = name ? '\n- ' + name : '';
  const body = text || '(글 없음)';
  const head = '운동 플래너 새 후기 ' + s + '\n';
  // 카카오 텍스트 메시지는 200자까지
  const room = 200 - head.length - who.length;
  return head + (body.length > room ? body.slice(0, room - 1) + '…' : body) + who;
}

/** 나와의 채팅으로 보냄. 연결 전이면 false, 카카오 오류면 throw */
function kakaoNotify(text, link) {
  const props = PropertiesService.getScriptProperties();
  if (!props.getProperty('KAKAO_REFRESH')) return false;
  let access = props.getProperty('KAKAO_ACCESS');
  if (!access || Number(props.getProperty('KAKAO_ACCESS_UNTIL') || 0) < Date.now() + 60000) access = refreshAccess();
  let r = sendMemo(access, text, link);
  if (r.getResponseCode() === 401) r = sendMemo(refreshAccess(), text, link);
  if (r.getResponseCode() !== 200) throw new Error('카카오 ' + r.getResponseCode() + ' ' + r.getContentText().slice(0, 120));
  return true;
}

function sendMemo(access, text, link) {
  const template = { object_type: 'text', text: text, link: { web_url: link, mobile_web_url: link }, button_title: '시트 열기' };
  return UrlFetchApp.fetch('https://kapi.kakao.com/v2/api/talk/memo/default/send', {
    method: 'post',
    headers: { Authorization: 'Bearer ' + access },
    payload: { template_object: JSON.stringify(template) },
    muteHttpExceptions: true,
  });
}

function refreshAccess() {
  const t = tokenRequest({ grant_type: 'refresh_token', refresh_token: PropertiesService.getScriptProperties().getProperty('KAKAO_REFRESH') });
  saveTokens(t);
  return t.access_token;
}

function tokenRequest(params) {
  const props = PropertiesService.getScriptProperties();
  params.client_id = props.getProperty('KAKAO_REST_KEY');
  const secret = props.getProperty('KAKAO_CLIENT_SECRET');
  if (secret) params.client_secret = secret;
  const r = UrlFetchApp.fetch('https://kauth.kakao.com/oauth/token', { method: 'post', payload: params, muteHttpExceptions: true });
  const j = JSON.parse(r.getContentText());
  if (r.getResponseCode() !== 200 || !j.access_token) throw new Error('토큰 ' + r.getResponseCode() + ' ' + (j.error_description || j.error || ''));
  return j;
}

function saveTokens(t) {
  const props = PropertiesService.getScriptProperties();
  props.setProperty('KAKAO_ACCESS', t.access_token);
  props.setProperty('KAKAO_ACCESS_UNTIL', String(Date.now() + Number(t.expires_in || 0) * 1000));
  // 리프레시 토큰은 만료가 가까울 때만 새로 줌 → 올 때만 바꿈
  if (t.refresh_token) props.setProperty('KAKAO_REFRESH', t.refresh_token);
}

// ── 공통 ───────────────────────────────────────────────────────

/** 글자 수 자르고, =·+·-·@ 로 시작하면 수식으로 안 읽히게 앞에 ' 붙임 */
function cell(v, max) {
  const s = String(v == null ? '' : v).slice(0, max);
  return /^[=+\-@]/.test(s) ? "'" + s : s;
}

function out(o) {
  return ContentService.createTextOutput(JSON.stringify(o)).setMimeType(ContentService.MimeType.JSON);
}

function page(msg) {
  return HtmlService.createHtmlOutput('<meta name="viewport" content="width=device-width"><p style="font:16px sans-serif;padding:24px">'
    + msg.replace(/[<>&]/g, '') + '</p>');
}
