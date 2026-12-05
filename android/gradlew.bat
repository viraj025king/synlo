@echo off
setlocal
set "WRAPPER_JAR=%~dp0gradle\wrapper\gradle-wrapper.jar"
if not exist "%WRAPPER_JAR%" (
    powershell -NoProfile -Command "Invoke-WebRequest -Uri 'https://raw.githubusercontent.com/gradle/gradle/v8.9.0/gradle/wrapper/gradle-wrapper.jar' -OutFile '%WRAPPER_JAR%'"
)
java -classpath "%WRAPPER_JAR%" org.gradle.wrapper.GradleWrapperMain %*
