$ErrorActionPreference = 'Stop'
Push-Location $PSScriptRoot
try {
& .\build.cmd
if ($LASTEXITCODE) { throw 'App build failed' }
$out = (New-Item -ItemType Directory -Force ../Releases/1.3.1).FullName
$temp = (New-Item -ItemType Directory -Force ../build/WinPackage).FullName
$exe = (Resolve-Path StreamController.exe).Path
Copy-Item $exe "$out/StreamController-Windows-Portable-1.3.1.exe" -Force
Copy-Item $exe "$temp/ControllerExe" -Force
$msi = "$temp/StreamController.msi"
Push-Location $temp
try { & makecab.exe /D CompressionType=MSZIP ControllerExe data.cab
 if ($LASTEXITCODE) { throw 'Cabinet creation failed' }
} finally { Pop-Location }
$installer = New-Object -ComObject WindowsInstaller.Installer
function Invoke-Msi($obj, $name, [object[]]$params) {
 $obj.GetType().InvokeMember($name,'InvokeMethod',$null,$obj,$params)
}
function Set-Msi($obj,$name,[object[]]$params) {
 $obj.GetType().InvokeMember($name,'SetProperty',$null,$obj,$params)
}
$db = Invoke-Msi $installer OpenDatabase @($msi,3)
function Sql([string]$query, $record=$null) {
 try {
  $view = Invoke-Msi $db OpenView @($query)
  if ($record) { Invoke-Msi $view Execute @($record) } else { Invoke-Msi $view Execute @() }
  Invoke-Msi $view Close @()
 } catch { throw "$query - $_" }
}
function Table($name,$fields,$keys) {
 $fieldList = ($fields.Split(',') | ForEach-Object { $_ -replace '^([A-Za-z_]+) ', '`$1` ' }) -join ','
 Sql ('CREATE TABLE `'+$name+'` ('+$fieldList+' PRIMARY KEY `'+$keys+'`)')
}
function Row($name,$columns,$data) {
 $columns = ($columns.Split(',') | ForEach-Object { '`'+$_+'`' }) -join ','
 $values = ($data | ForEach-Object { if ($_ -is [int]) { "$_" } else { "'$_'" } }) -join ','
 Sql ('INSERT INTO `'+$name+'` ('+$columns+') VALUES ('+$values+')')
}
Table Property 'Property CHAR(72) NOT NULL,Value CHAR(0) NOT NULL' Property
Table Directory 'Directory CHAR(72) NOT NULL,Directory_Parent CHAR(72),DefaultDir CHAR(255) NOT NULL' Directory
Table Component 'Component CHAR(72) NOT NULL,ComponentId CHAR(38),Directory_ CHAR(72) NOT NULL,Attributes SHORT NOT NULL,Condition CHAR(255),KeyPath CHAR(72)' Component
Table Feature 'Feature CHAR(38) NOT NULL,Feature_Parent CHAR(38),Title CHAR(64),Description CHAR(255),Display SHORT,Level SHORT NOT NULL,Directory_ CHAR(72),Attributes SHORT NOT NULL' Feature
Table FeatureComponents 'Feature_ CHAR(38) NOT NULL,Component_ CHAR(72) NOT NULL' 'Feature_`,`Component_'
Table File 'File CHAR(72) NOT NULL,Component_ CHAR(72) NOT NULL,FileName CHAR(255) NOT NULL,FileSize LONG NOT NULL,Version CHAR(72),Language CHAR(20),Attributes SHORT,Sequence SHORT NOT NULL' File
Table Media 'DiskId SHORT NOT NULL,LastSequence SHORT NOT NULL,DiskPrompt CHAR(64),Cabinet CHAR(255),VolumeLabel CHAR(32),Source CHAR(72)' DiskId
Table Registry 'Registry CHAR(72) NOT NULL,Root SHORT NOT NULL,Key CHAR(255) NOT NULL,Name CHAR(255),Value CHAR(0),Component_ CHAR(72) NOT NULL' Registry
Table Shortcut 'Shortcut CHAR(72) NOT NULL,Directory_ CHAR(72) NOT NULL,Name CHAR(128) NOT NULL,Component_ CHAR(72) NOT NULL,Target CHAR(72) NOT NULL,Arguments CHAR(255),Description CHAR(255),Hotkey SHORT,Icon_ CHAR(72),IconIndex SHORT,ShowCmd SHORT,WkDir CHAR(72)' Shortcut
Table InstallExecuteSequence 'Action CHAR(72) NOT NULL,Condition CHAR(255),Sequence SHORT' Action
Table AdminExecuteSequence 'Action CHAR(72) NOT NULL,Condition CHAR(255),Sequence SHORT' Action
$i=0
foreach ($action in 'CostInitialize FileCost CostFinalize InstallValidate InstallInitialize InstallAdminPackage InstallFiles InstallFinalize'.Split(' ')) { $i+=100; Row AdminExecuteSequence 'Action,Sequence' @($action,$i) }
Table InstallUISequence 'Action CHAR(72) NOT NULL,Condition CHAR(255),Sequence SHORT' Action
$properties=@{ProductCode='{C9BF1337-EF27-4578-9067-358476755526}';UpgradeCode='{01B00098-60A7-477F-9DFA-7ABAD08CB147}';ProductLanguage='1033';ProductName='Stream Controller';ProductVersion='1.3.1';Manufacturer='Stream Controller';INSTALLLEVEL='1';ARPNOMODIFY='1';DefaultUIFont='DlgFont8'}
Table Upgrade 'UpgradeCode CHAR(38) NOT NULL,VersionMin CHAR(20),VersionMax CHAR(20),Language CHAR(255),Attributes LONG NOT NULL,Remove CHAR(255),ActionProperty CHAR(72) NOT NULL' 'UpgradeCode`,`VersionMin`,`VersionMax`,`Language`,`Attributes'
Row Upgrade 'UpgradeCode,VersionMin,VersionMax,Attributes,ActionProperty' @($properties.UpgradeCode,'1.0.0',$properties.ProductVersion,256,'OLDPRODUCTS')
Row Property 'Property,Value' @('SecureCustomProperties','OLDPRODUCTS')
Row InstallUISequence 'Action,Sequence' @('FindRelatedProducts',100)
foreach($p in $properties.GetEnumerator()){Row Property 'Property,Value' @($p.Key,$p.Value)}
Row Directory 'Directory,DefaultDir' @('TARGETDIR','SourceDir')
Row Directory 'Directory,Directory_Parent,DefaultDir' @('LocalAppDataFolder','TARGETDIR','.')
Row Directory 'Directory,Directory_Parent,DefaultDir' @('ProgramMenuFolder','TARGETDIR','.')
Row Directory 'Directory,Directory_Parent,DefaultDir' @('AppPrograms','LocalAppDataFolder','Programs')
Row Directory 'Directory,Directory_Parent,DefaultDir' @('INSTALLDIR','AppPrograms','STRCTRL|StreamController')
Row Component 'Component,ComponentId,Directory_,Attributes,KeyPath' @('Core','{751CC80C-A31C-4778-896B-189219B4C92B}','INSTALLDIR',4,'Installed')
Row Registry 'Registry,Root,Key,Name,Value,Component_' @('Installed',1,'Software\StreamController','Version','1.3.1','Core')
Row Feature 'Feature,Title,Level,Attributes' @('App','Stream Controller',1,0)
Row FeatureComponents 'Feature_,Component_' @('App','Core')
Row File 'File,Component_,FileName,FileSize,Attributes,Sequence' @('ControllerExe','Core','STRCTRL.EXE|StreamController.exe',[int](Get-Item $exe).Length,512,1)
Row Media 'DiskId,LastSequence,Cabinet' @(1,1,'#data.cab')
Row Shortcut 'Shortcut,Directory_,Name,Component_,Target,WkDir' @('Launch','ProgramMenuFolder','STRCTRL|Stream Controller','Core','[#ControllerExe]','INSTALLDIR')
$sequence = 'FindRelatedProducts CostInitialize FileCost CostFinalize InstallValidate RemoveExistingProducts InstallInitialize ProcessComponents UnpublishFeatures RemoveShortcuts RemoveRegistryValues RemoveFiles InstallFiles CreateShortcuts WriteRegistryValues RegisterUser RegisterProduct PublishFeatures PublishProduct InstallFinalize'
$i=0
foreach ($action in $sequence.Split(' ')) { $i+=100; Row InstallExecuteSequence 'Action,Sequence' @($action,$i) }
Row InstallUISequence 'Action,Sequence' @('ExecuteAction',1300)
$rec=Invoke-Msi $installer CreateRecord @(2)
Set-Msi $rec StringData @(1,'data.cab')
Invoke-Msi $rec SetStream @(2,"$temp\data.cab")
Sql 'INSERT INTO `_Streams` (`Name`,`Data`) VALUES (?,?)' $rec
$si=$db.GetType().InvokeMember('SummaryInformation','GetProperty',$null,$db,@(20))
foreach($entry in @{2='Installation Database';3='Stream Controller';4='Stream Controller';7='Intel;1033';9=([guid]::NewGuid().ToString('B').ToUpper());14=200;15=10}.GetEnumerator()){Set-Msi $si Property @($entry.Key,$entry.Value)}
Invoke-Msi $si Persist @()
Invoke-Msi $db Commit @()
[void][Runtime.InteropServices.Marshal]::FinalReleaseComObject($si)
[void][Runtime.InteropServices.Marshal]::FinalReleaseComObject($db)
[GC]::Collect()
[GC]::WaitForPendingFinalizers()
Copy-Item $msi "$out\StreamController-Windows-1.3.1.msi" -Force

$package="$out\StreamController-Windows-1.3.1.msi"
$setup="$out\StreamController-Windows-Setup-1.3.1.exe"
$source=[IO.File]::ReadAllText((Resolve-Path Setup.cs).Path).Replace("MSI_HASH",(Get-FileHash $package).Hash)
[IO.File]::WriteAllText("$temp\Setup.cs",$source)
& "$env:WINDIR\Microsoft.NET\Framework64\v4.0.30319\csc.exe" /nologo /target:winexe /win32icon:StreamController.ico /r:System.Windows.Forms.dll "/resource:$package,StreamController.msi" "/out:$setup" "$temp\Setup.cs"
if ($LASTEXITCODE) {throw 'Setup build failed'}
$test=Start-Process -FilePath $setup -ArgumentList '--verify' -Wait -PassThru
if ($test.ExitCode) {throw 'Embedded installer verification failed'}
Write-Output 'Setup payload verified.'
} finally { Pop-Location }
