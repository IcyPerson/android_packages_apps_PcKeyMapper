#!/bin/bash
# Compiles the app (core + Compose UI + accessibility service) on the host with the tree's Kotlin compiler and
# Compose plugin, against the prebuilt androidx jars and the framework and coroutines jars of a previous
# build. A quick check before a full build; it builds no APK.
#   tools/typecheck.sh [WORK_DIR]
# The framework jars come from out/soong/.intermediates, or from the directory in $KEYMAPPER_JARS (it holds
# framework.jar and kotlinx_coroutines.jar, copied from a machine that built the tree).
set -e
HERE=$(cd "$(dirname "$0")/.." && pwd)
TOP=${ANDROID_BUILD_TOP:-$(cd "$HERE/../../.." && pwd)}
WORK=${1:-$HERE/build/typecheck}
M=$TOP/prebuilts/sdk/current/androidx/m2repository/androidx
INTER=$TOP/out/soong/.intermediates
FRAMEWORK=$INTER/frameworks/base/framework-minus-apex/android_common/combined/framework.jar
COROUTINES=$INTER/external/kotlinx.coroutines/kotlinx_coroutines/linux_glibc_common/combined/kotlinx_coroutines.jar
if [ -n "$KEYMAPPER_JARS" ]; then
  FRAMEWORK=$KEYMAPPER_JARS/framework.jar
  COROUTINES=$KEYMAPPER_JARS/kotlinx_coroutines.jar
fi
rm -rf "$WORK" && mkdir -p "$WORK/libs" "$WORK/gen"

for a in $(cd "$M" && ls -d compose/*/* lifecycle/* activity/* savedstate/* navigationevent/* core/core \
           collection/collection-jvm annotation/annotation-jvm annotation/annotation-experimental); do
  v=$(ls "$M/$a" | sort -V | tail -1)
  for f in "$M/$a/$v"/*; do
    case "$f" in
      *sources*) ;;
      *.aar) unzip -p "$f" classes.jar > "$WORK/libs/$(echo "$a" | tr / _).jar" 2>/dev/null || true ;;
      *.jar) cp "$f" "$WORK/libs/" ;;
    esac
  done
done

# R with the string ids the code uses.
python3 - "$HERE/res/values/strings.xml" "$WORK/gen/R.kt" <<'PY'
import sys, xml.etree.ElementTree as ET
names = [e.get("name") for e in ET.parse(sys.argv[1]).getroot() if e.tag == "string"]
ids = "\n".join(f"        const val {n} = {i + 1}" for i, n in enumerate(names))
open(sys.argv[2], "w").write(f"package org.lineageos.pckeymapper\n\nobject R {{\n    object string {{\n{ids}\n    }}\n}}\n")
PY

CP=$(ls "$WORK"/libs/*.jar | tr '\n' ':')
CP=$CP$COROUTINES:$FRAMEWORK
KOTLINC=$TOP/external/kotlinc/bin/kotlinc
# core/ first, on its own, as Soong builds it (PcKeyMapperCore): the app then sees it as another module, so a
# smart cast on a core property that only works inside one module fails here too.
JAVA_OPTS="-Xmx1536m" nice -n 19 "$KOTLINC" -no-reflect -jvm-target 21 -module-name PcKeyMapperCore \
  -d "$WORK/core" "$HERE/core/src"
JAVA_OPTS="-Xmx1536m" nice -n 19 "$KOTLINC" -no-reflect -jvm-target 21 -module-name PcKeyMapper \
  -Xplugin="$TOP/external/kotlinc/lib/compose-compiler-plugin.jar" \
  -cp "$CP:$WORK/core" -d "$WORK/out" "$HERE/src" "$WORK/gen"
echo "typecheck: ok"
