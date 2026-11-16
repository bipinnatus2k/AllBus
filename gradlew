#!/usr/bin/env sh
# 简化版 gradlew:仓库内原脚本损坏(行被截断),此处以 wrapper jar 直接委托。
# 行为等价:所有参数透传给 GradleWrapperMain。
set -e
APP_HOME=$(cd "$(dirname "$0")" && pwd -P)
CLASSPATH="$APP_HOME/gradle/wrapper/gradle-wrapper.jar"
if [ -n "$JAVA_HOME" ]; then
    JAVACMD="$JAVA_HOME/bin/java"
else
    JAVACMD=java
fi
exec "$JAVACMD" -classpath "$CLASSPATH" org.gradle.wrapper.GradleWrapperMain "$@"
