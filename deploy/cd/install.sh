#!/bin/sh
# Installs the deploy entry point on the host, once and after each change of deploy/cd/. Run as root
# from the deploy folder:  sh deploy/cd/install.sh "<public key line of the deploy key>"
# Creates the user "deploy" (no password, no docker group), allows it exactly one sudo command, and binds
# the key to the forced command.
set -eu
cd "$(dirname "$0")/../.."
key="${1:-}"
case "$key" in ssh-ed25519\ *) ;; *) echo "usage: install.sh \"ssh-ed25519 AAAA... comment\"" >&2; exit 2 ;; esac

id deploy >/dev/null 2>&1 || useradd --create-home --shell /bin/sh deploy
passwd -l deploy >/dev/null
# TARGET=k8s installs the deploy to the k3s cluster (namespace mb2e) instead of the compose deploy.
case "${TARGET:-compose}" in
    compose) script=deploy/cd/mb2e-deploy.sh ;;
    k8s) script=deploy/cd/mb2e-deploy-k8s.sh ;;
    *) echo "TARGET must be compose or k8s" >&2; exit 2 ;;
esac
sed "s|<deploy-dir>|$PWD|g" "$script" > /usr/local/sbin/mb2e-deploy
install -m 0755 deploy/cd/mb2e-deploy-gate.sh /usr/local/bin/mb2e-deploy-gate
chmod 0700 /usr/local/sbin/mb2e-deploy
echo 'deploy ALL=(root) NOPASSWD: /usr/local/sbin/mb2e-deploy' > /etc/sudoers.d/mb2e-deploy
chmod 0440 /etc/sudoers.d/mb2e-deploy
visudo -cf /etc/sudoers.d/mb2e-deploy >/dev/null

install -d -m 0700 -o deploy -g deploy ~deploy/.ssh
printf 'restrict,command="/usr/local/bin/mb2e-deploy-gate" %s\n' "$key" > ~deploy/.ssh/authorized_keys
chown deploy:deploy ~deploy/.ssh/authorized_keys
chmod 0600 ~deploy/.ssh/authorized_keys
echo "deploy entry point ready: ${TARGET:-compose}"
