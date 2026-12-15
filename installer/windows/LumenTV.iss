; Lumen TV for Windows: installs the app (PyInstaller one-folder build in dist\LumenTV) for the current user,
; with Start menu and optional desktop shortcuts and an uninstaller. No administrator rights needed.
; Built by the release workflow:  iscc /DAppVersion=1.2.3 windows\LumenTV.iss
; The app updates itself by downloading the next LumenTV-Setup-Windows.exe and running it with /SILENT.

#ifndef AppVersion
  #define AppVersion "0.0.0"
#endif

[Setup]
AppId={{6F3C2A9E-4B1D-4E7A-9C55-2D8B7A1E5F30}
AppName=Lumen TV
AppVersion={#AppVersion}
AppVerName=Lumen TV {#AppVersion}
AppPublisher=LINXKLAWYT
AppPublisherURL=https://linxklawyt.github.io/lumen-tv/
AppSupportURL=https://github.com/LINXKLAWYT/lumen-tv/issues
AppUpdatesURL=https://github.com/LINXKLAWYT/lumen-tv/releases
DefaultDirName={localappdata}\Programs\Lumen TV
DefaultGroupName=Lumen TV
DisableProgramGroupPage=yes
DisableDirPage=yes
PrivilegesRequired=lowest
OutputDir=..\dist
OutputBaseFilename=LumenTV-Setup-Windows
SetupIconFile=..\lumentv\data\icon\lumentv.ico
UninstallDisplayIcon={app}\LumenTV.exe
UninstallDisplayName=Lumen TV
WizardStyle=modern
Compression=lzma2/ultra64
SolidCompression=yes
CloseApplications=yes
RestartApplications=no
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
VersionInfoVersion={#AppVersion}
VersionInfoCompany=LINXKLAWYT
VersionInfoDescription=Lumen TV Setup
VersionInfoProductName=Lumen TV

[Languages]
Name: "es"; MessagesFile: "compiler:Languages\Spanish.isl"
Name: "en"; MessagesFile: "compiler:Default.isl"

[Tasks]
Name: "desktopicon"; Description: "{cm:CreateDesktopIcon}"; GroupDescription: "{cm:AdditionalIcons}"

[Files]
Source: "..\dist\LumenTV\*"; DestDir: "{app}"; Flags: ignoreversion recursesubdirs createallsubdirs

[InstallDelete]
; A new version replaces the old files completely, so nothing stale from a previous build is left behind.
Type: filesandordirs; Name: "{app}\_internal"

[Icons]
Name: "{autoprograms}\Lumen TV"; Filename: "{app}\LumenTV.exe"
Name: "{autodesktop}\Lumen TV"; Filename: "{app}\LumenTV.exe"; Tasks: desktopicon

[Run]
; Also after a silent update (no skipifsilent), so the new version opens by itself.
Filename: "{app}\LumenTV.exe"; Description: "{cm:LaunchProgram,Lumen TV}"; Flags: nowait postinstall
