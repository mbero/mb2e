#!/bin/sh
# The forced command of the deploy key: accepts only "mb2e <commit SHA>" and starts the deploy as root.
# The SSH client cannot run anything else: no shell, no other command, no forwarding (authorized_keys "restrict").
set -eu
set -f
# shellcheck disable=SC2086 # split the command into words on purpose
set -- ${SSH_ORIGINAL_COMMAND:-}
if [ "$#" -ne 2 ] || [ "$1" != mb2e ]; then
    echo "usage: mb2e <40-character commit SHA>" >&2
    exit 2
fi
exec sudo -n /usr/local/sbin/mb2e-deploy "$2"
