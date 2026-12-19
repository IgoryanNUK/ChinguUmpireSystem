Unicode true
!include "MUI2.nsh"
!include "LogicLib.nsh"
!include "x64.nsh"
!include "nsDialogs.nsh"
!include "FileFunc.nsh"
!ifndef PAYLOAD
  !error "Specify /DPAYLOAD=<absolute payload dir>"
!endif
!ifndef HOST_PATH_SEP
  !define HOST_PATH_SEP "\"
!endif
!ifndef OUTPUT
  !define OUTPUT "Chingu-Umpire-System-Setup-0.1.0-x64.exe"
!endif
!ifndef CH340_DRIVER_COMMAND
  !error "Compile setup.nsi through build.py to provide the driver installation command"
!endif
!define PRODUCT "Chingu Umpire System"
!define VERSION "0.1.0"
!define UNINSTALL_KEY "Software\Microsoft\Windows\CurrentVersion\Uninstall\ChinguUmpireSystem"
Name "${PRODUCT}"
OutFile "${OUTPUT}"
InstallDir "$LOCALAPPDATA\Programs\Chingu Umpire System"
RequestExecutionLevel user
SetCompressor /SOLID lzma
SetCompressorDictSize 32
ShowInstDetails show
ShowUninstDetails show
BrandingText "${PRODUCT}"
VIProductVersion "0.1.0.0"
VIAddVersionKey /LANG=1033 "ProductName" "${PRODUCT}"
VIAddVersionKey /LANG=1033 "FileDescription" "${PRODUCT} setup"
VIAddVersionKey /LANG=1033 "FileVersion" "${VERSION}"
VIAddVersionKey /LANG=1033 "LegalCopyright" "${PRODUCT}"

!define MUI_ICON "chingu.ico"
!define MUI_UNICON "chingu.ico"
!define MUI_WELCOMEFINISHPAGE_BITMAP "wizard.bmp"
!define MUI_ABORTWARNING
!define MUI_WELCOMEPAGE_TITLE "Установка Chingu Umpire System"
!define MUI_WELCOMEPAGE_TEXT "Мастер установит Chingu Umpire System для текущей учётной записи Windows.$\r$\n$\r$\nВсе компоненты уже включены в этот установщик. Подключение к интернету не требуется.$\r$\n$\r$\nДля обновления сначала остановите локальный сервер и закройте приложение."
!insertmacro MUI_PAGE_WELCOME
Page custom ModePage ModeLeave
!insertmacro MUI_PAGE_INSTFILES
!define MUI_FINISHPAGE_RUN
!define MUI_FINISHPAGE_RUN_TEXT "Запустить Chingu Umpire System"
!define MUI_FINISHPAGE_RUN_FUNCTION LaunchApp
!define MUI_FINISHPAGE_TEXT "Chingu Umpire System установлена. Для полной версии встроенная база данных подготовится при первом запуске сервера. Для подключения других компьютеров разрешите локальную сеть в настройках запуска сервера."
!insertmacro MUI_PAGE_FINISH
!insertmacro MUI_UNPAGE_CONFIRM
!insertmacro MUI_UNPAGE_INSTFILES
!insertmacro MUI_LANGUAGE "Russian"

Var Mode
Var FullRadio
Var ClientRadio
Var MutexHandle
Var Existing
Var GuardCode
Var DriverCode

!macro AcquireLock
  System::Call 'kernel32::SetLastError(i 0)'
  System::Call 'kernel32::CreateMutexW(p 0, i 0, w "Local\ChinguUmpireSystemMaintenanceV1") p .r0 ?e'
  Pop $1
  StrCpy $MutexHandle $0
  ${If} $0 == 0
  ${OrIf} $1 == 183
    MessageBox MB_ICONSTOP|MB_OK "Закройте Chingu Umpire System или другой мастер установки, затем повторите операцию."
    Abort
  ${EndIf}
!macroend

!macro GuardOld
  IfFileExists "$INSTDIR\installation.ini" 0 guard_done
  IfFileExists "$INSTDIR\runtime\bin\javaw.exe" 0 guard_broken
  IfFileExists "$INSTDIR\postgresql\bin\pg_ctl.exe" 0 guard_client
  ClearErrors
  ExecWait '"$INSTDIR\runtime\bin\javaw.exe" "-Dcus.postgres.home=$INSTDIR\postgresql" -cp "$INSTDIR\app\*" ru.cus.client.server.InstallerGuard' $GuardCode
  Goto guard_result
  guard_client:
    ClearErrors
  ExecWait '"$INSTDIR\runtime\bin\javaw.exe" -cp "$INSTDIR\app\*" ru.cus.client.server.InstallerGuard' $GuardCode
  guard_result:
    IfErrors guard_broken
    ${If} $GuardCode != 0
      MessageBox MB_ICONSTOP|MB_OK "Локальный сервер ещё работает или не удалось штатно остановить встроенную БД. Остановите сервер через приложение, закройте его и повторите операцию. Данные не удалены."
      Abort
    ${EndIf}
    Goto guard_done
  guard_broken:
    MessageBox MB_ICONSTOP|MB_OK "Не удалось проверить состояние предыдущей установки. Не удаляйте файлы базы данных. Закройте приложение и сервер."
    Abort
  guard_done:
