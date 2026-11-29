#!/bin/sh
# Put the TV back. The real script is written into the backup the first time
# you run ./quiet run. This wrapper only finds it.
# It re-enables packages. It does not uninstall anything.
set -eu
if [ $# -ne 1 ] || [ ! -f "$1/restore.sh" ]; then
  echo "Usage: sh scripts/restore.sh backups/<timestamp>" >&2
  echo "Run ./quiet run first. It writes backups/<timestamp>/restore.sh before it changes the TV." >&2
  exit 1
fi
exec sh "$1/restore.sh"
