#!/usr/bin/env bash
# Seed the demo school + demo logins into the running deployment.
#
#   DEMO_PASSWORD_SUPER=... DEMO_PASSWORD_ADMIN=... DEMO_PASSWORD_TEACHER=... \
#   DEMO_PASSWORD_PARENT=... ./seed_demo.sh
#
# Any password not given is generated. Credentials are written to
# ~/mgpsv2/demo-credentials.txt (chmod 600). Safe to re-run: the school is only
# created once; the demo super admin's password is (re)set each run.
#
# Remove the demo again:  ./seed_demo.sh --remove   (see bottom of file)
set -euo pipefail
cd "$(dirname "$0")"

PG="docker exec -i mgps-postgres psql -U postgres -d mgps_master -v ON_ERROR_STOP=1 -qAt"
SUPER_EMAIL=demo.superadmin@example.com

if [[ "${1:-}" == "--remove" ]]; then
  db=$($PG -c "select database_name from schools where name = 'Mother''s Goose Demo School'")
  $PG <<SQL
delete from app_users where email like 'demo.%@example.com'
   or school_id in (select id from schools where name = 'Mother''s Goose Demo School');
delete from school_domains where school_id in (select id from schools where name = 'Mother''s Goose Demo School');
delete from schools where name = 'Mother''s Goose Demo School';
delete from enquiries where email in ('meena@example.com','arvind@example.com','shalini@example.com');
SQL
  [[ -n "$db" ]] && docker exec mgps-postgres dropdb -U postgres --if-exists --force "$db"
  echo "Demo data removed (restart the backend to drop its cached tenant datasource)."
  exit 0
fi

gen() { openssl rand -base64 12 | tr -dc 'A-Za-z0-9' | head -c 10; }
export DEMO_PASSWORD_SUPER="${DEMO_PASSWORD_SUPER:-Demo-$(gen)}"
export DEMO_PASSWORD_ADMIN="${DEMO_PASSWORD_ADMIN:-Demo-$(gen)}"
export DEMO_PASSWORD_TEACHER="${DEMO_PASSWORD_TEACHER:-Demo-$(gen)}"
export DEMO_PASSWORD_PARENT="${DEMO_PASSWORD_PARENT:-Demo-$(gen)}"

# bcrypt ($2y$ -> $2a$, which Spring's BCryptPasswordEncoder reads natively)
hash=$(docker run --rm httpd:2.4-alpine htpasswd -nbBC 10 x "$DEMO_PASSWORD_SUPER" | cut -d: -f2 | sed 's/^\$2y\$/$2a$/')

$PG <<SQL
insert into app_users (id, created_at, updated_at, email, first_name, last_name, password_hash, role, status)
values (gen_random_uuid(), now(), now(), '$SUPER_EMAIL', 'Demo', 'Super Admin', '$hash', 'SUPER_ADMIN', 'ACTIVE')
on conflict (email) do update set password_hash = excluded.password_hash, status = 'ACTIVE', updated_at = now();
SQL
echo "demo super admin ready: $SUPER_EMAIL"

python3 seed_demo.py | tee /tmp/seed_demo.$$.log
code=$(grep -o 'SCHOOL_CODE=.*' /tmp/seed_demo.$$.log | tail -1 | cut -d= -f2); rm -f /tmp/seed_demo.$$.log

out="$HOME/mgpsv2/demo-credentials.txt"
umask 077
cat > "$out" <<EOF
MGPS demo logins — https://mgpsfren.thinkvalleysoftwares.in
(created $(date -Is); demo data only — remove with docker-files/demo/seed_demo.sh --remove)

School code (optional on the login screen): $code

Super admin   $SUPER_EMAIL   $DEMO_PASSWORD_SUPER
School admin  demo.admin@example.com        $DEMO_PASSWORD_ADMIN
Teacher       demo.teacher@example.com      $DEMO_PASSWORD_TEACHER   (LKG + UKG)
Teacher 2     demo.teacher2@example.com     $DEMO_PASSWORD_TEACHER   (Playgroup + Nursery)
Parent        demo.parent@example.com       $DEMO_PASSWORD_PARENT
EOF
echo "credentials saved to $out"
