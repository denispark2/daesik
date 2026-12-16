param($out = "$PSScriptRoot\..\feature-1024x500.png")
Add-Type -AssemblyName System.Drawing
$W = 1024; $H = 500
$b = New-Object Drawing.Bitmap $W, $H, ([Drawing.Imaging.PixelFormat]::Format24bppRgb)
$g = [Drawing.Graphics]::FromImage($b)
$g.InterpolationMode = 'HighQualityBicubic'; $g.SmoothingMode = 'AntiAlias'; $g.TextRenderingHint = 'AntiAliasGridFit'; $g.PixelOffsetMode = 'HighQuality'
$s = [Drawing.Image]::FromFile((Get-ChildItem "$PSScriptRoot\.." -Filter 'icon-*.jpg')[0].FullName)
# art crop (150,190)-(874,870) of the 1024 source
$sx = 130; $sy = 180; $sw = 764; $sh = 700
$dh = 440; $dw = [int]($sw * $dh / $sh); $dx = $W - $dw - 22; $dy = 30
$art = New-Object Drawing.Bitmap $dw, $dh, ([Drawing.Imaging.PixelFormat]::Format32bppArgb)
$ga = [Drawing.Graphics]::FromImage($art); $ga.InterpolationMode = 'HighQualityBicubic'; $ga.PixelOffsetMode = 'HighQuality'
$ga.DrawImage($s, (New-Object Drawing.Rectangle 0, 0, $dw, $dh), $sx, $sy, $sw, $sh, 'Pixel'); $ga.Dispose()
# background = source colour near the art
$g.Clear([Drawing.Color]::FromArgb(35, 47, 63))
# feather edges of the art into the background
$f = 26
for ($y = 0; $y -lt $dh; $y++) { for ($x = 0; $x -lt $dw; $x++) {
  $d = [Math]::Min([Math]::Min($x, $dw - 1 - $x), [Math]::Min($y, $dh - 1 - $y))
  if ($d -lt $f) { $c = $art.GetPixel($x, $y); $art.SetPixel($x, $y, [Drawing.Color]::FromArgb([int](255 * $d / $f), $c.R, $c.G, $c.B)) }
} }
$g.DrawImage($art, $dx, $dy, $dw, $dh)
$px = [Drawing.GraphicsUnit]::Pixel
$have = (New-Object Drawing.Text.InstalledFontCollection).Families.Name
$fb = 'Malgun Gothic'; $st = 'Bold'; $fm = 'Malgun Gothic'
if ($have -contains 'Pretendard ExtraBold') { $fb = 'Pretendard ExtraBold'; $st = 'Regular' }
if ($have -contains 'Pretendard Medium') { $fm = 'Pretendard Medium' }
$big = New-Object Drawing.Font $fb, 64, ([Drawing.FontStyle]$st), $px
$sm = New-Object Drawing.Font $fm, 28, ([Drawing.FontStyle]::Regular), $px
$white = New-Object Drawing.SolidBrush ([Drawing.Color]::White)
$sun = New-Object Drawing.SolidBrush ([Drawing.Color]::FromArgb(255, 190, 60))
$gray = New-Object Drawing.SolidBrush ([Drawing.Color]::FromArgb(205, 215, 226))
$lines = Get-Content -Encoding UTF8 ($PSScriptRoot + '\feature.txt')
$tf = [Drawing.StringFormat]::GenericTypographic
$g.DrawString($lines[0], $big, $white, 60, 124, $tf)
$g.DrawString($lines[1], $big, $sun, 60, 206, $tf)
$g.DrawString($lines[2], $sm, $gray, 63, 314, $tf)
$b.Save($out, [Drawing.Imaging.ImageFormat]::Png)
"font: $($big.FontFamily.Name) -> $out"
