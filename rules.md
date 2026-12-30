# Wealth BSS: rules

Read this before changing code, config or deploys in this repo. It applies to every assistant and developer.

## Shared rules (all new Wealth projects)

Projects: `wealth-ui` (Next.js on Vercel), `wealth-bff` and `wealth-bss` (Spring Boot), `wealth-common` (shared library).
Plan and design: `wealth/docs/plans/2026-11-25-springboot-migration-plan.md` and `2026-11-25-wealth-migration-design.md`.
The old Node app in `wealth/` has its own `rules.md` (ledger, balances, interest). These rules do not change it.

### 1. The chain
- Browser → wealth-ui server → BFF → BSS → Neon Postgres and Redis. No step is skipped.
- Only wealth-ui talks to the BFF. Only the BFF talks to the BSS. Only the BSS talks to the database and Redis.
- The BSS address lives only in the BFF setting `WEALTH_BSS_BASE_URL`. It is never set in Vercel or the browser.
- The BSS runs as a systemd service `wealth-bss` (a Java jar, like the BFF) on `140.245.200.17`, bound to its private address `10.0.1.54:8081`. Nothing else runs on that server: no Docker, Caddy or tunnel. The BFF calls it directly (`WEALTH_BSS_BASE_URL=http://10.0.1.54:8081` in `/etc/wealth/bff.env`). Never use `localhost:18081` on the BFF server: that old local BSS is stopped and disabled.
- The BSS settings live in `/etc/wealth/bss.env` on that server (root only, never printed), so a deploy carries no secrets. The jar is `/opt/wealth/bss.jar` (the last one is `bss.jar.prev`); logs: `journalctl -u wealth-bss`.
- The BFF address lives only in the server-side Vercel variable `WEALTH_BFF_URL`. The browser never sees it or the JWT.

### 2. Never invent
- No table, column, API, validation, status value or business rule that is not in `docs/` or the code. If it is missing, ask.
- Check that a class, route or table does not already exist before adding one.
- Do not add dependencies, packages or configuration properties without being asked.

### 3. Secrets and personal data
- Never print, log, commit or paste keys, passwords, tokens, database URLs, `.env` files, private keys or customer data.
- List server settings by name only, from one named file. Never run `cat`, `sed` or a glob over `/etc/wealth/*` (it holds the JWT private key).
- Mask email addresses in logs.
- Never commit `application-prod.properties` with real values. Production values come from environment variables.

### 4. Approval before anything that changes something live
Ask first, every time, for: a push to GitHub, a deploy, a restart or stop of a service, a change to a server setting or Vercel variable,
a database change, a dependency change, and removing anything. A deploy approved once is not approval for the next one.

### 5. Branches, GitHub and deploys
- GitHub is not reachable from this laptop. Push only through the relay. From the repo root run
  `REPO=akashkarthi11/<repo> bash /c/karthi/UAB/wealth/scripts/relay-push-repo.sh development "<message>"` (add `dry` to list files first).
  The repo must be on the relay's allowed list (`GITHUB_RELAY_REPOS`); a 403 means it is not.
- Work and push on `development`. Never push `main` unless asked in that message.
- A push to `development` of `wealth-bff` or `wealth-bss` starts a deploy to Oracle. Say so before pushing.
- Commit first (the relay sends committed work only). Do not commit generated or foreign files.
- When the owner says "push": check wealth-bff, wealth-bss and wealth-common for commits newer than `refs/relay/development`, push only those through the relay, then check the live health of every service that deploys from them (the BFF and BSS deploy through their own CI). wealth-ui is not pushed to GitHub for now: the assistant only deploys it to Vercel after changes (commit locally first).
- The relay is the Vercel project `karthi-github-relay`. Nothing relay-related runs on the Oracle servers.

### 6. Code style (from the design doc)
- Layers follow GrowX. BFF: `contract → controller → validator → Feign client`. BSS: `contract → controller → service interface → service impl → DAO interface → DaoImple → query constants`.
- One `WealthFeignClient` in the BFF and one constants file per project. No inline SQL. Entities extend `GenericEntity`.
- APIs are `POST`, lowercase hyphenated URLs, `ApiResponse` envelope, `KarthiException` with an error code. Health checks are the one `GET` exception.
- Logging with `KarthiLogger`, no `{}` placeholders. Comments at most 2 lines, short and factual. No wildcard imports.
- No new packages, helper, mapper or factory classes unless asked.

