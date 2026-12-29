#!/usr/bin/env bash
# Installs Kaavalu on a Linux computer:
#
#   curl -fsSL https://sumanthaka.github.io/kaavalu/install.sh | bash
#
# Asks before installing Docker or Tailscale, downloads Kaavalu to ~/kaavalu
# (or KAAVALU_DIR), then runs its guided setup.
set -euo pipefail

say() { printf '\n%s\n' "$*"; }
stop() { printf '\n%s\n' "$*" >&2; exit 1; }
have() { command -v "$1" >/dev/null 2>&1; }

# Questions are read from the terminal, because stdin is this script.
confirm() {
  local answer
  read -r -p "$1 [Y/n]: " answer </dev/tty
  [[ -z $answer || $answer == [yY]* ]]
}

as_root() {
  if [[ $(id -u) == 0 ]]; then "$@"; else sudo "$@"; fi
}

run_installer() {
  local file
  file=$(mktemp)
  curl -fsSL "$1" -o "$file"
  as_root sh "$file"
  rm -f "$file"
}

install_basics() {
  local missing=()
  have git || missing+=(git)
  have python3 || missing+=(python3)
  [[ ${#missing[@]} == 0 ]] && return
  confirm "Kaavalu needs ${missing[*]}. Install now?" || stop "Install ${missing[*]}, then run this again."
  if have apt-get; then
    as_root apt-get update
    as_root apt-get install -y "${missing[@]}"
  elif have dnf; then
    as_root dnf install -y "${missing[@]}"
  else
    stop "Install ${missing[*]} with your package manager, then run this again."
  fi
}

install_docker() {
  if have docker; then
    docker compose version >/dev/null 2>&1 ||
      stop "Docker is installed without Compose. See https://docs.docker.com/compose/install/linux/, then run this again."
    return
  fi
  confirm "Kaavalu runs in Docker. Install it now, from get.docker.com?" ||
    stop "Install Docker, then run this again: https://docs.docker.com/engine/install/"
  run_installer https://get.docker.com
}

install_tailscale() {
  if ! have tailscale; then
    confirm "Phones reach this computer over Tailscale. Install it now, from tailscale.com?" ||
      stop "Install Tailscale, then run this again: https://tailscale.com/download/linux"
    run_installer https://tailscale.com/install.sh
  fi
  if ! tailscale ip -4 >/dev/null 2>&1; then
    say "Connecting Tailscale. Open the link it shows and sign in."
    as_root tailscale up </dev/tty
  fi
}

main() {
  local dir=${KAAVALU_DIR:-$HOME/kaavalu}

  [[ $(uname -s) == Linux ]] || stop "Kaavalu's server needs a Linux computer."
  [[ ! -e $dir/.env ]] || stop "Kaavalu is already set up in $dir. Nothing was changed."
  { : </dev/tty; } 2>/dev/null || stop "Run this in a terminal: it asks a few questions."

  say "This sets up Kaavalu in $dir. Have your NVR's address and login ready."
  install_basics
  install_docker
  install_tailscale

  if [[ ! -d $dir ]]; then
    git clone --depth 1 https://github.com/sumanthaka/kaavalu.git "$dir"
  elif [[ ! -f $dir/tools/setup.py ]]; then
    stop "$dir already exists and isn't a current copy of Kaavalu. Move it away, or choose another folder with KAAVALU_DIR."
  fi
  python3 "$dir/tools/setup.py" </dev/tty
}

# On the last line, so a download that is cut short runs nothing.
main
