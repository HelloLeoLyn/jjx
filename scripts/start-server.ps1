<#
.SYNOPSIS
  JJX 后端启动脚本（run / package / classes 三种方式）。

.DESCRIPTION
  统一入口：检查端口 → 构建（可选）→ 启动 → 健康检查。
  默认使用 VS Code Pleiades 内置 Maven、默认离线（依赖已缓存）；可用 -MvnPath / -Online 覆盖。
  仓库根由脚本自身位置推导，可在任意目录执行。

.EXAMPLE
  .\scripts\start-server.ps1                     # spring-boot:run（默认）
  .\scripts\start-server.ps1 -Mode package       # 打包后 java -jar
  .\scripts\start-server.ps1 -Mode classes -SkipBuild
  .\scripts\start-server.ps1 -Port 8081 -StopExisting
  .\scripts\start-server.ps1 -Status
  .\scripts\start-server.ps1 -Stop
#>
[CmdletBinding()]
param(
  [ValidateSet('run', 'package', 'classes')]
  [string]$Mode = 'run',
  [int]$Port = 8080,
  [switch]$SkipBuild,
  [switch]$Online,
  [switch]$StopExisting,
  [switch]$Background,
  [string]$UploadRoot,
  [string]$MvnPath,
  [string]$Profile = 'dev',
  [switch]$Status,
  [switch]$Stop
)

$ErrorActionPreference = 'Stop'

$repoRoot = Split-Path -Parent $PSScriptRoot
$serverDir = Join-Path $repoRoot 'jjx-server'
$tmpDir = Join-Path $repoRoot '.tmp'
$logFile = Join-Path $tmpDir ("server-{0}.log" -f $Mode)
$offline = -not $Online

function Resolve-Maven {
  if ($MvnPath) {
    if (-not (Test-Path -LiteralPath $MvnPath)) { throw "Maven 不存在：$MvnPath" }
    return $MvnPath
  }
  $pleiades = Join-Path $env:APPDATA 'Code\User\globalStorage\pleiades.java-extension-pack-jdk\maven\latest\bin\mvn.cmd'
  if (Test-Path -LiteralPath $pleiades) { return $pleiades }
  $cmd = Get-Command mvn.cmd -ErrorAction SilentlyContinue
  if ($cmd) { return $cmd.Source }
  throw '找不到 Maven：请用 -MvnPath 指定 mvn.cmd 路径'
}

function Get-PortOwner([int]$p) {
  $conn = Get-NetTCPConnection -State Listen -LocalPort $p -ErrorAction SilentlyContinue | Select-Object -First 1
  if (-not $conn) { return $null }
  return $conn.OwningProcess
}

function Show-Status([int]$p) {
  $owner = Get-PortOwner $p
  if (-not $owner) { Write-Host "端口 $p：未监听"; return }
  $proc = Get-Process -Id $owner -ErrorAction SilentlyContinue
  Write-Host ("端口 {0}：{1}（PID {2}，启动于 {3}）" -f $p, $proc.ProcessName, $owner, $proc.StartTime)
}

function Stop-PortOwner([int]$p) {
  $owner = Get-PortOwner $p
  if (-not $owner) { Write-Host "端口 $p 未监听，无需停止"; return }
  $proc = Get-Process -Id $owner -ErrorAction Stop
  Write-Host ("停止 {0}（PID {1}）..." -f $proc.ProcessName, $owner)
  Stop-Process -Id $owner -Force
  Start-Sleep -Seconds 2
  if (Get-PortOwner $p) { throw "端口 $p 仍被占用" }
  Write-Host '已停止'
}

function Wait-Healthy([int]$p, [int]$TimeoutSeconds = 90) {
  $deadline = (Get-Date).AddSeconds($TimeoutSeconds)
  $url = "http://127.0.0.1:$p/sessions/current/status"
  while ((Get-Date) -lt $deadline) {
    try {
      Invoke-WebRequest -Uri $url -UseBasicParsing -TimeoutSec 3 | Out-Null
      return $true
    } catch {
      if ($_.Exception.Response -and $_.Exception.Response.StatusCode.value__ -in 401, 403) { return $true }
      Start-Sleep -Seconds 2
    }
  }
  return $false
}

function Show-LogTail { param([string]$Path, [int]$Lines = 30)
  if (Test-Path -LiteralPath $Path) {
    Write-Host "---- 最近日志（$Lines 行）----"
    Get-Content -LiteralPath $Path -Tail $Lines -Encoding UTF8
    Write-Host '---- 日志结束 ----'
  }
}

