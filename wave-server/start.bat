@echo off
chcp 65001 >nul
cd /d %~dp0
if not exist .venv (
    echo Создаю окружение Python...
    python -m venv .venv
)
call .venv\Scripts\activate
pip install -r requirements.txt -q
python run.py
pause
