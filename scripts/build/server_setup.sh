#!/bin/bash
# Prepare a fresh Ubuntu 24.04 x86-64 server to build Dumbify OS. Run once, as root. Packages are LineageOS's own list:
# https://wiki.lineageos.org/devices/lemonade/build/variant1/ (read 2026-12-29)
set -euo pipefail
[ "$(uname -sm)" = "Linux x86_64" ] || { echo "Android only builds on x86-64 Linux."; exit 1; }

gb_ram=$(awk '/MemTotal/ {print int($2/1048576)}' /proc/meminfo)
gb_disk=$(df -BG --output=avail / | tail -1 | tr -dc 0-9)
echo "$(nproc) cores, $gb_ram GB of memory, $gb_disk GB free"
[ "$gb_ram" -ge 60 ] || { echo "Needs at least 64 GB of memory."; exit 1; }
[ "$gb_disk" -ge 450 ] || { echo "Needs about 450 GB free: 400 GB to build plus the compiler cache."; exit 1; }

export DEBIAN_FRONTEND=noninteractive
apt-get update -q
apt-get install -qy bc bison build-essential ccache curl erofs-utils flex g++-multilib gcc-multilib git git-lfs gnupg gperf \
    imagemagick kmod protobuf-compiler python3-protobuf lib32readline-dev lib32z1-dev libdw-dev libelf-dev libgnutls28-dev \
    lz4 libsdl1.2-dev libssl-dev libxml2 libxml2-utils lzop pngcrush rsync schedtool squashfs-tools xsltproc xxd zip \
    zlib1g-dev python-is-python3 python3-numpy python3-pil unzip tmux

# One published Android 17 build peaked near 75 GB of memory. Swap covers a smaller server.
if [ "$gb_ram" -lt 100 ] && [ ! -e /swapfile ]; then
    fallocate -l 48G /swapfile && chmod 600 /swapfile && mkswap /swapfile && swapon /swapfile
fi

id builder >/dev/null 2>&1 || useradd -m -s /bin/bash builder
curl -fsSL https://storage.googleapis.com/git-repo-downloads/repo -o /usr/local/bin/repo && chmod 755 /usr/local/bin/repo
sudo -iu builder bash -c '
    git config --global user.name builder; git config --global user.email builder@localhost
    git config --global trailer.changeid.key Change-Id; git config --global color.ui false
    git lfs install; ccache -M 50G; ccache -o compression=true'
echo "Ready. Next: copy this repo to /home/builder/dumbify, then, as builder: dumbify/scripts/build/build.sh"
