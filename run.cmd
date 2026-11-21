@echo off
chcp 1251 >nul
pushd "%~dp0"
java -Dfinance.console.charset=windows-1251 -jar "target\finance-manager-1.0.0.jar" %*
set "exitCode=%errorlevel%"
popd
exit /b %exitCode%