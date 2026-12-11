# OpenMRS multi-tenancy proof of concept

Discriminator-based tenancy (`tenant_id` column) on OpenMRS core master `3.0.0-SNAPSHOT`
(base commit `f2361d9`, Hibernate 7.4.13), tested with REST module `5.0.0-SNAPSHOT`.
Status: proof of concept, not production ready. Tested 2026-12-11 on an isolated local stack.

## How it works

- **Tenant per request:** `TenantFilter` (web) takes the tenant from the first label of the Host
  header (`a.example.org` → tenant `a`) and pins the HTTP session to it. Hosts without a tenant
  label (IP, `localhost`, `system.…`) get 404, except `/health/alive` and `/health/started`.
  The root tenant `system`, which sees all rows, is used only by threads without a request
  (startup, scheduler, daemons).
- **Hibernate:** `TenantIdentifierResolver` (`hibernate.tenant_identifier_resolver`) gives each
  session its tenant; `system` is root.
- **Annotated entities** (`User`, `Visit`, `Encounter`, `PatientIdentifier`): `@TenantId`, so
  Hibernate filters and stamps them.
- **hbm.xml entities** (`Person`/`Patient`, `PersonName`, `Obs`): `@TenantId` cannot be declared
  in hbm.xml, so they use the auto-enabled `tenantFilter` (declared on `Encounter`,
  `applyToLoadByKey = true`) plus a `tenantId` field stamped at construction.
- **Schema:** changeset `20261211-poc-add-tenant-id` adds `tenant_id` (default `system`) and an
  index to `person`, `person_name`, `obs`, `users`, `visit`, `encounter`, `patient_identifier`.
- **Search:** Hibernate Search runs with `multi_tenancy.strategy=discriminator`.

## Results (`isolation-results.txt`)

With users of tenant `a` and `b` (both superusers), all cross-tenant reads, searches, updates,
deletes and creates on patient, person, name, identifier, visit, encounter and obs were blocked;
login is tenant-scoped; a session cookie replayed on another tenant's host is not authenticated;
the database confirmed the target data unchanged and no injected rows.

## Findings

1. Hibernate 7 throws `EntityFilterException` for an optional to-one with no row when filters
   are active. `@TenantId` is itself a load-by-key filter (`_tenantId`), so this applies to it too.
   `Obs.referenceRange` had to become a `many-to-one` with `not-found="ignore"`.
2. A full search reindex run as root tags documents with `system`; tenants then miss them.
   Reindexing must run once per tenant.

## Not done

Usernames are still globally unique; tenants were assigned to users by SQL (no onboarding API);
scheduler and daemon threads run as root; providers, locations, orders, conditions, allergies,
programs and other tables are not tagged; concepts, global properties, roles and modules are
shared, so a tenant user with admin privileges changes them for every tenant; only the REST
module was tested (not the O3 frontend or FHIR2).
