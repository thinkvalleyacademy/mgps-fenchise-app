#!/usr/bin/env bash
# Seed the demo franchise (three "Mother's Goose Play School - <City>" branches)
# and the demo logins into the running deployment.
#
#   DEMO_PASSWORD_SUPER=... DEMO_PASSWORD_ADMIN=... DEMO_PASSWORD_TEACHER=... \
#   DEMO_PASSWORD_PARENT=... ./seed_demo.sh
#
# Any password not given is generated. Credentials are written to
# ~/mgpsv2/demo-credentials.txt (chmod 600). Safe to re-run: the school is only
# created once; the demo super admin's password is (re)set each run.
#
# Remove the demo again:  ./seed_demo.sh --remove
# Wipe ALL schools and start over (backup first; keeps super admins + plans):
#                          ./seed_demo.sh --reset-all
set -euo pipefail
cd "$(dirname "$0")"

PG="docker exec -i mgps-postgres psql -U postgres -d mgps_master -v ON_ERROR_STOP=1 -qAt"
SUPER_EMAIL=demo.superadmin@example.com

if [[ "${1:-}" == "--remove" ]]; then
  demo="name like 'Mother''s Goose Play School - %' or name = 'Mother''s Goose Demo School'"
  dbs=$($PG -c "select database_name from schools where $demo")
  $PG <<SQL
delete from app_users where email like 'demo.%@example.com' or email like '%.prayagraj@example.com'
   or email like '%.varanasi@example.com' or school_id in (select id from schools where $demo);
delete from school_domains where school_id in (select id from schools where $demo);
delete from schools where $demo;
delete from enquiries where email like '%@example.com';
SQL
  for db in $dbs; do docker exec mgps-postgres dropdb -U postgres --if-exists --force "$db"; done
  echo "Demo data removed (restart the backend to drop its cached tenant datasources)."
  exit 0
fi

if [[ "${1:-}" == "--reset-all" ]]; then
  # DESTRUCTIVE: wipe every school (master rows, tenant databases, uploaded files),
  # every enquiry, audit log and non-super-admin login. Keeps SUPER_ADMIN logins and
  # subscription plans. A full backup is taken first.
  bk="$HOME/mgpsv2/backups/pre-reset-$(date +%Y%m%d-%H%M%S)"
  mkdir -p "$bk" && chmod 700 "$bk"
  docker exec mgps-postgres pg_dumpall -U postgres | gzip > "$bk/all-databases.sql.gz"
  docker run --rm -v mgps-prod_mgps-uploads:/u -v "$bk":/b alpine tar czf /b/uploads.tgz -C /u .
  chmod 600 "$bk"/*
  echo "backup: $bk ($(du -sh "$bk" | cut -f1))"
  dbs=$($PG -c "select database_name from schools where database_name is not null")
  tables=$($PG -c "select string_agg(quote_ident(table_name), ', ') from information_schema.tables
                   where table_schema = 'public' and table_type = 'BASE TABLE'
                     and table_name not in ('subscription_plans', 'app_users', 'flyway_schema_history')")
  $PG <<SQL
begin;
delete from app_users where not (role = 'SUPER_ADMIN' and school_id is null);
truncate $tables;
commit;
SQL
  for db in $dbs; do docker exec mgps-postgres dropdb -U postgres --if-exists --force "$db"; done
  docker run --rm -v mgps-prod_mgps-uploads:/u alpine sh -c 'rm -rf /u/* /u/.[!.]* 2>/dev/null; true'
  docker restart mgps-prod-backend-1 >/dev/null   # forget cached tenant datasources
  for i in $(seq 1 60); do
    curl -fs http://127.0.0.1:6080/api/actuator/health >/dev/null 2>&1 && break; sleep 3
  done
  echo "reset done: dropped $(echo "$dbs" | grep -c .) school databases; super admins + plans kept"
  shift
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

# Spread dates out so the demo has history: admissions in spring, payments over the
# months, enquiries over the last few weeks (the API stamps everything "today").
$PG -c "update enquiries set created_at = now() - (random() * interval '25 days'), updated_at = now() - (random() * interval '3 days')"
for db in $($PG -c "select database_name from schools where name like 'Mother''s Goose Play School - %'"); do
  docker exec -i mgps-postgres psql -U postgres -d "$db" -qAt -v ON_ERROR_STOP=1 <<'SQL'
update students set admission_date = date '2026-03-02' + (random() * 75)::int,
                    enrollment_date = admission_date where admission_date = current_date;
update students set enrollment_date = admission_date;
update fee_payments set payment_date = least(current_date, date '2026-04-03' + (random() * 255)::int)
 where payment_date::date = current_date;
SQL
done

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

Other branches (same passwords as above for each role):
  Prayagraj  admin.prayagraj@example.com, teacher.prayagraj@example.com, teacher2.prayagraj@example.com
  Varanasi   admin.varanasi@example.com,  teacher.varanasi@example.com,  teacher2.varanasi@example.com
EOF
echo "credentials saved to $out"
