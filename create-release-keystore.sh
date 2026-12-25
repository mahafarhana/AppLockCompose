#!/usr/bin/env bash
set -euo pipefail

KEYSTORE_PATH="app/applock-release.jks"
KEY_ALIAS="applock-upload"

if [ -f "$KEYSTORE_PATH" ]; then
  echo "Keystore already exists at $KEYSTORE_PATH"
  exit 1
fi

KEYTOOL_BIN="keytool"
if ! command -v keytool >/dev/null 2>&1; then
  if [ -x "/Applications/Android Studio.app/Contents/jbr/Contents/Home/bin/keytool" ]; then
    KEYTOOL_BIN="/Applications/Android Studio.app/Contents/jbr/Contents/Home/bin/keytool"
  elif [ -n "${JAVA_HOME:-}" ] && [ -x "$JAVA_HOME/bin/keytool" ]; then
    KEYTOOL_BIN="$JAVA_HOME/bin/keytool"
  else
    echo "Error: keytool not found. Install JDK or generate via Android Studio -> Build -> Generate Signed App Bundle."
    exit 1
  fi
fi

PASS=$(LC_ALL=C tr -dc 'A-Za-z0-9' </dev/urandom | head -c 20 || true)
if [ -z "$PASS" ]; then
  PASS=$(openssl rand -hex 12)
fi

"$KEYTOOL_BIN" -genkeypair -v \
  -keystore "$KEYSTORE_PATH" \
  -alias "$KEY_ALIAS" \
  -keyalg RSA \
  -keysize 2048 \
  -validity 10000 \
  -storepass "$PASS" \
  -keypass "$PASS" \
  -dname "CN=AppLock, OU=Mobile, O=Developer, L=City, ST=State, C=US"

cat > keystore.properties <<EOF
storeFile=app/applock-release.jks
storePassword=$PASS
keyAlias=$KEY_ALIAS
keyPassword=$PASS
EOF

echo ""
echo "Created private release keystore & keystore.properties:"
echo "  Keystore File : $KEYSTORE_PATH"
echo "  Key Alias     : $KEY_ALIAS"
echo "  Password      : $PASS"
echo ""
echo "IMPORTANT: Back up $KEYSTORE_PATH and password safely, and keep them private!"
echo "Now run: ./gradlew bundleRelease"
