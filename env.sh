G=/opt/gradle/lib
KC=$(ls $G/kotlin-compiler-embeddable-*.jar $G/kotlin-stdlib-2*.jar $G/kotlin-script-runtime-*.jar $G/kotlin-reflect-*.jar $G/kotlin-daemon-embeddable-*.jar $G/kotlinx-coroutines-core-jvm-*.jar $G/annotations-*.jar $G/trove4j*.jar 2>/dev/null | tr '\n' ':')
STD=$(ls $G/kotlin-stdlib-2*.jar)
JSON=/usr/share/java/android-json.jar
AJAR=/home/claude/gh/sable/android-35/android.jar
unset JAVA_TOOL_OPTIONS _JAVA_OPTIONS
kc(){ java -Xmx1500m -cp "$KC" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -jvm-target 1.8 -Xlambdas=class -Xsam-conversions=class -Xstring-concat=inline -Xno-param-assertions -Xno-call-assertions "$@"; }
