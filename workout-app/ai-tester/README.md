# AI 테스터 돌리기 (집 PC에서)

2026-12-17 준비, 2026-12-21 처음 돌림, 2026-12-22 두 명 결과 나옴. 도구: [mobile-agent-testers](https://github.com/pierridotite/mobile-agent-testers) (MIT, 2026-12-17 버전 `77cab73` 기준으로 확인)

깃허브 서버에 가상 폰 2대를 띄우고, 클로드가 처음 쓰는 사람처럼 이 앱을 써 본 뒤 한국어로 보고서를 써 줌. 집 PC나 네 폰에는 아무것도 안 깔림.

| 테스터 | 폰 | 하는 일 |
|---|---|---|
| `minji` (29세, 앱 처음) | 안드로이드 14, 보통 글씨 | 첫 질문 → 계획 확인 → 운동 기록 |
| `youngsu` (63세) | 안드로이드 14, 글씨 150% (12는 가상 폰이 안 켜져서 12/22에 바꿈) | 첫 질문 → 시간·고정 일정 바꾸기 → 다시 짜기 |

- **비용:** 깃허브 서버는 공개 저장소라 무료. 클로드는 구독으로 돌리면 사용 한도에서 빠짐. 제작자 기록으로 한 대에 0.15~0.55달러어치
- **못 보는 것:** 삼성헬스 연동, 실제 알림, 삼성 홈 화면 위젯, 한글 입력 → 네 폰으로 확인 ([`../HANDOFF.md`](../HANDOFF.md) 2번)
- 구글 플레이 비공개 테스트 인원으로는 못 셈 (실제 사람이 아님)

## 지금 상태 (12/22)

- 아래 1번 준비는 이미 끝남. 저장소는 `ai-testers`가 아니라 **`denispark2/workout-testers`(비공개)**, 집 PC 폴더는 `C:\dev\workout-testers`. 2·3번 명령은 그 폴더에서
- 한국어 테스터와 지시문은 그 저장소에 들어 있음 (1-5를 다시 안 해도 됨). 토큰도 다시 넣어서 됨
- **집에서 돌리기 전에 결과 열쇠를 집 PC 것으로 되돌려야 함**: [`../HANDOFF.md`](../HANDOFF.md) 0번 「집 PC에서 다시 돌리기 전에 꼭」
- 다음에는 `minji`를 최신 안드로이드(17, 안 켜지면 16)로

## 12/21에 실제로 한 것 (아래 순서와 다른 점)

- 저장소는 `ai-testers`가 아니라 **`denispark2/workout-testers`, 비공개**. 집 PC 폴더는 `C:\dev\workout-testers`. 깃허브 도구 설치, 로그인, 열쇠까지 끝남. 클로드 토큰은 첫 실행에서 거절돼(401) 12/22에 다시 등록함
- 비공개라 깃허브 무료 실행 시간을 씀
- 이 폴더의 테스터와 지시문을 못 보고 새로 만든 것으로 돌림: `minji`(어두운 화면), `youngsook`(66세, 안드로이드 11, 글씨 130%). 이 앱에는 어두운 화면이 없으니 그 지적은 버그가 아님
- 결과는 풀어서 그 비공개 저장소의 `reports/날짜/`에 올림

## 1. 처음 한 번만: 준비

명령은 PowerShell에서 한 줄씩.

**1-1. 깃허브 명령 도구** (이미 있으면 넘어가기. 깔고 나면 PowerShell을 새로 열기)
```powershell
winget install --id GitHub.cli
```
```powershell
gh auth login
```
GitHub.com → HTTPS → Login with a web browser 를 고르고 `denispark2`로 로그인.

**1-2. 테스터 저장소 만들기** (`denispark2/ai-testers`, 공개)
```powershell
cd C:\dev
```
```powershell
gh repo create ai-testers --public --template pierridotite/mobile-agent-testers --clone
```
```powershell
cd ai-testers
```
공개여도 보고서와 스크린샷은 암호로 잠겨 올라가고 네 PC의 열쇠로만 열림.

**1-3. 커밋에 이메일이 안 나오게** (1-4보다 먼저)
```powershell
git config user.name denispark2
```
```powershell
git config user.email denispark2@users.noreply.github.com
```

**1-4. 열쇠와 클로드 연결**
```powershell
powershell -ExecutionPolicy Bypass -File .\setup.ps1
```
- `Choose 1 or 2`가 나오면 **1** (구독)
- PowerShell 창을 하나 더 열어 아래를 실행하고, 나온 토큰을 첫 창에 **직접** 붙여 넣기. 붙여도 화면에는 안 보임
```powershell
claude setup-token
```
- 토큰은 비밀번호와 같음. 클로드 채팅이나 파일에 붙이지 말 것
- 결과를 여는 열쇠는 `C:\Users\<이름>\.mobile-agent-testers\denispark2_ai-testers.pem`. 깃허브에 올리지 말 것. 잃어버리면 예전 결과만 못 엶

**1-5. 한국어 테스터 넣기**
```powershell
Copy-Item C:\dev\daesik\workout-app\ai-tester\personas.json .\personas.json -Force
```
```powershell
Copy-Item C:\dev\daesik\workout-app\ai-tester\workout.md .\briefs\workout.md -Force
```
```powershell
gh workflow disable tests.yml
```
```powershell
git add personas.json briefs/workout.md
```
```powershell
git commit -m "한국어 테스터"
```
```powershell
git push
```
`tests.yml`은 도구 자체를 검사하는 것이라 끔 (테스터 목록을 바꾸면 실패 메일이 옴).

## 2. 돌리기

`C:\dev\ai-testers`에서. 깃허브 `main`에 올라간 최신 앱 코드로 돌아감 (집에서 고친 건 먼저 올리기).
```powershell
gh workflow run agent-testers.yml -f source_repo=denispark2/daesik -f app_dir=workout-app -f app_id=app.workoutplanner -f android_personas=minji,youngsu -f ios_personas=none -f brief=briefs/workout.md
```
```powershell
gh run list --workflow agent-testers.yml -L 1
```
끝나면 맨 왼쪽이 `✓`. 그 줄에 있는 긴 숫자가 실행 번호.

## 3. 결과 보기

`<번호>`를 실행 번호로 바꾸기. 결과는 14일 뒤 없어지니 그 전에 받기.
```powershell
& "C:\Program Files\Git\bin\bash.exe" scripts/collect.sh <번호>
```
- 보고서: `runs\<번호>\minji\results\minji\report.md`, `runs\<번호>\youngsu\results\youngsu\report.md`. 스크린샷도 같은 폴더
- 파이썬이 없으면 합친 요약(`SUMMARY.md`)만 안 만들어짐. 보고서는 그대로 나옴

집 클로드에게: **"C:\dev\ai-testers\runs 의 보고서 두 개를 스크린샷과 맞춰 보고, 진짜 버그만 골라서 알려 줘"**

AI가 화면을 잘못 읽을 때도 있으니 스크린샷으로 확인된 것만 고치기. 고치기로 한 것은 작업기록에 적기.

## 4. 빌드가 실패하면

가장 걸릴 만한 곳: 이 앱은 안드로이드 SDK 37로 만드는데 깃허브 서버에 없을 수 있음. `build-android`에서 실패하면 SDK를 먼저 받게 해서 다시 돌리기:
```powershell
gh workflow run agent-testers.yml -f source_repo=denispark2/daesik -f app_dir=workout-app -f app_id=app.workoutplanner -f android_personas=minji,youngsu -f ios_personas=none -f brief=briefs/workout.md -f apk_path=app/build/outputs/apk/debug/app-debug.apk -f android_build='yes | $ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager platforms\;android-37.0; ./gradlew :app:assembleDebug'
```
그래도 안 되면 집 클로드에게: "ai-testers 실행 <번호>의 `build-log-android`를 받아 `scripts/collect.sh`와 같은 방법으로 풀어서 왜 실패했는지 봐 줘"
