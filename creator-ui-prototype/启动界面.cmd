@echo off
setlocal
chcp 65001 >nul
title Reality UI - Log Window
set "RF_UI_NODE="
if exist "%~dp0runtime\node.exe" set "RF_UI_NODE=%~dp0runtime\node.exe"
if defined RF_UI_NODE goto ready
if exist "%USERPROFILE%\.cache\codex-runtimes\codex-primary-runtime\dependencies\node\bin\node.exe" set "RF_UI_NODE=%USERPROFILE%\.cache\codex-runtimes\codex-primary-runtime\dependencies\node\bin\node.exe"
if defined RF_UI_NODE goto ready
where node.exe >nul 2>&1
if not errorlevel 1 set "RF_UI_NODE=node.exe"
if defined RF_UI_NODE goto ready
echo Node.js was not found. You can open index.html directly instead.
pause
exit /b 1
:ready
"%RF_UI_NODE%" "%~dp0start-ui.cjs"
set "RF_UI_EXIT=%errorlevel%"
if not "%RF_UI_EXIT%"=="0" pause
exit /b %RF_UI_EXIT%
