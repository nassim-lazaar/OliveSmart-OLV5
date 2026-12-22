#!/bin/bash
set -euo pipefail

# Creates isolated databases and dedicated roles (Database per Service — BNF7)
create_service_db() {
  local db_name="$1"
  local db_user="$2"
  local db_pass="$3"

  echo "Creating isolated database '${db_name}' owned by '${db_user}'..."
  psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname "postgres" <<-EOSQL
    DO \$\$
    BEGIN
      IF NOT EXISTS (SELECT FROM pg_catalog.pg_roles WHERE rolname = '${db_user}') THEN
        CREATE ROLE ${db_user} WITH LOGIN PASSWORD '${db_pass}';
      END IF;
    END
    \$\$;

    SELECT 'CREATE DATABASE ${db_name} OWNER ${db_user}'
    WHERE NOT EXISTS (SELECT FROM pg_database WHERE datname = '${db_name}')\gexec

    REVOKE ALL ON DATABASE ${db_name} FROM PUBLIC;
    GRANT ALL PRIVILEGES ON DATABASE ${db_name} TO ${db_user};
EOSQL

  psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname "${db_name}" <<-EOSQL
    GRANT ALL ON SCHEMA public TO ${db_user};
    ALTER SCHEMA public OWNER TO ${db_user};
EOSQL
}

create_service_db "harvest_db"  "${HARVEST_DB_USER:-harvest_user}"   "${HARVEST_DB_PASS:-harvest_pass}"
create_service_db "feature_db"  "${FEATURE_DB_USER:-feature_user}"   "${FEATURE_DB_PASS:-feature_pass}"
create_service_db "forecast_db" "${FORECAST_DB_USER:-forecast_user}" "${FORECAST_DB_PASS:-forecast_pass}"
create_service_db "planning_db" "${PLANNING_DB_USER:-planning_user}" "${PLANNING_DB_PASS:-planning_pass}"
create_service_db "notif_db"    "${NOTIF_DB_USER:-notif_user}"       "${NOTIF_DB_PASS:-notif_pass}"
create_service_db "keycloak_db" "${KEYCLOAK_DB_USER:-keycloak_user}" "${KEYCLOAK_DB_PASS:-keycloak_pass}"
create_service_db "mlflow_db"   "${MLFLOW_DB_USER:-mlflow_user}"     "${MLFLOW_DB_PASS:-mlflow_pass}"

echo "All isolated OliveSmart databases initialized successfully."
