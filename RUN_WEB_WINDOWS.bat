@echo off
setlocal
cd /d "%~dp0"
if not exist bin mkdir bin
if exist sources.txt del sources.txt
for /r src %%f in (*.java) do echo "%%f" >> sources.txt
javac -encoding UTF-8 -d bin @sources.txt
del sources.txt
if errorlevel 1 (
  echo Compile failed.
  pause
  exit /b 1
)
java -cp bin web.WebServer
