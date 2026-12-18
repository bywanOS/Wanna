# oasis-status.ps1 — Baca status LIVE app Oasis di laptop Mr Wan.
#
# TUJUAN: artifact "live status Oasis dari laptop" (Wanna Talk) harus
# berisi data BENERAN dari proses Oasis — bukan mock. Skrip ini HANYA
# membaca: proses Oasis (PID, RAM, waktu mulai, versi exe) + versi
# terinstal. Tidak menjalankan/mematikan apa pun, tidak mengubah app.
#
# CARA JALAN (WannaRunner, kind "audit" — baca-saja):
#   runner_tasks: kind="audit", approved_by="mr-wan",
#   args.ps1 = "D:\1. SOFTWARE\1.3 OASIS\tools\oasis-status.ps1"
#   WannaRunner menjalankan: powershell -NoProfile -NonInteractive
#   -WindowStyle Hidden -File <ps1> (tanpa console di layar).
#
# OUTPUT (dua jalur, isinya sama):
#   1. stdout: SATU baris JSON ringkas (masuk result.log_tail,
#      maks 4000 karakter — JSON ini ~600 karakter).
#   2. File JSON di samping skrip (oasis-status.json) — dibaca Dev
#      runner tool "oasis_status" (dev_runner.py) untuk disimpan
#      jadi artifact. Satu-satunya tulis skrip ini.
#   Exit 0 walau Oasis TIDAK jalan ("tidak jalan" adalah hasil yang
#   sah, bukan error). Exit 1 hanya kalau pembacaan gagal.
#
# DEPLOY (langkah terpisah, perlu gas Mr Wan — via lap.sh scp):
#   copy -> D:\1. SOFTWARE\1.3 OASIS\tools\oasis-status.ps1
#   (folder tools/ dibuat saat deploy kalau belum ada).

param(
    # Override lokasi file JSON (default: oasis-status.json di samping skrip).
    [string]$OutFile = ""
)

$ErrorActionPreference = "Stop"

function Format-WibIso([datetime]$dt) {
    # "2026-12-18T16:35:00+07:00" — offset zona waktu lokal laptop.
    $off = [System.TimeZoneInfo]::Local.GetUtcOffset($dt)
    $sign = if ($off.Ticks -ge 0) { "+" } else { "-" }
    $abs = $off.Duration()
    return $dt.ToString("yyyy-MM-ddTHH:mm:ss") + $sign +
        $abs.Hours.ToString("00") + ":" + $abs.Minutes.ToString("00")
}

function Normalize-Version([string]$v) {
    # "0.1.56.0" -> "0.1.56" (buang segmen .0 di ujung, sisakan >= 2).
    if (-not $v) { return $null }
    $parts = $v.Split(".")
    while ($parts.Count -gt 2 -and $parts[-1] -eq "0") {
        $parts = $parts[0..($parts.Count - 2)]
    }
    return ($parts -join ".")
}

function Get-ExeVersion([string]$path) {
    try {
        if (-not $path -or -not (Test-Path -LiteralPath $path)) { return $null }
        $fv = [System.Diagnostics.FileVersionInfo]::GetVersionInfo($path).FileVersion
        return (Normalize-Version $fv)
    } catch { return $null }
}

try {
    $checked = Get-Date
    $installedDir = Join-Path $env:LOCALAPPDATA "Programs\Oasis"
    $installedExe = Join-Path $installedDir "Oasis.exe"
    $installedExists = Test-Path -LiteralPath $installedExe
    $installedVersion = Get-ExeVersion $installedExe

    # Semua proses bernama Oasis.exe (biasanya 0 atau 1).
    $procs = @(Get-CimInstance Win32_Process -Filter "Name='Oasis.exe'" -ErrorAction Stop)
    $chosen = $null
    if ($procs.Count -gt 0) {
        # Utamakan yang terinstal (bukan build dev di folder proyek).
        $chosen = $procs | Where-Object {
            $_.ExecutablePath -and
            $_.ExecutablePath.ToLower().StartsWith($installedDir.ToLower())
        } | Select-Object -First 1
        if (-not $chosen) { $chosen = $procs | Sort-Object ProcessId | Select-Object -First 1 }
    }

    $status = [ordered]@{
        running           = ($null -ne $chosen)
        process_name      = "Oasis"
        process_count     = $procs.Count
        pid               = $null
        exe_path          = $null
        version           = $null
        working_set_mb    = $null
        private_mb        = $null
        started_at        = $null
        uptime_sec        = $null
        checked_at        = (Format-WibIso $checked)
        installed_version = $installedVersion
        installed_exists  = $installedExists
        installed_path    = $installedExe
    }

    if ($chosen) {
        $started = [Management.ManagementDateTimeConverter]::ToDateTime($chosen.CreationDate)
        $status["pid"] = [int]$chosen.ProcessId
        $status["exe_path"] = $chosen.ExecutablePath
        $status["version"] = (Get-ExeVersion $chosen.ExecutablePath)
        $status["working_set_mb"] = [math]::Round($chosen.WorkingSetSize / 1MB, 1)
        $status["private_mb"] = [math]::Round($chosen.PrivatePageCount / 1MB, 1)
        $status["started_at"] = (Format-WibIso $started)
        $status["uptime_sec"] = [int](($checked - $started).TotalSeconds)
    }

    $json = ($status | ConvertTo-Json -Compress -Depth 3)

    if (-not $OutFile) {
        $OutFile = Join-Path $PSScriptRoot "oasis-status.json"
    }
    $parent = Split-Path -Parent $OutFile
    if ($parent -and -not (Test-Path -LiteralPath $parent)) {
        New-Item -ItemType Directory -Path $parent -Force | Out-Null
    }
    [System.IO.File]::WriteAllText($OutFile, $json,
        [System.Text.UTF8Encoding]::new($false))

    Write-Output $json
    exit 0
} catch {
    Write-Error ("oasis-status gagal: " + $_.Exception.Message)
    exit 1
}
