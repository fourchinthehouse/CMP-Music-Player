$ErrorActionPreference='Stop'
Add-Type -AssemblyName System.Drawing
$projectRoot=Split-Path -Parent $PSScriptRoot
$encoder=[System.Drawing.Imaging.ImageCodecInfo]::GetImageEncoders() | Where-Object MimeType -eq 'image/jpeg'
$parameters=New-Object System.Drawing.Imaging.EncoderParameters(1)
$parameters.Param[0]=New-Object System.Drawing.Imaging.EncoderParameter([System.Drawing.Imaging.Encoder]::Quality,[long]88)
foreach($themeName in @('flux','prism','tape','orbit')) {
    $atlas=[System.Drawing.Bitmap]::FromFile((Join-Path $projectRoot "artwork/atlases/$themeName.png"))
    try {
        $assetDirectory=Join-Path $projectRoot "app/src/main/assets/stock/$themeName"
        New-Item -ItemType Directory -Force -Path $assetDirectory | Out-Null
        for($index=0; $index -lt 9; $index++) {
            $column=$index%3
            $rowIndex=[math]::Floor($index/3)
            $x=[int]($column*$atlas.Width/3)
            $y=[int]($rowIndex*$atlas.Height/3)
            $side=[int]([math]::Min($atlas.Width,$atlas.Height)/3)
            $tile=$atlas.Clone([System.Drawing.Rectangle]::new($x,$y,$side,$side),[System.Drawing.Imaging.PixelFormat]::Format24bppRgb)
            try { $tile.Save((Join-Path $assetDirectory "$index.jpg"),$encoder,$parameters) } finally { $tile.Dispose() }
        }
    } finally { $atlas.Dispose() }
}
$parameters.Dispose()
Get-ChildItem -LiteralPath (Join-Path $projectRoot 'app/src/main/assets/stock') -Recurse -File | Measure-Object -Property Length -Sum | Select-Object Count,Sum
