; Wanna (Qt WebEngine) — installer NSIS per-user.
; Kontrak updater sama dengan versi Tauri/Electron: install diam /S ke
; %LOCALAPPDATA%\Programs\Wanna, exe "Wanna.exe", data di
; %APPDATA%\id.wannatalk tidak disentuh, app dibuka lagi sesudah /S.
; Payload = folder deploy hasil windeployqt (DLL Qt + QtWebEngineProcess
; + resources/locales + frontend). DLL Qt terpisah (dynamic linking)
; supaya patuh LGPL: pengguna bisa mengganti DLL Qt-nya.

Unicode True
RequestExecutionLevel user
Name "Wanna"
OutFile "Wanna-Setup-1.0.57.exe"
InstallDir "$LOCALAPPDATA\Programs\Wanna"
SetCompressor /SOLID lzma

!define MUI_ICON "..\src\wanna.ico"
!define MUI_UNICON "..\src\wanna.ico"
!include "MUI2.nsh"
!include "LogicLib.nsh"
!insertmacro MUI_PAGE_DIRECTORY
!insertmacro MUI_PAGE_INSTFILES
!insertmacro MUI_LANGUAGE "Indonesian"

Section "Install"
  ; Tutup app lama (Tauri/Qt) sebelum menimpa file.
  nsExec::ExecToLog 'taskkill /IM "Wanna.exe" /F'
  Sleep 800
  SetOutPath "$INSTDIR"
  ; Bersihkan payload lama supaya sisa Tauri/Electron tidak nyangkut.
  RMDir /r "$INSTDIR\frontend"
  File /r "..\deploy\*"
  CreateShortcut "$DESKTOP\Wanna.lnk" "$INSTDIR\Wanna.exe" "" "$INSTDIR\Wanna.exe" 0
  CreateDirectory "$SMPROGRAMS\Wanna"
  CreateShortcut "$SMPROGRAMS\Wanna\Wanna.lnk" "$INSTDIR\Wanna.exe" "" "$INSTDIR\Wanna.exe" 0
  WriteUninstaller "$INSTDIR\uninstall.exe"
  WriteRegStr HKCU "Software\Microsoft\Windows\CurrentVersion\Uninstall\Wanna" \
    "DisplayName" "Wanna"
  WriteRegStr HKCU "Software\Microsoft\Windows\CurrentVersion\Uninstall\Wanna" \
    "DisplayIcon" "$INSTDIR\Wanna.exe,0"
  WriteRegStr HKCU "Software\Microsoft\Windows\CurrentVersion\Uninstall\Wanna" \
    "UninstallString" "$INSTDIR\uninstall.exe"
  WriteRegStr HKCU "Software\Microsoft\Windows\CurrentVersion\Uninstall\Wanna" \
    "DisplayVersion" "1.0.57"
  ; Segarkan cache ikon shell: exe di path yang sama bisa tetap
  ; tampil ikon generik lama di Explorer/taskbar/shortcut.
  ; SHCNE_ASSOCCHANGED (0x08000000) + SHCNF_IDLIST (0).
  ; Pin taskbar pengguna tidak disentuh.
  System::Call 'shell32::SHChangeNotify(i 0x08000000, i 0, i 0, i 0)'
  ; Mode diam (updater): buka app lagi sendiri.
  ${If} ${Silent}
    Exec '"$INSTDIR\Wanna.exe"'
  ${EndIf}
SectionEnd

Section "Uninstall"
  nsExec::ExecToLog 'taskkill /IM "Wanna.exe" /F'
  RMDir /r "$INSTDIR"
  Delete "$DESKTOP\Wanna.lnk"
  RMDir /r "$SMPROGRAMS\Wanna"
  DeleteRegKey HKCU "Software\Microsoft\Windows\CurrentVersion\Uninstall\Wanna"
  ; Data pengguna (%APPDATA%\id.wannatalk) sengaja tidak dihapus.
SectionEnd