!macroend

Function .onInit
  ${IfNot} ${RunningX64}
    MessageBox MB_ICONSTOP|MB_OK "Необходима 64-разрядная Windows 10 или Windows 11."
    Abort
  ${EndIf}
  SetRegView 64
  SetShellVarContext current
  StrCpy $INSTDIR "$LOCALAPPDATA\Programs\Chingu Umpire System"
  !insertmacro AcquireLock
  StrCpy $Mode "full"
  ReadINIStr $Existing "$INSTDIR\installation.ini" "installation" "mode"
  ${If} $Existing == "client"
    StrCpy $Mode "client"
  ${EndIf}
  ${GetParameters} $0
  ${GetOptions} $0 "/MODE=" $1
  ${If} $1 == "full"
  ${OrIf} $1 == "client"
    StrCpy $Mode $1
  ${EndIf}
  !insertmacro GuardOld
FunctionEnd

Function ModePage
  !insertmacro MUI_HEADER_TEXT "Тип установки" "Выберите, будет ли этот компьютер развёртывать локальный сервер."
  nsDialogs::Create 1018
  Pop $0
  ${If} $0 == error
    Abort
  ${EndIf}
  ${NSD_CreateRadioButton} 0 7u 100% 20u "Полная установка (клиент и сервер)"
  Pop $FullRadio
  ${NSD_CreateLabel} 15u 29u 95% 37u "Все функции приложения, локальный сервер и встроенная PostgreSQL. Подходит для компьютера, на котором проводится турнир."
  Pop $0
  ${NSD_CreateRadioButton} 0 75u 100% 20u "Клиентская установка"
  Pop $ClientRadio
  ${NSD_CreateLabel} 15u 97u 95% 32u "Все функции клиента. Подключение к существующему серверу, без его развёртывания на этом компьютере."
  Pop $0
  ${If} $Mode == "client"
    ${NSD_Check} $ClientRadio
  ${Else}
    ${NSD_Check} $FullRadio
  ${EndIf}
  nsDialogs::Show
FunctionEnd

Function ModeLeave
  ${NSD_GetState} $ClientRadio $0
  ${If} $0 == ${BST_CHECKED}
    StrCpy $Mode "client"
  ${Else}
    StrCpy $Mode "full"
  ${EndIf}
FunctionEnd

Function InstallCH340
  DetailPrint "Установка драйвера USB-SERIAL CH340/CH341..."
  System::Call 'kernel32::SetEnvironmentVariableW(w "CUS_DRIVER_INF", w "$INSTDIR\drivers\ch340\CH341SER.INF") i.r0'
  ${If} $0 == 0
    Goto driver_failed
  ${EndIf}
  ClearErrors
  ExecWait '"$WINDIR\Sysnative\WindowsPowerShell\v1.0\powershell.exe" -NoLogo -NoProfile -NonInteractive -WindowStyle Hidden -EncodedCommand ${CH340_DRIVER_COMMAND}' $DriverCode
  IfErrors driver_failed
  ${If} $DriverCode == 0
    DetailPrint "Драйвер CH340/CH341 добавлен в Windows."
  ${ElseIf} $DriverCode == 3010
    DetailPrint "Для завершения установки драйвера перезагрузите Windows."
    MessageBox MB_ICONINFORMATION|MB_OK "Для завершения установки драйвера CH340/CH341 необходима перезагрузка Windows. Перезагрузите компьютер после завершения установки." /SD IDOK
  ${Else}
    Goto driver_failed
  ${EndIf}
  Goto driver_done
  driver_failed:
    DetailPrint "Не удалось установить драйвер CH340/CH341."
    MessageBox MB_ICONEXCLAMATION|MB_OK "Программа установлена, но не удалось установить драйвер CH340/CH341. Разрешите установку драйвера с правами администратора при повторном запуске установщика." /SD IDOK
  driver_done:
    System::Call 'kernel32::SetEnvironmentVariableW(w "CUS_DRIVER_INF", p 0) i.r0'
FunctionEnd

