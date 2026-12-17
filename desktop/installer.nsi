Unicode true
RequestExecutionLevel user
Name "Calium PC"
OutFile "${OUTPUT}"
InstallDir "$LOCALAPPDATA\Programs\Calium PC"
!define REGKEY "Software\Microsoft\Windows\CurrentVersion\Uninstall\CaliumPC"
Page instfiles
UninstPage uninstConfirm
UninstPage instfiles

Section
  SetOutPath "$INSTDIR"
  File /r "${SOURCE}\*"
  WriteUninstaller "$INSTDIR\Uninstall.exe"
  CreateShortcut "$SMPROGRAMS\Calium PC.lnk" "$INSTDIR\Calium.exe"
  WriteRegStr HKCU "${REGKEY}" "DisplayName" "Calium PC"
  WriteRegStr HKCU "${REGKEY}" "DisplayVersion" "${VERSION}"
  WriteRegStr HKCU "${REGKEY}" "DisplayIcon" "$INSTDIR\Calium.exe"
  WriteRegStr HKCU "${REGKEY}" "UninstallString" '"$INSTDIR\Uninstall.exe"'
SectionEnd

Section "Uninstall"
  Delete "$SMPROGRAMS\Calium PC.lnk"
  DeleteRegKey HKCU "${REGKEY}"
  !include "${CLEANUP}"
  Delete "$INSTDIR\Uninstall.exe"
  RMDir "$INSTDIR"
SectionEnd
