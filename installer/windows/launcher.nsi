Unicode true
!include "LogicLib.nsh"
!ifndef PAYLOAD
  !error "Specify /DPAYLOAD=<absolute payload dir>"
!endif
!ifndef HOST_PATH_SEP
  !define HOST_PATH_SEP "\"
!endif
Name "Chingu Umpire System"
OutFile "${PAYLOAD}${HOST_PATH_SEP}Chingu Umpire System.exe"
Icon "chingu.ico"
RequestExecutionLevel user
SilentInstall silent
AutoCloseWindow true
ShowInstDetails nevershow
VIProductVersion "0.1.0.0"
VIAddVersionKey /LANG=1033 "ProductName" "Chingu Umpire System"
VIAddVersionKey /LANG=1033 "FileDescription" "Chingu Umpire System"
VIAddVersionKey /LANG=1033 "FileVersion" "0.1.0"
VIAddVersionKey /LANG=1033 "LegalCopyright" "Chingu Umpire System"
Section
  ; Single running client or installer in the same Windows session. Keeps the lock while Java is running.
  System::Call 'kernel32::SetLastError(i 0)'
  System::Call 'kernel32::CreateMutexW(p 0, i 0, w "Local\ChinguUmpireSystemMaintenanceV1") p .r0 ?e'
  Pop $1
  ${If} $0 == 0
  ${OrIf} $1 == 183
    MessageBox MB_ICONINFORMATION|MB_OK "Программа уже запущена или выполняется установка."
    Quit
  ${EndIf}
  SetOutPath "$EXEDIR"
  ReadINIStr $2 "$EXEDIR\installation.ini" "installation" "mode"
  IfFileExists "$EXEDIR\runtime\bin\javaw.exe" +2
    Goto broken
  ${If} $2 == "full"
    IfFileExists "$EXEDIR\server\cus-server.jar" +2
      Goto broken
    IfFileExists "$EXEDIR\postgresql\bin\pg_ctl.exe" +2
      Goto broken
    ClearErrors
    ExecWait '"$EXEDIR\runtime\bin\javaw.exe" -Dfile.encoding=UTF-8 -Dcus.installation=full "-Dcus.server.jar=$EXEDIR\server\cus-server.jar" "-Dcus.postgres.home=$EXEDIR\postgresql" -cp "$EXEDIR\app\*" ru.cus.client.app.InstalledLauncher' $3
  ${ElseIf} $2 == "client"
    ClearErrors
    ExecWait '"$EXEDIR\runtime\bin\javaw.exe" -Dfile.encoding=UTF-8 -Dcus.installation=client -cp "$EXEDIR\app\*" ru.cus.client.app.InstalledLauncher' $3
  ${Else}
    Goto broken
  ${EndIf}
  IfErrors broken
  ${If} $3 != 0
    MessageBox MB_ICONSTOP|MB_OK "Программа завершилась с ошибкой ($3). Проверьте установку."
  ${EndIf}
  Goto done
  broken:
    MessageBox MB_ICONSTOP|MB_OK "Не удалось запустить Chingu Umpire System. Повторите установку."
  done:
  System::Call 'kernel32::CloseHandle(p r0)'
SectionEnd
