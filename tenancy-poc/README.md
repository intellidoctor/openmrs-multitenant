# OpenMRS multi-tenancy proof of concept

Discriminator-based tenancy (`tenant_id` column) on OpenMRS core master `3.0.0-SNAPSHOT`
(base commit `f2361d9`, Hibernate 7.4.13), tested with REST module `5.0.0-SNAPSHOT`.
Status: proof of concept, not production ready. Tested 2026-12-11 on an isolated local stack.

## How it works

- **Tenant per request:** `TenantFilter` (web) takes the tenant from the first label of the Host
  header (`a.example.org` → tenant `a`) and pins the HTTP session to it. Hosts without a tenant
  label (IP, `localhost`, `system.…`) get 404, except `/health/alive` and `/health/started`.
  The root tenant `system`, which sees all rows, is used only by threads without a request
  (startup, and jobs or daemon threads started from root).
- **Background work:** a scheduled job records the tenant it was queued from and runs in it, and
  a daemon thread runs in the tenant of the thread that started it, so a job a tenant user queues
  sees and writes only that tenant's rows.
- **Hibernate:** `TenantIdentifierResolver` (`hibernate.tenant_identifier_resolver`) gives each
  session its tenant; `system` is root.
- **Annotated entities** (`Visit`, `Encounter`, `PatientIdentifier`, and the clinical
  entities `Order`, `OrderGroup`, `OrderAttribute`, `Condition`, `Diagnosis`, `Allergy`,
  `AllergyReaction`, `PatientProgram`, `PatientState`, `MedicationDispense`, `PersonAttribute`,
  `PersonAddress`, `Relationship`, `VisitAttribute`, `EncounterProvider`, `Cohort`, `CohortMembership`):
  `@TenantId`, so Hibernate filters and stamps them. Order subclasses share `orders.tenant_id`.
- **Shared plus own** (`User`, `Location`, `Provider`, `LocationAttribute`, `ProviderAttribute`):
  `tenantFilter` with `TenantContext.SHARED_OR_OWN` plus a `tenantId` stamped at creation, so a
  tenant sees root's (`system`) rows and its own, never another tenant's. `Person` and
  `PersonName` also show `system` rows that belong to a user, so a tenant can load the creator of
  shared metadata. Login matches only users of the current tenant, and
  `HibernateUserDAO.saveLoginCredential` refuses a tenant session that writes another tenant's
  password, secret answer or activation key. Usernames are unique per tenant: two tenants can
  each have `maria`, but a tenant can't reuse a system username such as `admin`.
- **Shared rows are read-only for tenants:** `SharedRowWriteGuardListener` fails the flush (403
  over REST) when a tenant session updates or deletes another tenant's row, or changes one of its
  owning collections (a location's tags, a user's roles). Root may change every row.
- **Second-level cache:** a cache hit skips the tenant filter, so `OpenSessionInViewFilter`
  refuses (500) a request whose Hibernate session belongs to another tenant.
- **Copies:** the copy and discontinuation methods of orders, programs and their states, person
  attributes, relationships, encounter providers and allergies keep the original's `tenantId`,
  so a copy saved from a root session stays in the patient's tenant.
- **hbm.xml entities** (`Person`/`Patient`, `PersonName`, `Obs`, `PatientProgramAttribute`):
  `@TenantId` cannot be declared in hbm.xml, so they use the auto-enabled `tenantFilter` (declared on `Encounter`,
  `applyToLoadByKey = true`) plus a `tenantId` field stamped at construction.
- **Schema:** changeset `20261211-poc-add-tenant-id` adds `tenant_id` (default `system`) and an
  index to `person`, `person_name`, `obs`, `users`, `visit`, `encounter`, `patient_identifier`.
  Changeset `20261211-poc-tenant-id-clinical` adds them to the 17 clinical tables and sets each
  existing row's tenant from the patient, person, visit, encounter or parent row it belongs to.
  Changeset `20261212-poc-tenant-id-providers-locations` adds them to locations, providers and
  their attributes: locations stay `system`, providers take their person's tenant.
- **Search:** Hibernate Search runs with `multi_tenancy.strategy=discriminator`.

## Results (`isolation-results.txt`)

With users of tenant `a` and `b` (both superusers), all cross-tenant reads, searches, updates,
deletes and creates on patient, person, name, identifier, visit, encounter and obs were blocked;
login is tenant-scoped; a session cookie replayed on another tenant's host is not authenticated;
the database confirmed the target data unchanged and no injected rows.

## Findings

1. Hibernate 7 throws `EntityFilterException` for an optional to-one with no row when filters
   are active. `@TenantId` is itself a load-by-key filter (`_tenantId`), so this applies to it too.
   For `Obs.referenceRange` (an obs usually has no range), the fix is a lazy
   `ObsReferenceRange.obs`: the range load then no longer involves the filtered `Obs`. An earlier
   workaround, a `many-to-one` with `not-found="ignore"`, cascaded before the obs was saved and
   overflowed the stack on every save of an obs with a range (`@MapsId` needs the obs first).
2. A full search reindex run as root tags documents with `system`; tenants then miss them.
   Reindexing must run once per tenant.
3. Hibernate's `validateExistingCurrentSessions` check would catch a session whose tenant differs
   from the request's, but Spring's `SpringSessionContext` skips it; hence the check in
   `OpenSessionInViewFilter`.
4. On a build with uncommitted changes, OpenMRS skips migrations unless `optimized.startup=false`,
   because the core version comes from the last commit. Set it when testing a new changeset.

## Not done

Legacy tasks (`TaskDefinition`) queued at startup run as root, whoever created them, and their table
is shared, so a tenant user with *Manage Scheduler* sees and changes every tenant's tasks; jobs
queued before tenants were recorded run as root; bulk HQL or SQL statements bypass the shared-row
guard; creating a cohort membership over REST writes no row unless the REST module has the fix on
its `fix/cohort-membership-save` branch; concepts, global properties, roles and modules are shared
and untagged, so a tenant user with admin privileges changes them for every tenant; a tenant can add
its own attributes or names to a shared row; admin appears in tenants' user lists; only the REST
module was tested (not the O3 frontend or FHIR2).
