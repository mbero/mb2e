#!/bin/sh
# Installs the OOM counter on the host as root: the script, the service and the timer. Safe to run again.
set -eu
cd "$(dirname "$0")"
install -m 755 oom-kills.sh /usr/local/sbin/mb2e-oom-kills
install -m 644 mb2e-oom-counter.service mb2e-oom-counter.timer /etc/systemd/system/
systemctl daemon-reload
systemctl enable --now mb2e-oom-counter.timer
systemctl start mb2e-oom-counter.service
cat /var/lib/node-exporter-textfile/oom.prom
