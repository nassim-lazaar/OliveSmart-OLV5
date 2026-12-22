@echo off
setlocal EnableExtensions
set "MVN_HOME=%USERPROFILE%\.m2\wrapper\dists\apache-maven-3.9.9"
set "MVN_BIN=%MVN_HOME%\apache-maven-3.9.9\bin\mvn.cmd"
set "DIST_URL=https://repo.maven.apache.org/maven2/org/apache/maven/apache-maven/3.9.9/apache-maven-3.9.9-bin.zip"

if not exist "%MVN_BIN%" (
    if not exist "%MVN_HOME%" mkdir "%MVN_HOME%"
    echo Downloading Maven 3.9.9 from %DIST_URL% ...
    powershell -NoProfile -Command "Invoke-WebRequest -Uri '%DIST_URL%' -OutFile '%MVN_HOME%\maven.zip' -UseBasicParsing; Expand-Archive -Path '%MVN_HOME%\maven.zip' -DestinationPath '%MVN_HOME%' -Force; Remove-Item '%MVN_HOME%\maven.zip' -Force"
    if errorlevel 1 exit /b 1
)

call "%MVN_BIN%" %*
exit /b %ERRORLEVEL%