### 7. Prove it, then say so
- Run the tests and report the totals before claiming something works. Never write "passed" without the output.
- After a deploy, check the live result (health URL or the changed route) and report what it returned.
- Report the commit hash and the branch for every commit and push.
- Say what was not checked.

### 8. Data safety
- No test touches the production database or Redis. Use a Neon branch or a test container.
- Schema changes go only through the existing migrations in `wealth/scripts/migrations` until the plan says otherwise. The BSS never runs DDL.
- Every table has the GrowX audit columns (`crtd_dt`, `crtd_by`, `updt_dt`, `updt_by`; migration 0054). A new table's migration ends with `SELECT wealth_add_audit('table');`, and `scripts/db/check-audit-columns.sql` must return 0 rows. System and cron writes are user 1.

### 9. Build and run (this laptop)
- Java: `JAVA_HOME` is Zulu 21. There is no `mvn` on PATH. Use the cached Maven under `~/.m2/wrapper/dists/apache-maven-3.9.11/*/bin/mvn`, offline (`-o`).
- Node is not installed. Run Node tools through Docker (`node:20-alpine`). With Git Bash set `MSYS_NO_PATHCONV=1`.
- Vercel deploy: `docker run ... node:20-alpine npx vercel@latest deploy --prod --yes`, with auth mounted from `C:/Users/THINKPAD/vercel-auth`.
- `curl` to some HTTPS hosts needs `--ssl-no-revoke` on this laptop.
- When `wealth-common` changes: build and install it first (`mvn -o -f wealth-common/pom.xml clean install`, tests green), then build `wealth-bss` and `wealth-bff` against it. Push `wealth-common` before them, because their CI builds it from GitHub `development`. A common change reaches the servers only when `wealth-bff` and `wealth-bss` are redeployed (ask first).

### 10. Cached reads and refresh through Kafka (the nexus)
Owner rule, 2026-11-27. Plan: `wealth/docs/plans/2026-11-27-nexus-cache-refresh-via-kafka-plan.md` (draft; the values below are the proposed defaults).
- Redis is reached **only through the BSS nexus API** (`com.wealth.bss.nexus`). No other class calls Redis directly. The login limiter, the request-context cache and the sync lock still do today; they move behind the nexus (plan D4).
- A heavy read, for example the total balance, is **not** computed from the tables on every call. The nexus returns it from Redis, stored as `{ data, fetchedAt }` under a key the **server** builds from the signed-in user's id. The client names what it wants (for example `totals`), never the key.
- **Fresh** (younger than the refresh time): return it. **Stale** (older): return it now and ask Kafka for a refresh. **Missing**: read the database once, store it, return it.
- A refresh is a Kafka message (topic `wealth.money-events`, header `eventType=cache.refresh`, message key = the cache key). The nexus consumer reads the database and writes Redis. One refresh per key at a time (a short lock key).
- **Hard refresh:** the dashboard Refresh button sends the same message forced (age ignored), limited per user, and the page asks again until `fetchedAt` is newer.
- **Refresh time:** an admin sets it in the Kafka card of Environment config (default 10 s, allowed 5 to 60). It needs a new migration (next free number) to survive a restart (owner approval and a snapshot first).
- After a user's own change, the affected key is refreshed or removed, so they see it at once.
- Redis or Kafka Inactive or down: see 10a. A screen never shows an error because either one is off.
- No values, passwords or tokens in Kafka messages or logs.

