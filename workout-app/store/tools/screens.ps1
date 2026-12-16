# Draws the real app screens with sample data in a temp copy of the project (no emulator, project code untouched).
# -Widgets: checks the home screen widgets instead and redraws their preview pictures (res/drawable*-nodpi/widget_preview_*.png)
param([switch]$Widgets)
$ErrorActionPreference = 'Stop'
$root = (Resolve-Path "$PSScriptRoot\..\..").Path
$tmp = Join-Path $env:TEMP 'workout-shots'
if (Test-Path $tmp) { Remove-Item $tmp -Recurse -Force }
$wa = "$tmp\app-copy"; $shots = "$tmp\shots"; New-Item -ItemType Directory -Force $wa, $shots | Out-Null
robocopy $root $wa /E /XD build .gradle .kotlin .git store design /XF local.properties /NFL /NDL /NJH /NJS | Out-Null
if ($LASTEXITCODE -ge 8) { throw "copy failed" }
$utf8 = New-Object Text.UTF8Encoding $false
# only the SDK path: the review address and signing key are not needed here
[IO.File]::WriteAllLines("$wa\local.properties", [string[]]@(Get-Content "$root\local.properties" | Where-Object { $_ -like 'sdk.dir*' }), $utf8)
[IO.File]::AppendAllText("$wa\app\build.gradle.kts", @'

android { testOptions { unitTests { isIncludeAndroidResources = true; all { it.systemProperty("roborazzi.test.record", "true"); it.systemProperty("robolectric.pixelCopyRenderMode", "hardware"); it.maxHeapSize = "3g" } } } }
dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.16")
    testImplementation(platform("androidx.compose:compose-bom:2026.09.00"))
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    testImplementation("io.github.takahirom.roborazzi:roborazzi:1.50.0")
    testImplementation("io.github.takahirom.roborazzi:roborazzi-compose:1.50.0")
}
'@, $utf8)
# no status bar here, so leave a small top margin instead
$sc = "$wa\app\src\main\java\app\workoutplanner\ui\Screens.kt"
[IO.File]::WriteAllText($sc, [IO.File]::ReadAllText($sc).Replace('.statusBarsPadding()', '.padding(top = 20.dp)'), $utf8)
$td = "$wa\app\src\test\java\app\workoutplanner"; New-Item -ItemType Directory -Force $td | Out-Null
$test = if ($Widgets) { 'WidgetTest' } else { 'ShotTest' }
Copy-Item "$PSScriptRoot\$test.kt.txt" "$td\$test.kt"
$env:SHOT_DIR = $shots.Replace('\', '/')
if (-not $env:JAVA_HOME) { $env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr' }
Push-Location $wa
$ErrorActionPreference = 'Continue'
try { & .\gradlew.bat :app:testDebugUnitTest; $code = $LASTEXITCODE } finally { Pop-Location }
$ErrorActionPreference = 'Stop'
if ($code -ne 0) { throw "build failed" }
if ($Widgets) {
    $res = "$root\app\src\main\res"
    New-Item -ItemType Directory -Force "$res\drawable-ko-nodpi" | Out-Null
    foreach ($p in @(@('ko', 'drawable-ko-nodpi'), @('en', 'drawable-nodpi'))) {
        Copy-Item "$shots\$($p[0])_A_next.png" "$res\$($p[1])\widget_preview_small.png"
        Copy-Item "$shots\$($p[0])_B_next.png" "$res\$($p[1])\widget_preview_wide.png"
    }
    "saved widget previews. All states: $shots"
    return
}
Add-Type -AssemblyName System.Drawing
$map = [ordered]@{ '1_today' = 'screen-1-today'; '2b_week' = 'screen-2-plan'; '3_record' = 'screen-3-record'; '4_settings' = 'screen-4-settings' }
foreach ($k in $map.Keys) {
    $m = [Drawing.Image]::FromFile("$shots\$k.png")
    $b = New-Object Drawing.Bitmap 1080, 1920, ([Drawing.Imaging.PixelFormat]::Format24bppRgb)
    $g = [Drawing.Graphics]::FromImage($b); $g.Clear([Drawing.Color]::White); $g.DrawImage($m, 0, 0, 1080, 1920)
    $b.Save("$root\store\$($map[$k]).png", [Drawing.Imaging.ImageFormat]::Png); $g.Dispose(); $b.Dispose(); $m.Dispose()
    "saved store\$($map[$k]).png"
}
