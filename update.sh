#!/usr/bin/env bash
set -euo pipefail

project_dir="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
jar="$project_dir/target/OntaDev_Spleef.jar"
console_dir="/home/kirill/Работа/MinecraftServerConsole"
default_plugins_dir="$console_dir/servers/Paper-1.16.5/plugins"
restart=true

if [[ "${1:-}" == "--no-restart" ]]; then
    restart=false
    shift
fi
if (( $# > 1 )) || [[ "${1:-}" == --* ]]; then
    printf 'Использование: %s [--no-restart] [папка plugins]\n' "$0" >&2
    exit 1
fi
plugins_dir="${1:-$default_plugins_dir}"

if [[ ! -f "$jar" ]]; then
    printf 'Сначала соберите плагин. Не найден: %s\n' "$jar" >&2
    exit 1
fi

mkdir -p -- "$plugins_dir"
temp_jar="$(mktemp "$plugins_dir/.OntaDev_Spleef.XXXXXX")"
trap 'rm -f -- "$temp_jar"' EXIT
cp -- "$jar" "$temp_jar"
chmod 644 -- "$temp_jar"
mv -f -- "$temp_jar" "$plugins_dir/OntaDev_Spleef.jar"
printf 'Скопировано: %s/OntaDev_Spleef.jar\n' "$plugins_dir"

if [[ "$restart" == true && "$plugins_dir" -ef "$default_plugins_dir" ]]; then
    bash "$console_dir/send.sh" old116 restart
fi