### 10a. Dynamic structure: every optional service has a built-in fallback
Owner rule, 2026-11-27.
- Redis, Kafka and any optional service added later can be **Active**, **Inactive** (the admin switch), not configured, or not answering. The BSS works the same in every case; only speed and sharing between instances change.
- **Kafka off:** the same work is done by a **direct internal call** to the service (in the BSS, same validation and transaction rules). It is never skipped and the request never fails because of it. Kafka carries refreshes and events only; no flow needs Kafka to be correct. A flow written for Kafka ships with its direct-call path in the same change, with a test that has Kafka off.
- **Redis off:** use the **internal (in-memory) cache** with the same keys, time to live and eviction. Login limits use in-memory counters and the sync lock an in-memory lock; a security limit is never dropped because Redis is off.
- The internal cache lives in one place, the nexus cache service (`IfNexusCacheService`, implemented by `NexusCacheServiceImple` in `com.wealth.bss.nexus`), next to the Redis code. The request-context cache, the login limits and the sync lock all use it and no other class calls Redis. A caller never knows which one ran, and no other class decides. It is per BSS instance, has a size cap and a time to live, and holds only what Redis would hold.
- Every eviction (role change, logout, password reset, a user's own change) clears **both** the Redis entry and the internal one.
- Switching back to Active needs no migration: Redis is used again, internal entries expire on their own.
- The fallback is logged once at WARN when it starts (no values) and every fallback has a test: service off, and service failing.


### 11. API usage counting (internal and external)
Owner rule, 2026-11-27. Plan: `wealth/docs/plans/2026-11-27-api-usage-counting-plan.md`.
- **Internal** usage is every finished request to our own APIs (BSS, and BFF as below), counted once where it is served by the shared interceptor (`ApiUsageRecorder` in `wealth-common`) under the **route template**, never the raw address. A rejected request (401) counts; an error forward (`/error`), `OPTIONS`, `/actuator/**` and the usage screen itself do not.
- **External** usage is every call we make to an outside API (Angel One, Gemini, Anthropic, Yahoo and later ones), counted once at the single place the call is made, per provider and endpoint name (`login`, `holdings`, `test`), with ok or failed and the time. Checks of our own Redis, Kafka and Postgres are not external usage.
- The BFF counts its own routes the same way and **reports them to the BSS every 15 seconds** with the shared service key (the BFF has no Redis); the screen lists BFF and BSS apart. The kinds are `bff`, `bss`, `external` and `job`.
- Every scheduled job runs inside `IfApiUsageService.runJob(name, work)`: a run is one call (worked or failed, with its time), and an outside call made inside the job is listed apart as `<provider> <endpoint> (job <name>)`. A new `@Scheduled` job without it is not counted, so it is not done.
- Counts are kept in memory, added to a Redis hash per IST day and kind (`wealth:usage:<yyyyMMdd>:<internal|external>`, atomic `HINCRBY`, 8-day expiry) every few seconds, and **saved to the database every 5 minutes**: the hash is moved aside, added to `wealth_api_usage` in one transaction with a batch ledger (`wealth_api_usage_batch`), then deleted. A batch id is never added twice.
- Redis Inactive or down: the counts stay in memory and are saved to the database directly (rules 10a). Counting never fails or slows a call, and a failure in it is swallowed.
- Only names, counts and milliseconds are stored: no user id, email, token or body.
- Any new outgoing call to an outside API must go through the one counted place for that provider (or add one), so the numbers stay complete.
- In the BSS that place is `ExternalApiCaller`: it sends the call, sets the time limit, counts it and gives every failure one code (`ExternalApiException`). The four brokers use it; new clients must, older ones move to it. Only reads may ask for its one retry, never a sign-in.
- A new broker implements `IfBrokerHoldingsService`, and `POST /broker/fetch-all` (every connected broker, then all holdings) includes it by itself.

### 12. Performance: what runs in the request, what runs behind it
Owner rule, 2026-11-28. Measured from the laptop: one Redis or Neon round trip is about 80 ms (58 to 112), so the number of trips a call makes **one after another** sets its time. On the Oracle server the trips are much shorter: judge a cache there, not here.
- **Count the trips.** Every new or changed endpoint states how many round trips it makes in a row (caller lookup 1, plus the data) and keeps them as few as it can. Never read the same data twice in one request.
- **Decide where the work runs:**

| Work | Where |
|---|---|
| The answer the caller waits for, security and session checks, money writes and their audit | In the request, synchronous |
| Independent reads of one request | In parallel, not one after another |
| Storing a cache copy after a miss, counting usage, non-critical side effects | In-process background (the nexus executor). It never delays or fails the call; a failure is swallowed and logged at WARN |
| Refreshing a stale heavy read, events another instance or a later step needs, work that must survive a restart | Kafka (rule 10), with its direct-call fallback when Kafka is off (rule 10a) |

- **Never in the background:** anything the response, a permission check or a change the user must see at once depends on. A background write must be harmless if it lands late (versioned key or short time to live) and if it never runs.
- **Heavy reads** (over about 300 ms warm) go through the nexus (rule 10) with a time to live and an eviction on every write that changes them. The first call may be slow; the repeat must not be.
- **Cache scope:** private data is cached per user; one shared copy only for data that is the same for everyone (account types, menus per role). Do not add a version read to shared data.
- **Prove a cache before keeping it.** Report first-call and repeat-call times on the same machine. A cache that does not beat the database trip is not added (`users/me`, 2026-11-28: Redis 81 ms against a 80 ms query, so it was removed).
- **Screens:** load one data set once per page and share it with every component (do not call `accounts/list` from each one); load independent data in parallel; show the data already held first and refresh quietly; page long lists.
- **Measure** with the BSS log line `API END ... Time=` and the API usage screen. Over 300 ms warm is slow and needs a reason in the change.


### 13. The balance shown: the latest evidence plus the transactions after it
Owner rule, 2026-11-29. It replaces "a transaction never changes a balance" for what is **shown**; what is **stored** is unchanged.
- A balance row is never written because a transaction was saved, accepted, deleted or dismissed. Balance rows still come only from bank evidence (verified, reported, pending reconciliation).
- The balance shown for an account is its latest balance plus the net move of its transactions dated after that balance's day (India time), marked **Estimate**. A newer balance replaces the estimate, so nothing is counted twice, and a delete or a dismissal moves the balance back by itself.
- **Counted:** every saved transaction on the account, including one waiting for review. **Not counted:** a duplicate or dismissed one, a foreign-currency account, an account with no balance yet, a balance waiting for reconciliation, and a broker account (valued by its holdings).
- **Bank account:** income adds; expense, investment and loan payment subtract. A transfer moves nothing, because the row names only one account. **Card or loan account:** spending adds to what is owed; every other kind moves nothing.
- One query does it (`FIND_BALANCE_MOVEMENTS_BY_USER`, applied in the accounts overview). A change to the user's transactions drops the cached accounts overview (rule 10), so the balance changes at once.

## wealth-bss rules
- The BSS owns business rules, database access, jobs and provider calls. It is reached only from the BFF.
- Base path `/wealth-service/api/v1/<module>/<action>`. The `-service` marker is already in the base, so module names carry no suffix.
- The BSS never runs DDL (`spring.sql.init.mode: never`). It checks the migration version at startup and refuses to start if the schema is behind.
- Only one BSS instance runs scheduled jobs. Interest is written only by the nightly job, never from screenshots or other routes.
- The Angel One holdings fetch is started by the BFF (`BrokerSyncJob`, once a minute, shared service key, `POST /internal/broker/sync-due`) but runs in the BSS, which holds the logins. It fetches a user only on weekdays 09:15 to 15:30 IST, when that user's own interval (1, 5, 10, 15, 30 or 60 minutes, default 10, saved beside their auto-fetch switch) has passed, and not when the holdings were identical in 3 or more runs over 30 minutes (a holiday: paused until the next weekday). The cash balance row is written only when the cash changed. There is no daily 18:30 fetch. The job's on/off switch, default interval, allowed intervals and holiday guard are kept by an admin in Settings > Environment > Jobs (row `job_broker_fetch` of `wealth_settings`, migration 0083), saved before they are used and kept after a restart; the BSS never reads them from constants once saved.
- The Gmail timed read is started the same way: the BFF (`GmailSyncJob`, once a minute, `POST /internal/gmail/sync-due`) only ticks; the BSS starts the existing background read (alerts and statements, kind `all`) for each user who switched it on and whose own interval (5, 15, 30 or 60 minutes, default 15) has passed since their last read began, never while one is running. All day, no holiday guard. Its on/off switch, default and allowed intervals are kept by an admin in Settings > Environment > Jobs (row `job_gmail_fetch` of `wealth_settings`, migration 0084).
- A user can connect up to five Gmail mailboxes (`gmail-user`, then `gmail-user-2` to `gmail-user-5`, migration 0086). The first row holds the user-level data (statement passwords, timed read switch, last read results, sync state); every read goes through all connected mailboxes, a mail of the others is kept as `slot:id` (alert reference `gmail:<slot>:<id>`), and the same address is never connected twice.
- Any role can be given any menu in Settings > Menus by role. The `admin_only` flag of a menu row only means "off by default"; the screens that used to be admin only (Environment, Connections > Common, SMS senders, API usage, Menus by role, Users, Reset a password, Records) and their APIs check `requestContextService.requireMenu(<menu key>)` (the admin always passes, a role needs the key in its saved list), never the admin role. Every user adds and manages their own bank and investment accounts and holdings (add, balance, fixed-deposit terms, close and reopen; owner decision 2026-12-30). Admin actions inside menus every user has (price history, stock evidence, Stock Advisor settings) still use `requireAdmin()`. Only an admin can make an admin, change an admin's role or reset an admin's password. A new admin screen takes a menu row and `requireMenu` with its key.
- The daily stock evidence job is started the same way (`StockEvidenceJob` in the BFF, once a minute, `POST /internal/evidence/run-due`). The BSS runs it once on each weekday after the admin's start time (default 17:00 IST, 16:00 to 23:59), in order, waiting for each step: the Angel One price history of every held share (signed in as the admin who owns the Angel One connection row), then the evidence collection (statements, announcements, technical figures). One run a day, kept by a lock named by the date. Its on/off switch and start time are kept by an admin in Settings > Environment > Jobs (row `job_evidence`, migration 0085). The advisor pack and gate are not part of the job: the AI agent reads them per stock.
- Interest is worked out by the nightly job (`InterestJob` in the BFF ticks once a minute, `POST /internal/interest/run-due`; after 01:30 IST the BSS runs once a day, lock named by the date) for every user who has an account set up on the Interest screen. `InterestEngine` does the arithmetic: interest of a day = principal x rate / 365 (366 in a leap year), 8 decimals, from the day after the last ledger row through yesterday (at most 90 days back). A savings or current account accrues from its latest verified or accepted balance no older than the account's limit (an own account 60 days, a published product 2 days); a fixed deposit from its terms until the day before maturity, compounded every quarter by default when cumulative. Ledger rows are only appended: a changed result is a correction row (revision + 1) for the last 30 days, and a bank-confirmed day is never changed. The income entries follow from the ledger (category Interest, one reference each, never counted twice): a daily account has one entry a day (default) or one a month updated each night, an account paid monthly to yearly one per period on the day it is paid, a deposit one per payout (into the chosen savings or current account) or one at maturity, and only payments of the last 30 days. No balance row is written for interest; the balance shown moves by itself (rule 13). The screen (`/interest/view`, `/interest/accounts/update`) only sets up an account (rate in percent a year, how it is paid, period start, record mode, oldest balance, pause, deposit terms, payout account) and previews; it never writes interest. The tables `wealth_interest_*` came with migrations 0005, 0008, 0009, 0034 and 0035; the job has no on/off switch in Environment yet.
- Provider keys stay server-side. Do not expose them or return them in responses.
- Request cache keys and TTLs stay the same as the Node app while both serve traffic.
- A push to `development` builds and tests the jar, copies it to the server, restarts `wealth-bss` and checks `http://10.0.1.54:8081/actuator/health` (db and redis UP); a failed check puts the previous jar back.
- A savings account can be linked to a credit card (`wealth_accounts.combined_card_id`, migration 0092) when the bank shows both as one figure (Roarbank / Unity SFB). A balance recorded on it keeps only the part above the card's available credit (limit less billed and unbilled, never below zero); the saved balance is therefore the savings, and interest runs on it unchanged.
