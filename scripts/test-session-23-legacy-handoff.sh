#!/usr/bin/env bash
set -euo pipefail

if [[ $# != 3 ]]; then
    echo 'Usage: bash scripts/test-session-23-legacy-handoff.sh RESCORE_CHECKOUT JAR_DIR POSTGRES_BIN' >&2
    exit 2
fi

root=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)
judge=$(cd "$1" && pwd)
jars=$(cd "$2" && pwd)
pg=$(cd "$3" && pwd)
port=55423
work=$(mktemp -d "${TMPDIR:-/tmp}/research-handoff.XXXXXXXX")
running=false
cleanup() {
    if "$running"; then
        "$pg/pg_ctl" -D "$work/pgdata" -m fast stop
    fi
    rm -rf -- "$work"
}
trap cleanup EXIT

judge_sources=()
migrations=()
while read -r expected path; do
    file="$judge/$path"
    if [[ $(git hash-object "$file") != "$expected" ]]; then
        echo "Rescore snapshot mismatch: $path" >&2
        exit 1
    fi
    case "$path" in
        *.java) judge_sources+=("$file");;
        *.sql) migrations+=("$file");;
    esac
done < "$root/scripts/session-23/rescore-snapshot.txt"

classpath=$(printf ':%s' "$jars"/*.jar)
classpath=${classpath#:}
producer="$root/backend/src/main/java/io/muzoo/ssc/research"
mkdir "$work/classes"
java com.sun.tools.javac.Main -source 21 -target 21 -cp "$classpath" -d "$work/classes" \
    "${judge_sources[@]}" "$producer"/service/export/{EngagementReportData,JsonReportStrategy,ReportOutput,ReportStrategy}.java \
    "$producer/domain/ReportFormat.java" "$producer/web/exception/ConflictException.java" \
    "$root/scripts/session-23/LegacyHandoffVerification.java"

init_args=()
if [[ -n ${PG_SHARE:-} ]]; then
    init_args=(-L "$PG_SHARE")
fi
"$pg/initdb" -D "$work/pgdata" "${init_args[@]}" -U session23_fixture -A trust --no-locale -E UTF8 >/dev/null
"$pg/pg_ctl" -D "$work/pgdata" -l "$work/postgres.log" -o "-h 127.0.0.1 -p $port -c unix_socket_directories=" start
running=true
java -cp "$work/classes:$classpath" LegacyHandoffVerification "$port" \
    "$root/scripts/fixtures/session-23" "${migrations[@]}"
