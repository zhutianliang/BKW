<#
  BKW 外接鼠标模拟脚本（Windows PowerShell）

  两种玩法：
    1) scrcpy OTG 模式（真·USB HID 鼠标）：
         .\sim-mouse.ps1 otg
       PC 上再插一个鼠标（或直接用触摸板），手机就当它是一支外接 OTG 鼠标。
       需要 USB 直连 + 安装 scrcpy（winget install Genymobile.scrcpy）。

    2) adb 注入模式（无线调试也能用）：
         .\sim-mouse.ps1 adb move 800 400        # 移动鼠标
         .\sim-mouse.ps1 adb click 800 400       # 左键单击（tap）
         .\sim-mouse.ps1 adb down 800 400        # 左键按住（配合 up 做拖拽）
         .\sim-mouse.ps1 adb up 800 400
         .\sim-mouse.ps1 adb scroll up 5         # 滚轮：up/down + 格数
         .\sim-mouse.ps1 adb drag 400 300 800 600

  说明：BKW 桌面里只要收到带 SOURCE_MOUSE 的事件，就会判定为“接了鼠标”，
        右侧的右键/键盘/滚动条会隐藏，只保留菜单按钮。
#>

param(
    [Parameter(Position = 0)]
    [string]$Mode = "otg",

    [Parameter(Position = 1)]
    [string]$Action = "",

    [Parameter(Position = 2)]
    [string]$A1 = "",

    [Parameter(Position = 3)]
    [string]$A2 = "",

    [Parameter(Position = 4)]
    [string]$A3 = "",

    [Parameter(Position = 5)]
    [string]$A4 = "",

    [string]$Serial = ""
)

$ErrorActionPreference = "Stop"

function Get-AdbPrefix {
    if ($Serial) { return @("-s", $Serial) }
    return @()
}

function Invoke-Adb {
    param([string[]]$AdbArgs)
    $prefix = Get-AdbPrefix
    & adb @prefix @AdbArgs
}

function Show-Usage {
    Write-Host "用法："
    Write-Host "  .\sim-mouse.ps1 otg                                # scrcpy --otg 把鼠标当 USB OTG 接入"
    Write-Host "  .\sim-mouse.ps1 adb move 800 400                   # 移动鼠标"
    Write-Host "  .\sim-mouse.ps1 adb click 800 400                  # 左键单击"
    Write-Host "  .\sim-mouse.ps1 adb down 800 400                   # 按住左键"
    Write-Host "  .\sim-mouse.ps1 adb up 800 400                     # 松开左键"
    Write-Host "  .\sim-mouse.ps1 adb scroll up 5                    # 向上滚 5 格"
    Write-Host "  .\sim-mouse.ps1 adb drag 400 300 800 600           # 拖拽"
    Write-Host "  -Serial <设备序列号> 可指定 adb 设备（adb devices 查看）"
}

if ($Mode -eq "-h" -or $Mode -eq "--help" -or $Mode -eq "help") {
    Show-Usage
    exit 0
}

if ($Mode -ieq "otg") {
    $exe = $null
    $cmd = Get-Command scrcpy -ErrorAction SilentlyContinue
    if ($cmd) {
        $exe = $cmd.Source
    } else {
        $local = Join-Path $PSScriptRoot "scrcpy.exe"
        if (Test-Path $local) { $exe = $local }
    }
    if (-not $exe) {
        Write-Host "没有找到 scrcpy。" -ForegroundColor Yellow
        Write-Host "安装方式：winget install Genymobile.scrcpy  （或到 github.com/Genymobile/scrcpy/releases 下载后放到本目录）"
        Write-Host "也可以先用 adb 注入模式：.\sim-mouse.ps1 adb click 800 400"
        exit 1
    }

    $argsList = @("--otg")
    if ($Serial) { $argsList += @("-s", $Serial) }

    Write-Host "启动 scrcpy OTG 模式：电脑的鼠标/键盘会以 USB HID 设备接入手机。"
    Write-Host "提示：OTG 需要 USB 直连（不要用无线 adb / adb tcpip）。按 Ctrl+C 退出。"
    & $exe @argsList
    exit $LASTEXITCODE
}

if ($Mode -ine "adb") {
    Write-Host "未知模式：$Mode" -ForegroundColor Red
    Show-Usage
    exit 1
}

switch ($Action.ToLower()) {
    "" { Show-Usage; exit 0 }

    "move" {
        Invoke-Adb @("shell", "input", "mouse", "motionevent", "MOVE", $A1, $A2)
        Write-Host "move -> $A1,$A2"
    }

    "click" {
        Invoke-Adb @("shell", "input", "mouse", "tap", $A1, $A2)
        Write-Host "click -> $A1,$A2"
    }

    "down" {
        Invoke-Adb @("shell", "input", "mouse", "motionevent", "DOWN", $A1, $A2)
        Write-Host "down -> $A1,$A2"
    }

    "up" {
        Invoke-Adb @("shell", "input", "mouse", "motionevent", "UP", $A1, $A2)
        Write-Host "up -> $A1,$A2"
    }

    "scroll" {
        $dir = if ($A1) { $A1.ToLower() } else { "up" }
        $n = 1
        if ($A2) { $n = [int]$A2 }
        $dx = 0
        # input mouse roll <dx> <dy>：dy 负值=向上滚，正值=向下滚
        $dy = if ($dir -eq "down") { 1 } else { -1 }
        for ($i = 0; $i -lt $n; $i++) {
            Invoke-Adb @("shell", "input", "mouse", "roll", "$dx", "$dy")
            Start-Sleep -Milliseconds 40
        }
        Write-Host "scroll $dir x$n"
    }

    "drag" {
        # drag x1 y1 x2 y2
        $x1 = [int]$A1; $y1 = [int]$A2; $x2 = [int]$A3; $y2 = [int]$A4
        Invoke-Adb @("shell", "input", "mouse", "motionevent", "DOWN", "$x1", "$y1")
        $steps = 12
        for ($i = 1; $i -le $steps; $i++) {
            $x = [int]($x1 + ($x2 - $x1) * $i / $steps)
            $y = [int]($y1 + ($y2 - $y1) * $i / $steps)
            Invoke-Adb @("shell", "input", "mouse", "motionevent", "MOVE", "$x", "$y")
            Start-Sleep -Milliseconds 30
        }
        Invoke-Adb @("shell", "input", "mouse", "motionevent", "UP", "$x2", "$y2")
        Write-Host "drag $x1,$y1 -> $x2,$y2"
    }

    default {
        Write-Host "未知动作：$Action" -ForegroundColor Red
        Show-Usage
        exit 1
    }
}
