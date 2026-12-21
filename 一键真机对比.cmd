@echo off
chcp 65001 >nul
cd /d "%~dp0"
python -X utf8 benchmark\scripts\live_comparison.py
if errorlevel 1 echo 测试未完成，请确认手机已解锁、USB 调试已连接、新版和配套测试包均已安装。
pause