function Start-Background([string]$Exe, [string[]]$Arguments) {
  return Start-Process -FilePath $Exe -ArgumentList $Arguments -NoNewWindow -PassThru `
    -RedirectStandardOutput $logFile -RedirectStandardError "$logFile.err"
}

if (-not (Test-Path -LiteralPath $serverDir)) { throw "找不到 jjx-server 目录：$serverDir" }

if ($Status) { Show-Status $Port; return }
if ($Stop) { Stop-PortOwner $Port; return }

$owner = Get-PortOwner $Port
if ($owner) {
  if (-not $StopExisting) {
    $proc = Get-Process -Id $owner -ErrorAction SilentlyContinue
    throw ("端口 {0} 已被 {1}（PID {2}）占用；确认要替换请加 -StopExisting" -f $Port, $proc.ProcessName, $owner)
  }
  Stop-PortOwner $Port
}

if ($UploadRoot) { $env:JJX_UPLOAD_ROOT = $UploadRoot }
if (-not (Test-Path -LiteralPath $tmpDir)) { New-Item -ItemType Directory -Path $tmpDir | Out-Null }

$mvn = Resolve-Maven
$offlineArg = @()
if ($offline) { $offlineArg = @('-o') }

Write-Host ("模式：{0}  端口：{1}  仓库：{2}  离线：{3}" -f $Mode, $Port, $repoRoot, $offline)
Write-Host ("Maven：{0}" -f $mvn)

Push-Location $serverDir
try {
  switch ($Mode) {
    'run' {
      $runArgs = @() + $offlineArg + @(
        'spring-boot:run',
        "-Dspring-boot.run.profiles=$Profile",
        "-Dspring-boot.run.arguments=--server.port=$Port"
      )
      if ($Background) {
        $p = Start-Background $mvn $runArgs
        Write-Host ("后台启动 PID {0}，日志 {1}" -f $p.Id, $logFile)
      } else {
        Write-Host '前台启动，Ctrl+C 停止'
        & $mvn @runArgs
      }
    }
    'package' {
      if (-not $SkipBuild) {
        $buildArgs = @() + $offlineArg + @('-DskipTests', 'package')
        & $mvn @buildArgs
        if ($LASTEXITCODE -ne 0) { throw "Maven 打包失败（exit $LASTEXITCODE）" }
      }
      $jar = Get-ChildItem -LiteralPath (Join-Path $serverDir 'target') -Filter 'jjx-server-*.jar' -ErrorAction SilentlyContinue |
        Where-Object { $_.Name -notlike '*.original' } | Sort-Object LastWriteTime -Descending | Select-Object -First 1
      if (-not $jar) { throw 'target 下没有可执行 jar，请先打包' }
      $runArgs = @('-jar', $jar.FullName, "--server.port=$Port", "--spring.profiles.active=$Profile")
      if ($Background) {
        $p = Start-Background 'java' $runArgs
        Write-Host ("后台启动 PID {0}，日志 {1}" -f $p.Id, $logFile)
      } else {
        & java @runArgs
      }
    }
    'classes' {
      $cpFile = Join-Path $serverDir 'target\cp.txt'
      if (-not $SkipBuild) {
        $cpArgs = @() + $offlineArg + @('dependency:build-classpath', "-Dmdep.outputFile=$cpFile")
        & $mvn @cpArgs
        if ($LASTEXITCODE -ne 0) { throw "生成 classpath 失败（exit $LASTEXITCODE）" }
        $compileArgs = @() + $offlineArg + @('-DskipTests', 'compile')
        & $mvn @compileArgs
        if ($LASTEXITCODE -ne 0) { throw "编译失败（exit $LASTEXITCODE）" }
      }
      if (-not (Test-Path -LiteralPath $cpFile)) { throw "缺少 classpath 文件：$cpFile" }
      $cp = (Get-Content -LiteralPath $cpFile -Raw).Trim()
      $fullCp = (Join-Path $serverDir 'target\classes') + ';' + $cp
      $runArgs = @('-cp', $fullCp, 'com.jjx.JjxAdminApplication', "--server.port=$Port", "--spring.profiles.active=$Profile")
      if ($Background) {
        $p = Start-Background 'java' $runArgs
        Write-Host ("后台启动 PID {0}，日志 {1}" -f $p.Id, $logFile)
      } else {
        & java @runArgs
      }
    }
  }

  if ($Background) {
    if (Wait-Healthy $Port) {
      Write-Host ("服务已就绪：http://127.0.0.1:{0}" -f $Port) -ForegroundColor Green
    } else {
      Write-Host '健康检查超时（服务可能仍在启动）' -ForegroundColor Yellow
      Show-LogTail $logFile
      exit 1
    }
  }
} finally {
  Pop-Location
}
