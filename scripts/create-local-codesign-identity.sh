#!/usr/bin/env bash
# Create a self-signed code-signing identity in the login keychain for local builds.
#
# An ad-hoc signature has no certificate, so macOS identifies the app by its code
# hash, which changes with every build: each reinstall then loses the Accessibility
# grant (global shortcuts stop working) and asks again for keychain access. Signing
# with one fixed certificate keeps the designated requirement stable across builds,
# so both grants survive. install-local-macos.sh uses this identity when it exists.
#
# Run once. macOS asks for your login password to trust the certificate for code
# signing, and the first signing may ask whether codesign can use the key: choose
# "Always Allow". Safe to rerun: an existing identity is left as it is.
#
# Usage: scripts/create-local-codesign-identity.sh
#
# Environment:
#   CODESIGN_IDENTITY  certificate name (default "CrossPaste Local")

set -euo pipefail

NAME="${CODESIGN_IDENTITY:-CrossPaste Local}"
KEYCHAIN="$HOME/Library/Keychains/login.keychain-db"

[ "$(uname -s)" = "Darwin" ] || {
    echo "ERROR: macOS only" >&2
    exit 1
}

has_identity() { security find-identity -v -p codesigning "$KEYCHAIN" | grep -qF "\"$NAME\""; }

if has_identity; then
    echo "Code-signing identity \"$NAME\" already exists"
    exit 0
fi

WORK="$(mktemp -d -t crosspaste-codesign)"
trap 'rm -rf "$WORK"' EXIT

if security find-certificate -c "$NAME" -p "$KEYCHAIN" > "$WORK/cert.pem" 2> /dev/null; then
    # Imported by an earlier run whose trust step did not finish
    echo "Found certificate \"$NAME\"; trusting it for code signing"
else
    echo "Creating certificate \"$NAME\""
    cat > "$WORK/cert.cnf" << EOF
[req]
distinguished_name = dn
x509_extensions = ext
prompt = no
[dn]
CN = $NAME
[ext]
basicConstraints = critical,CA:false
keyUsage = critical,digitalSignature
extendedKeyUsage = critical,codeSigning
EOF
    /usr/bin/openssl req -x509 -newkey rsa:2048 -nodes -days 3650 -config "$WORK/cert.cnf" \
        -keyout "$WORK/key.pem" -out "$WORK/cert.pem" 2> /dev/null
    # The bundle only carries the key into the keychain; it is deleted with WORK
    pass="$(/usr/bin/openssl rand -hex 16)"
    /usr/bin/openssl pkcs12 -export -inkey "$WORK/key.pem" -in "$WORK/cert.pem" -name "$NAME" \
        -out "$WORK/identity.p12" -passout "pass:$pass"
    security import "$WORK/identity.p12" -k "$KEYCHAIN" -P "$pass" -T /usr/bin/codesign > /dev/null
fi

echo "Trusting \"$NAME\" for code signing; macOS asks for your login password"
security add-trusted-cert -r trustRoot -p codeSign -k "$KEYCHAIN" "$WORK/cert.pem"

has_identity || {
    echo "ERROR: \"$NAME\" is still not a valid code-signing identity" >&2
    exit 1
}
echo "Created code-signing identity \"$NAME\""
