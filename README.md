# openmrs-multitenant

A fork of [OpenMRS core](https://github.com/openmrs/openmrs-core) with **multi-tenancy**: one OpenMRS deployment serves many tenants, and each tenant sees only its own data.

> **Status:** proof of concept, not production ready. Not affiliated with or endorsed by OpenMRS Inc.

### Tenants

A tenant is a medical practice with its own patients. It can have one user or several, who share the
practice's data. No patient, visit, encounter or observation is visible across tenants. Examples:

- A solo physician is one tenant with one user.
- A clinic with three physicians, a nurse and a receptionist is one tenant with five users, who all
  see the clinic's patients.
- If the same person is a patient at both of those practices, each practice keeps its own record of
  that patient, and neither can see the other's.

### How it works

A `tenant_id` column (discriminator) is added to 25 core tables: patients and persons (`person`,
`person_name`, `person_address`, `person_attribute`, `relationship`, `patient_identifier`), `users`,
visits and encounters (`visit`, `visit_attribute`, `encounter`, `encounter_provider`), `obs`, orders
(`orders`, `order_group`, `order_attribute`), `conditions`, `encounter_diagnosis`, `allergy`,
`allergy_reaction`, programs (`patient_program`, `patient_state`, `patient_program_attribute`),
`medication_dispense` and cohorts (`cohort`, `cohort_member`). For these entities, Hibernate's `@TenantId` or an
equivalent tenant filter scopes queries, loads, updates and inserts to the current tenant. Other
tables (providers, locations, concepts and more) are not tagged. The tenant comes from
the request host (`a.example.org` → tenant `a`), and a login session is pinned to that tenant.

### Details

- [`tenancy-poc/README.md`](tenancy-poc/README.md): how it works, findings and what is not done yet.
- [`tenancy-poc/isolation-results.txt`](tenancy-poc/isolation-results.txt): cross-tenant isolation test output.

### Working on this fork

- `main` is the default branch and holds the multi-tenancy work. Create feature branches from `main`.
- `master` is a plain copy of upstream OpenMRS `master`. Update it with GitHub's **Sync fork**
  button, then merge it into `main` to pick up upstream changes.
- Open pull requests **in this repository only**. Run `gh repo set-default` once and pick
  this repository, then `gh pr create --base main`. Do not open PRs, issues or @mentions against
  `openmrs/openmrs-core`.

---

## Build

### Prerequisites

- Java JDK 21.
- Git. Clone this repository; `main` is checked out by default.
- Maven is optional: the repository includes the Maven wrapper `./mvnw`.

### Build command

```bash
cd openmrs-multitenant
./mvnw clean package
```

This produces `webapp/target/openmrs.war`, which you deploy to an application server such as
[Tomcat](https://tomcat.apache.org/) or [Jetty](https://jetty.org/).

### Deploy

For development, run the war in Jetty:

```bash
cd openmrs-multitenant/webapp
../mvnw jetty:run
```

To run Jetty on a custom port, use the `jetty.http.port` property:

```bash
../mvnw -Djetty.http.port=8081 jetty:run
```

To run on Cargo, use the `cargo:run` command:

```bash
../mvnw cargo:run
```

To run Cargo on a custom port, use the `cargo.servlet.port` property:

```bash
../mvnw -Dcargo.servlet.port=8081 cargo:run
```

The application is then at `localhost:8080/openmrs`.

### Choosing a tenant

The tenant is the first label of the request's host name, if it starts with a letter:
`a.example` → tenant `a`. A host that names no tenant (`localhost`, an IP address, `system.example`)
gets 404, except `/health/alive` and `/health/started`. The root tenant `system`, which sees every
tenant's data, is not reachable over HTTP: only startup, scheduler and daemon threads run as root,
and users of tenant `system` (such as `admin`) cannot log in.

To act as tenant `a` locally, send a `Host` header or map a name to `127.0.0.1` in `/etc/hosts`,
and log in as a user of that tenant:

```bash
curl -u <user>:<password> -H 'Host: a.example' http://localhost:8080/openmrs/ws/rest/v1/session
```

Users are assigned to a tenant in the database (`users.tenant_id`). There is no API for this yet.

### Release dependency check

The root `pom.xml` configures the Maven Enforcer `requireReleaseDeps` rule with `onlyWhenRelease` set to `true`. It runs on every build, with no profile or flag to remember.

- While the project version ends in `-SNAPSHOT`, the rule is skipped, so normal development builds are unaffected.
- Once the project version is a release version (for example after `mvn versions:set`), the build fails if any dependency still resolves to a `-SNAPSHOT` version.
- The rule does not check optional dependencies.
- Other pre-release qualifiers (`-M`, `-alpha`, `-beta`, `-RC`) are not checked.

Entries in `bom/pom.xml` should be declared by at least one module. If an entry is kept for another reason, for example because a module only needs it transitively, add a comment above it explaining why.

## Docker build

The only prerequisite is Docker.

> **Build before you run.** The Compose files name the images `openmrs/openmrs-core:dev` and
> `openmrs/openmrs-core:nightly`, the same names as upstream's published images. If the image is not
> present locally, `docker compose up` pulls upstream's image, which has no multi-tenancy.

Build a development image:

```bash
docker compose build
```

It runs `mvn clean install -DskipTests` by default. To change the Maven arguments:

```bash
docker compose build --build-arg MVN_ARGS='clean install'
```

Run the development image in Jetty:

```bash
docker compose up
```

Build a production image (Tomcat and `openmrs.war`, no dev dependencies):

```bash
docker compose -f docker-compose.yml build
```

Run the production image:

```bash
docker compose -f docker-compose.yml up
```

To debug, run the development image and connect your debugger to port 8000, which is exposed by
default. Code changes require a rebuild and restart of the container.

### Running with ElasticSearch

OpenMRS can run with an ElasticSearch backend instead of the built-in Lucene index. Not tested with
multi-tenancy.

```bash
docker compose -f docker-compose.yml -f docker-compose.override.yml -f docker-compose.es.yml up
```

If you change backend, rebuild the search index through Legacy UI -> Administration -> Search Index or the `searchindexupdate` REST endpoint.

### Running with Grafana

OpenMRS can run with Grafana for monitoring logs:

```bash
docker compose -f docker-compose.yml -f docker-compose.override.yml -f docker-compose.grafana.yml up
```

Grafana will be available at http://localhost:3000. Use admin as username and see docker-compose.grafana.yml for the initial password.

### Scheduler Dashboard

The scheduler dashboard can be accessed at http://localhost:9000 by default (user: admin / password: Admin123). It is enabled by default when running `docker compose up` command. It is configured in `docker-compose.override.yml`.

If you want to enable it in other environments, you need to set the following properties in `openmrs-runtime.properties`:

```bash
jobrunr.dashboard.enabled=true
jobrunr.dashboard.password=someStrongPassword
```

## Navigating the repository

The project tree is set up as follows:

<table>
 <tr>
  <td>api/</td>
  <td>Java and resource files for building the java api jar file.</td>
 </tr>
 <tr>
  <td>tools/</td>
  <td>Meta code used during compiling and testing. Does not go into any released binary (like doclets).</td>
 </tr>
 <tr>
  <td>web/</td>
  <td>Java and resource files that are used in the webapp/war file.</td>
 </tr>
 <tr>
  <td>webapp/</td>
  <td>files used in building the war file (contains JSP files on older versions).</td>
 </tr>
 <tr>
  <td>api/src/main/java/org/openmrs/tenancy/</td>
  <td>Tenant context and Hibernate tenant resolver.</td>
 </tr>
 <tr>
  <td>web/src/main/java/org/openmrs/web/filter/TenantFilter.java</td>
  <td>Resolves the tenant from the request host and pins the session to it.</td>
 </tr>
 <tr>
  <td>tenancy-poc/</td>
  <td>Proof-of-concept notes and isolation test output.</td>
 </tr>
 <tr>
  <td>pom.xml</td>
  <td>The main maven file used to build and package OpenMRS.</td>
 </tr>
</table>

## License

[MPL 2.0 w/ HD](LICENSE) © [OpenMRS Inc.](https://openmrs.org/)
