@echo off
setlocal
cd /d "%~dp0"
set "FX=%SystemRoot%\Microsoft.NET\Framework64\v4.0.30319"
if not exist "%FX%\csc.exe" set "FX=%SystemRoot%\Microsoft.NET\Framework\v4.0.30319"
"%FX%\csc.exe" /nologo /target:winexe /win32icon:StreamController.ico /resource:StreamLogo.png,StreamLogo.png /resource:StreamController.ico,StreamController.ico /optimize+ /out:StreamController.exe /resource:Controller.xaml,Controller.xaml /r:"%FX%\WPF\PresentationCore.dll" /r:"%FX%\WPF\PresentationFramework.dll" /r:"%FX%\WPF\WindowsBase.dll" /r:"%FX%\System.Xaml.dll" /r:System.Net.Http.dll /r:System.Web.Extensions.dll /r:System.Security.dll Controller.cs Receiver.cs TvRemote.cs MouseConnection.cs MouseMode.cs
exit /b %errorlevel%