Section "Chingu Umpire System"
  SetOutPath "$INSTDIR"
  ; Only binary subdirectories in the fixed application location are replaced.
  ; The database directory lives separately in LOCALAPPDATA, and user settings in Java preferences.
  RMDir /r "$INSTDIR\app"
  RMDir /r "$INSTDIR\runtime"
  RMDir /r "$INSTDIR\server"
  RMDir /r "$INSTDIR\postgresql"
  RMDir /r "$INSTDIR\drivers"
  IfFileExists "$INSTDIR\app\*.*" install_locked
  IfFileExists "$INSTDIR\runtime\*.*" install_locked
  IfFileExists "$INSTDIR\server\*.*" install_locked
  IfFileExists "$INSTDIR\postgresql\*.*" install_locked
  IfFileExists "$INSTDIR\drivers\*.*" install_locked
  ClearErrors
  SetOverwrite on
  File "${PAYLOAD}${HOST_PATH_SEP}Chingu Umpire System.exe"
  SetOutPath "$INSTDIR\app"
  File /r "${PAYLOAD}${HOST_PATH_SEP}app${HOST_PATH_SEP}*"
  SetOutPath "$INSTDIR\runtime"
  File /r "${PAYLOAD}${HOST_PATH_SEP}runtime${HOST_PATH_SEP}*"
  ${If} $Mode == "full"
    SetOutPath "$INSTDIR\server"
    File /r "${PAYLOAD}${HOST_PATH_SEP}server${HOST_PATH_SEP}*"
    SetOutPath "$INSTDIR\postgresql"
    File /r "${PAYLOAD}${HOST_PATH_SEP}postgresql${HOST_PATH_SEP}*"
  ${EndIf}
  SetOutPath "$INSTDIR\drivers\ch340"
  File /r "${PAYLOAD}${HOST_PATH_SEP}drivers${HOST_PATH_SEP}ch340${HOST_PATH_SEP}*"
  IfErrors install_failed
  SetOutPath "$INSTDIR"
  WriteINIStr "$INSTDIR\installation.ini" "installation" "mode" "$Mode"
  WriteUninstaller "$INSTDIR\Uninstall.exe"
  CreateDirectory "$SMPROGRAMS\Chingu Umpire System"
  CreateShortCut "$SMPROGRAMS\Chingu Umpire System\Chingu Umpire System.lnk" "$INSTDIR\Chingu Umpire System.exe"
  CreateShortCut "$DESKTOP\Chingu Umpire System.lnk" "$INSTDIR\Chingu Umpire System.exe"
  WriteRegStr HKCU "${UNINSTALL_KEY}" "DisplayName" "${PRODUCT}"
  WriteRegStr HKCU "${UNINSTALL_KEY}" "DisplayVersion" "${VERSION}"
  WriteRegStr HKCU "${UNINSTALL_KEY}" "Publisher" "Chingu Umpire System"
  WriteRegStr HKCU "${UNINSTALL_KEY}" "InstallLocation" "$INSTDIR"
  WriteRegStr HKCU "${UNINSTALL_KEY}" "DisplayIcon" "$INSTDIR\Chingu Umpire System.exe"
  WriteRegStr HKCU "${UNINSTALL_KEY}" "UninstallString" '"$INSTDIR\Uninstall.exe"'
  WriteRegDWORD HKCU "${UNINSTALL_KEY}" "NoModify" 1
  WriteRegDWORD HKCU "${UNINSTALL_KEY}" "NoRepair" 1
  Call InstallCH340
  Goto install_done
  install_locked:
    MessageBox MB_ICONSTOP|MB_OK "Файлы программы заняты. Закройте приложение и остановите сервер. Данные БД не затронуты."
    Abort
  install_failed:
    MessageBox MB_ICONSTOP|MB_OK "Не удалось записать файлы программы. Проверьте свободное место и повторите установку."
    Abort
  install_done:
SectionEnd

Function LaunchApp
  System::Call 'kernel32::CloseHandle(p $MutexHandle)'
  StrCpy $MutexHandle 0
  Exec '"$INSTDIR\Chingu Umpire System.exe"'
FunctionEnd

Function un.onInit
  SetRegView 64
  SetShellVarContext current
  !insertmacro AcquireLock
  !insertmacro GuardOld
FunctionEnd

Section "Uninstall"
  Delete "$DESKTOP\Chingu Umpire System.lnk"
  Delete "$SMPROGRAMS\Chingu Umpire System\Chingu Umpire System.lnk"
  RMDir "$SMPROGRAMS\Chingu Umpire System"
  RMDir /r "$INSTDIR\app"
  RMDir /r "$INSTDIR\runtime"
  RMDir /r "$INSTDIR\server"
  RMDir /r "$INSTDIR\postgresql"
  RMDir /r "$INSTDIR\drivers"
  Delete "$INSTDIR\installation.ini"
  Delete "$INSTDIR\Chingu Umpire System.exe"
  Delete "$INSTDIR\Uninstall.exe"
  RMDir "$INSTDIR"
  DeleteRegKey HKCU "${UNINSTALL_KEY}"
  ; Never delete LOCALAPPDATA\Chingu Umpire System or .chingu.
  MessageBox MB_ICONINFORMATION|MB_OK "Программа удалена. Данные соревнований и пользовательские настройки сохранены." /SD IDOK
SectionEnd
