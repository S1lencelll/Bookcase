# Run under PowerShell 7 (STA), against the same WPF template as the installed player.
param([string]$Media = "$PSScriptRoot/../../build/windows/media")
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName PresentationFramework
$dll = [Reflection.Assembly]::LoadFrom((Resolve-Path "$Media/StarReader.Windows.exe").Path)
$mediaSlider = $dll.GetType("Cinema").GetMethod("MediaSlider",[Reflection.BindingFlags]"Static,NonPublic")
$panel = New-Object Windows.Controls.StackPanel
$panel.Background = [Windows.Media.BrushConverter]::new().ConvertFromString("#181625")
$size = [Windows.Size]::new(340,114)
foreach ($level in @(0.0, 0.62, 1.0)) {
    $bar = $mediaSlider.Invoke($null,@("Volume",$level,0.05))
    [void]$panel.Children.Add($bar)
}
$panel.Measure($size)
$panel.Arrange([Windows.Rect]::new($size))
$panel.UpdateLayout()
foreach ($bar in $panel.Children) {
    $track = $bar.Template.FindName('PART_Track',$bar)
    $point = $track.Thumb.TransformToAncestor($track).Transform([Windows.Point]::new(12,19))
    if ([math]::Abs($point.X - (12 + (340-24)*$bar.Value)) -gt 1) { throw "Track does not match the value" }
}
$bmp = [System.Windows.Media.Imaging.RenderTargetBitmap]::new(680,228,192,192,[Windows.Media.PixelFormats]::Pbgra32)
$bmp.Render($panel)
$encoder = [Windows.Media.Imaging.PngBitmapEncoder]::new()
$encoder.Frames.Add([Windows.Media.Imaging.BitmapFrame]::Create($bmp))
$file = [IO.File]::Create((Resolve-Path $Media).Path + "\..\slider-native.png")
try { $encoder.Save($file) } finally { $file.Dispose() }
Write-Output "Native WPF player sliders OK"
