#!/usr/bin/env bash
# Grep gate for RuneLite Plugin Hub rules. Exits 1 if a forbidden pattern is found in src/main.
# Run from the plugin root: bash tools/compliance_check.sh
cd "$(dirname "$0")/.." || exit 2
patterns=(
  'Thread\.sleep'
  'HttpURLConnection'
  'java\.net\.http'
  'org\.apache\.http'
  'java\.awt\.Robot'
  'KeyboardFocusManager'
  'java\.io\.(File|FileReader|FileWriter|FileInputStream|FileOutputStream)\b'
  'java\.awt\.Desktop'
  'Runtime\.getRuntime'
  'ProcessBuilder'
  'Class\.forName'
  'getDeclared(Field|Method|Constructor)'
  'setAccessible'
  'sun\.misc\.Unsafe'
  'ObjectInputStream|ObjectOutputStream'
  'menuAction|invokeMenuAction'
  'runScript'
  'ChatboxTextInput'
  'new ([a-z.]+\.)?(Gson|GsonBuilder|OkHttpClient)(\.Builder)?\('
  'java\.nio\.file\.(Files|Paths)|\bFiles\.|\bPaths\.get|RandomAccessFile'
  'System\.(getenv|load|loadLibrary)|java\.lang\.(Runtime|management|reflect)|com\.sun\.jna'
  '\.interrupt\('
  'hopToWorld|setCanSendPackets|Filepath\.Unchecked'
  'LinkBrowser\.open\('
  'com\.example|ExamplePlugin|ExampleConfig'
)
fail=0
for p in "${patterns[@]}"; do
  hits=$(grep -rnE "$p" src/main --include=*.java | grep -vE '^\S+:[0-9]+:\s*(//|\*|/\*)')
  if [ -n "$hits" ]; then
    echo "FORBIDDEN /$p/:"; echo "$hits"; fail=1
  fi
done
[ -e src/main/resources/META-INF/services/net.runelite.client.plugins.Plugin ] && { echo "FORBIDDEN: META-INF Plugin service file"; fail=1; }
grep -qE 'release\.set\(11\)|release = 11|VERSION_11' build.gradle || { echo "CHECK: build.gradle should target Java 11"; fail=1; }
[ $fail -eq 0 ] && echo "compliance check: clean"
exit $fail
