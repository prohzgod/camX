adb shell wm size 786x1702; adb shell wm density 320
./gradlew --continue :effects:connectedDebugAndroidTest :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.notused=1
mkdir keep; adb pull /data/local/tmp/keep/. keep
for f in keep/*; do echo "KEEP $(basename $f) $(base64 -w0 $f) END"; done
