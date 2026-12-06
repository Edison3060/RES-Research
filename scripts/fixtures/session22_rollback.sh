#!/usr/bin/env bash
set -euo pipefail

if [[ "${GITHUB_ACTIONS:-}" != true || "${COMPOSE_PROJECT_NAME:-}" != research-ci-* ]]; then
    printf 'Requires a disposable GitHub Actions Compose project.\n' >&2
    exit 1
fi

checkpoint="$1"
restored_db="$2"
log_id="$3"
attachment_id="$4"
test "$restored_db" = research_restore_drill
project="$COMPOSE_PROJECT_NAME"
for service in db backend frontend; do
    test "$(docker inspect -f '{{index .Config.Labels "com.docker.compose.project"}}' "research-$service")" = "$project"
done

require_recovery_checkpoint() {
    local archive_dir="$1" migration="$2"
    if [[ "$migration" != compatible ]]; then
        printf 'Rollback blocked: migration compatibility unapproved.\n' >&2
        return 1
    fi
    if ! (cd "$archive_dir" && sha256sum -c SHA256SUMS --status); then
        printf 'Rollback blocked: paired checkpoint did not verify.\n' >&2
        return 1
    fi
}

prior_backend="${project}-rollback-backend"
prior_frontend="${project}-rollback-frontend"
volume="${project}-rollback-media"

check_denial() {
    local archive_dir="$1" migration="$2" expected="$3"
    local result
    if result="$(require_recovery_checkpoint "$archive_dir" "$migration" 2>&1)"; then
        printf 'Unsafe rollback fixture unexpectedly passed.\n' >&2
        return 1
    fi
    test "${result##*$'\n'}" = "$expected"
    printf '%s\n' "$expected"
}

require_recovery_checkpoint "$checkpoint" compatible
before="$(docker inspect -f '{{.Id}} {{.Image}} {{.State.Status}}' research-db research-backend research-frontend)"
invalid="$checkpoint/invalid-rollback"
mkdir "$invalid"
cp "$checkpoint/SHA256SUMS" "$invalid/"
ln "$checkpoint/database.dump" "$invalid/database.dump"
check_denial "$invalid" compatible 'Rollback blocked: paired checkpoint did not verify.'
printf 'different attachment archive\n' > "$invalid/media.tar"
check_denial "$invalid" compatible 'Rollback blocked: paired checkpoint did not verify.'
check_denial "$checkpoint" destructive 'Rollback blocked: migration compatibility unapproved.'
check_denial "$checkpoint" unknown 'Rollback blocked: migration compatibility unapproved.'
test "$before" = "$(docker inspect -f '{{.Id}} {{.Image}} {{.State.Status}}' research-db research-backend research-frontend)"
require_recovery_checkpoint "$checkpoint" compatible

docker volume create "$volume" > /dev/null
cleanup() {
    docker rm -f "$prior_backend" "$prior_frontend" > /dev/null 2>&1 || true
    docker volume rm "$volume" > /dev/null
    docker image rm "$prior_backend" "$prior_frontend" > /dev/null 2>&1 || true
}
trap cleanup EXIT

for service in backend frontend; do
    current_id="$(docker inspect -f '{{.Image}}' "research-$service")"
    test "$current_id" = "$(docker image inspect -f '{{.Id}}' "${project}-$service")"
    printf 'FROM %s\nLABEL org.research.fixture.release=previous\n' "${project}-$service" |
        docker build --tag "${project}-rollback-$service" - > /dev/null
    test "$current_id" != "$(docker image inspect -f '{{.Id}}' "${project}-rollback-$service")"
done

docker run --rm -i --network none --user 0 -v "$volume:/data/attachments" \
    --entrypoint tar "$prior_backend" -xpf - -C /data/attachments < "$checkpoint/media.tar"
export SPRING_DATASOURCE_USERNAME="$POSTGRES_USER"
export SPRING_DATASOURCE_PASSWORD="$POSTGRES_PASSWORD"
docker run -d --name "$prior_backend" --network "${project}_default" -p 127.0.0.1::8080 \
    -e "SPRING_DATASOURCE_URL=jdbc:postgresql://db:5432/$restored_db" \
    -e SPRING_DATASOURCE_USERNAME -e SPRING_DATASOURCE_PASSWORD \
    -e SPRING_PROFILES_ACTIVE=dev -e APP_STORAGE_DIR=/data/attachments -e APP_CORS_ORIGINS \
    -e SEED_USER_EMAIL -e SEED_USER_PASSWORD -e SEED_USER_NAME \
    -v "$volume:/data/attachments" "$prior_backend" > /dev/null
docker run -d --name "$prior_frontend" --network "${project}_default" -p 127.0.0.1::80 "$prior_frontend" > /dev/null
for image in "$prior_backend" "$prior_frontend"; do
    test "$(docker inspect -f '{{.Image}}' "$image")" = "$(docker image inspect -f '{{.Id}}' "$image")"
done

api="http://$(docker port "$prior_backend" 8080/tcp)/api"
spa="http://$(docker port "$prior_frontend" 80/tcp)"
jar="$checkpoint/rollback-cookies"
health="$(curl -fsS --retry 35 --retry-delay 2 --retry-all-errors --retry-max-time 90 --max-time 5 -c "$jar" "$api/health")"
python3 -c 'import json,sys; assert json.loads(sys.argv[1])["status"] == "UP"' "$health"
curl -fsS --retry 15 --retry-delay 2 --retry-all-errors --retry-max-time 35 --max-time 5 "$spa/engagements" |
    grep -Fq '<div id="root"></div>'
csrf="$(awk '$6 == "XSRF-TOKEN" {token=$7} END {print token}' "$jar")"
test -n "$csrf"
python3 -c 'import json,os; print(json.dumps({"email":os.environ["SEED_USER_EMAIL"], "password":os.environ["SEED_USER_PASSWORD"]}))' |
    curl -fsS --max-time 10 -b "$jar" -c "$jar" -H "X-XSRF-TOKEN: $csrf" \
        -H 'Content-Type: application/json' --data-binary @- "$api/auth/login" > /dev/null
curl -fsS --max-time 10 -b "$jar" "$api/auth/me" |
    python3 -c 'import json,os,sys; assert json.load(sys.stdin)["email"] == os.environ["SEED_USER_EMAIL"]'
curl -fsS --max-time 10 -b "$jar" "$api/logs/$log_id/attachments/$attachment_id" -o "$checkpoint/rollback-image.png"
cmp "$checkpoint/image.png" "$checkpoint/rollback-image.png"
printf 'Retained fixture images started with restored PostgreSQL and media; login, SPA and attachment bytes verified.\n'
