# 15. API: providers, managers, locations, service areas

Status: built (branch `feature/providers`, API step 2). Schema: [12-data-model.md](12-data-model.md) section 3 and 4, migration `V9__providers.sql`. Requirements: [02-provider-and-course.md](02-provider-and-course.md). Code: the areas `provider` and `location` (`controller/<area>`, `service/<area>` + `service/<area>/impl`, `dto/<area>`), `service/activitylog/ActivityLogService`.

Every endpoint needs a logged-in account with a **verified email** (doc 13). JSON only, unknown fields are 400 `INVALID_REQUEST`. No `/me`: ids are in the path and checked on the server. Request bodies are explicit DTOs: owner, plan, logo, ids and `source` of a transit stop can never be set by the client.

## Permissions

| Action | OWNER | STAFF | Manager of another provider / USER | ADMIN |
|---|---|---|---|---|
| Create a provider | only a `PROVIDER_MANAGER` account that manages none yet (becomes OWNER) | | | no (403) |
| Read provider, locations, transit stops, service areas | yes | yes | 403 `FORBIDDEN` | yes |
| Edit provider, locations, transit stops, service areas; address search (geocode) and transit stop suggestions | yes | **yes** (owner decision 2026-12-06, built; one exception: changing `monthlySummaryEmail`, see the field table) | 403 `FORBIDDEN` | yes |
| List managers, invite, revoke an invitation, change a role, remove a manager | yes | 403 `OWNER_ONLY` | 403 `FORBIDDEN` | yes |
| Leave the provider | yes (not the last owner) | yes | | |
| Delete the provider | yes, with re-authentication | 403 `OWNER_ONLY` | 403 `FORBIDDEN` | no (403 `OWNER_ONLY`) |
| Accept an invitation | a verified `PROVIDER_MANAGER` account whose email is the invited one, not yet in a provider | | | |

- Roles come from the database on each request (`@access.isProviderMember / isProviderOwner`). A **random or foreign provider id answers 403 for everyone**, so provider ids cannot be probed. Only an admin gets 404 `PROVIDER_NOT_FOUND`.
- A location, transit stop or invitation is always looked up **together with the provider id of the path**. Another provider's id gives 404 (`LOCATION_NOT_FOUND`, `TRANSIT_STOP_NOT_FOUND`, `INVITATION_NOT_FOUND`), never data.
- Provider pages are **not public yet**: guests and users cannot see them. Public provider pages come with search (step 5).

## Endpoints

| Endpoint | Who | Answer |
|---|---|---|
| `POST /api/v1/providers` | manager | **201** provider |
| `GET /api/v1/providers/{providerId}` | member, admin | 200 provider |
| `PUT /api/v1/providers/{providerId}` | member (owner or staff), admin | 200 provider (full replace, needs `version`) |
| `POST /api/v1/providers/{providerId}/deletion-code` | owner | 202, only for accounts without a password |
| `DELETE /api/v1/providers/{providerId}` `{password?, code?}` | owner | 204 |
| `GET /api/v1/accounts/{accountId}/provider` | self, admin | 200 provider, or 404 `NO_PROVIDER` |
| `GET /api/v1/providers/{providerId}/members` | owner, admin | 200 `[{accountId, firstName, lastName, email, role, joinedAt}]` |
| `PUT /api/v1/providers/{providerId}/members/{accountId}` `{role}` | owner, admin | 200 member |
| `DELETE /api/v1/providers/{providerId}/members/{accountId}` | owner removes; any member leaves (own id) | 204 |
| `POST /api/v1/providers/{providerId}/invitations` `{email, role}` | owner, admin | **201** `{id, email, role, expiresAt, createdAt}` (never the token) |
| `GET /api/v1/providers/{providerId}/invitations` | owner, admin | 200 open invitations (not accepted, not revoked, not expired) |
| `DELETE /api/v1/providers/{providerId}/invitations/{invitationId}` | owner, admin | 204 (revoke) |
| `POST /api/v1/provider-invitations/accept` `{token}` | the invited manager account | 200 provider |
| `GET /api/v1/providers/{providerId}/locations` | member, admin | 200 list |
| `POST /api/v1/providers/{providerId}/locations` | member, admin | **201** location |
| `GET / PUT / DELETE /api/v1/providers/{providerId}/locations/{locationId}` | read and write: member, admin | 200 / 200 (needs `version`) / 204 |
| `POST /api/v1/providers/{providerId}/locations/geocode` `{addressLine, neighborhoodId}` | member, admin | 200 `{candidates, attribution}`, nothing saved |
| `GET /api/v1/providers/{providerId}/locations/{locationId}/transit-stops` | member, admin | 200 list |
| `GET .../locations/{locationId}/transit-stops/suggestions` | member, admin | 200 `{radiusM, suggestions, attribution}`, nothing saved; 409 `COORDINATES_REQUIRED` without a pin |
| `POST .../locations/{locationId}/transit-stops` | member, admin | **201** stop |
| `DELETE .../locations/{locationId}/transit-stops/{stopId}` | member, admin | 204 |
| `GET /api/v1/providers/{providerId}/service-areas` | member, admin | 200 `[{districtId, districtName, cityId, cityName}]` |
| `PUT /api/v1/providers/{providerId}/service-areas` `{districtIds}` | member, admin | 200 the new list |

## Provider

Create and update take the same body (`ProviderRequest`); `version` is required on update and ignored on create.
**Public data (Q60, Q62).** The provider's own `phone` and `email` are shown on the public provider page and the public course page (doc 18), so tell providers in the UI that these are public contact details. `ProviderResponse` has a read-only `active` flag (default true; admins switch it with `POST /api/v1/admin/providers/{providerId}/deactivate` and `/activate`, step 9b, [doc 23](23-api-admin.md)); `active = false` hides the provider and its courses from all public routes, and a request body that contains `active` is a 400.

| Field | Rule |
|---|---|
| `providerType` | required: `CLUB`, `SCHOOL`, `MUNICIPALITY`, `INDIVIDUAL`. **`SCHOOL` covers sports schools and also music and art schools, course centres and *dershane*s** (one type, decided 2026-12-02). The type can be changed on update |
| `name` | required, at most 150 |
| `phone`, `email` | **at least one** (400 `CONTACT_REQUIRED`). Phone: a Turkish number in any usual notation (`0532 123 45 67`, `+90 (532) 123-45-67`, `05321234567`, `0212 ...`), stored as **E.164 `+90XXXXXXXXXX`**, otherwise 400 `INVALID_PHONE` (foreign numbers too). Email: valid address, stored lower-case |
| `website` | absolute `http://` or `https://` URL with a host, at most 300, no `user:pass@`, ASCII only (an IDN is sent in punycode). Else 400 `INVALID_URL` |
| `socialLinks` | map, at most 10 entries, keys **`instagram, facebook, x, youtube, tiktok, linkedin, other`** (`other` for anything else, for example a blog), each value an http(s) URL as above. Unknown key: 400 `UNKNOWN_SOCIAL_LINK_KEY`. Stored as jsonb |
| `description` 5000, `workingHoursText` 300, `activitiesText` 2000 | optional plain text. **Never rendered as HTML**. **`workingHoursText` is the free note ("Ek not", for example "Arife günleri 13:00'e kadar") from 2026-12-07**; the opening hours themselves are `workingHours` below. The name stays so the live web app keeps working |
| `workingHours` | optional structured working hours (V32, owner decision 2026-12-07), see "Working hours" below. **On create** null or left out = not set. **On update (PUT) null or left out keeps the stored hours**, like `monthlySummaryEmail` (the one other exception to the full replace); there is no clearing through this endpoint |
| `ageMin`, `ageMax` | 0 to 120; `ageMin <= ageMax` (400 `INVALID_AGE_RANGE`) |
| `activeAthleteCount` | 0 to 1 000 000 |
| `worksWithDisabilities` | optional |
| `disabilityApproach` | `INCLUSIVE`, `DISABILITY_SPECIFIC`, `BOTH`. **Required when `worksWithDisabilities` is true** (400 `DISABILITY_APPROACH_REQUIRED`) |
| `disabilityTypes` | from the `DisabilityType` list. **At least one when `worksWithDisabilities` is true** (400 `DISABILITY_TYPES_REQUIRED`) |
| `disabilityOtherText` | at most 200. **Required when `OTHER` is selected** (400 `DISABILITY_OTHER_TEXT_REQUIRED`), not allowed otherwise |
| `staffExperienceText`, `disabilityNotes` | at most 2000 |
| (consistency) | approach, types and other-text without `worksWithDisabilities = true`: 400 `DISABILITY_INFO_INCONSISTENT`. There is no "none" approach in the enum: "no disability work" means `worksWithDisabilities` false or empty |
| `keyPeople` | at most 20 `{name (required), title, phone, email}`, **only for `CLUB` and `SCHOOL`** (400 `KEY_PEOPLE_NOT_ALLOWED` otherwise). The list is replaced as a whole |
| `monthlySummaryEmail` | optional boolean, **default true** (V18): the provider's owners get the PDF summary report by email on the 1st of each month ([doc 24](24-api-exports.md) section 7). **Left out on update it keeps its value** (the one exception to the full replace). Read in every `ProviderResponse`; only an OWNER or an admin can **change** it (STAFF: 403 `OWNER_ONLY` when the sent value differs from the current one; a STAFF update that leaves it out or sends the same value is fine, since STAFF may edit the rest of the provider since 2026-12-06; this is the stricter reading of that decision, because the mail goes to the owners). The mail goes to the owner accounts, never to the public `email` of the provider |

The update is a **full replace**: a field left out is cleared (the disability fields and the key people included), except `monthlySummaryEmail` and `workingHours`, which keep their value when left out. Not part of it: plan (always `DEFAULT` for now), logo (images are not built yet, `logoImageId` is always null), locations and service areas (own endpoints).

The response also has `myRole` (the caller's own role, null for an admin who is not a member), `planCode`, `createdAt`, `updatedAt` and **`completeness`**:

```json
"completeness": { "complete": false, "missing": ["PRIMARY_LOCATION"] }
```

| Type | Complete when | `missing` otherwise |
|---|---|---|
| `CLUB`, `SCHOOL`, `MUNICIPALITY` | there is a primary location | `PRIMARY_LOCATION` |
| `INDIVIDUAL` | a primary location **or** a service area (a district implies its city) | `PRIMARY_LOCATION_OR_SERVICE_AREA` |

Creating is never blocked by this: a provider is created first, then its locations are added. Step 3 (courses) refuses to publish a course while `complete` is false, through `ProviderService.completeness(providerId)`. Contact is enforced at creation, accessibility answers per location.


### Working hours (V32, owner decision 2026-12-07)

Free text for opening hours was replaced by **one entry for each of the 7 days** and **one flag for public holidays**. One time range per day (no lunch-break split). `workingHoursText` stays as the optional free note ("Ek not").

Request (`ProviderRequest.workingHours`, create and update) and the same shape in `ProviderResponse` and in the public provider page ([doc 18](18-api-search.md), `PublicProviderResponse`), and so in the admin edit answer:

```json
"workingHours": {
  "days": [
    { "day": "MONDAY",    "open": true,  "opensAt": "08:00", "closesAt": "17:00" },
    { "day": "TUESDAY",   "open": true,  "opensAt": "08:00", "closesAt": "17:00" },
    { "day": "WEDNESDAY", "open": true,  "opensAt": "08:00", "closesAt": "17:00" },
    { "day": "THURSDAY",  "open": true,  "opensAt": "08:00", "closesAt": "17:00" },
    { "day": "FRIDAY",    "open": true,  "opensAt": "08:00", "closesAt": "17:00" },
    { "day": "SATURDAY",  "open": false, "opensAt": null, "closesAt": null },
    { "day": "SUNDAY",    "open": false, "opensAt": null, "closesAt": null }
  ],
  "publicHolidaysClosed": true
},
"workingHoursText": "Arife günleri 13:00'e kadar"
```

| Rule | Detail |
|---|---|
| Null | `workingHours` is `null` in the answer when the provider has no structured hours (every provider before V32, and after clearing). `workingHoursText` is then the only information |
| Given | **All 7 days, each once** (any order in the request, always Monday to Sunday in the answer) and `publicHolidaysClosed` (true = closed, false = open) are required |
| Open day | `open: true` needs `opensAt` and `closesAt`, `HH:mm` (24 hours, `00:00` to `23:59`, minutes allowed, a time like `8:00`, `24:00` or `08:00:00` is refused), and `closesAt` **later than** `opensAt` (no ranges over midnight) |
| Closed day | `open: false` takes **no** times (both null or left out) |
| Update | a full replace like the rest of `ProviderRequest`, with one exception, the same as `monthlySummaryEmail`: **`workingHours` left out or null keeps the stored hours unchanged** (the live web form does a full PUT without the field, so it never wipes them). **There is no clearing through this endpoint**; the web picker always sends all 7 days. A given object replaces the seven days and the flag as a whole. On create, left out or null means not set |
| Errors | **400 `WORKING_HOURS_INVALID`** for every rule above. The message is fixed text with the field path (for example `workingHours.days[2].closesAt must be later than opensAt.`), never a sent value; the error body has no separate details field in this project. An unknown day name (`"FUNDAY"`) is 400 `INVALID_REQUEST` (the JSON cannot be read), a note over 300 characters is 400 `VALIDATION_FAILED` |
| Who | the same as the rest of the provider: OWNER, STAFF and admins edit it (STAFF may since 2026-12-06) |
| Activity log | `PROVIDER_UPDATED` lists `workingHours` in `fields` when any day or the holiday flag changed (no per-day diff, no values) |
| Search | none. There is no search filter by hours, the data is only part of the public provider answer |
| Admin edit | `PATCH /api/v1/admin/providers/{providerId}` ([doc 23](23-api-admin.md) section 6) keeps the hours unless `changes` contains `workingHours`: an object sets them (the owner's rules above apply), **null clears them** (internal path `ProviderService.updateReplacingWorkingHours`; the owner's PUT keeps them) |
### One provider per account
`provider_member` has `UNIQUE (account_id)` (Q-DM1). Creating a second provider, or accepting an invitation while managing one: 409 `ALREADY_PROVIDER_MEMBER`. After leaving or after the provider is deleted the account can start again.

### Optimistic locking
`provider` and `location` have a `version`. `PUT` must send the version it read; a different one gives **409 `STALE_VERSION`** and changes nothing, a missing one 400 `VERSION_REQUIRED`. Every successful update bumps the version (also when only key people or answers changed), and so does a location losing its primary flag to another one. A race caught by the database gives the same 409.

## Locations

`LocationRequest` (create and update, `version` on update):

| Field | Rule |
|---|---|
| `label` | optional, 100 |
| `addressLine` | optional, 300 (blank counts as empty). Needed when `showExactAddress` is true (400 `ADDRESS_REQUIRED`) |
| `districtId` | required, must exist (400 `UNKNOWN_DISTRICT`). The response has district and city names |
| `neighborhoodId` | **required**, must belong to that district (400 `UNKNOWN_NEIGHBORHOOD`; missing is 400 `VALIDATION_FAILED`) |
| `latitude`, `longitude` | optional, but both or neither (400 `COORDINATES_INCOMPLETE`). Given: inside a bounding box of Turkey (35.5 to 42.5 N, 25.5 to 45.0 E), else 400 `LOCATION_OUTSIDE_TURKEY`, and within 60 km of the district centre, else 400 `COORDINATES_OUTSIDE_DISTRICT` (see "Pin rules"). Missing: the district centre is stored and `hasCoordinates` is false (400 `COORDINATES_REQUIRED` if the district has no centre). Stored as `geography(Point, 4326)`. The provider never types them: they come from the suggested pin (geocode route) that the provider drags on a map |
| `showExactAddress` | optional, default false (Q61). When true the public pages and search cards show label, address and coordinates of this venue (doc 18). Needs `addressLine` (400 `ADDRESS_REQUIRED`) **and a pin: `latitude` + `longitude` (400 `COORDINATES_REQUIRED`)** |
| `primary` | optional, default false. **At most one per provider**: setting it clears it on the provider's other locations in the same transaction. The first location is **not** made primary automatically; a CLUB / SCHOOL / MUNICIPALITY stays incomplete until one is marked |
| `accessibility` | object `{STEP_FREE_ACCESS, LIFT_OR_SINGLE_FLOOR, ACCESSIBLE_TOILET, ACCESSIBLE_CHANGING_ROOM, ACCESSIBLE_PARKING}`, **every one must be true or false**. Missing or null: 400 `ACCESSIBILITY_INCOMPLETE`, the message lists the missing feature names. An unknown feature name is 400 `INVALID_REQUEST` |
| `otherAccessibilityText` | optional, 500 |

At most 30 locations per provider (409 `LOCATION_LIMIT_REACHED`). The response carries `accessibility` (a map), `transitStops`, `primary` and `hasCoordinates`. "Answer the new question" for features added later is a future concern: today all five are required.

**Deleting a location** removes its accessibility answers and transit stops (database cascade). **A location used by a course that is not archived cannot be deleted: 409 `LOCATION_IN_USE`** (step 3). Archived courses do not block it: they are detached and become `TO_BE_AGREED`.

### Address to pin suggestion (geocoding)

`POST /api/v1/providers/{providerId}/locations/geocode`, every member of the provider or an admin (STAFF may, like for saving a location, since 2026-12-06). Body `{addressLine (required, 300), neighborhoodId (required)}`; the district and the city come from the neighbourhood (400 `UNKNOWN_NEIGHBORHOOD` when it does not exist). Answer 200:

```json
{ "candidates": [ { "lat": 40.9912, "lng": 29.0312, "label": "5, Test Sokak, Moda, Kadıköy, İstanbul", "precision": "HOUSE" } ],
  "attribution": "© OpenStreetMap contributors" }
```

- **Suggestions only. Nothing is saved.** The providers never type coordinates: the UI shows the first candidate as a pin on a map, the provider drags it to the right spot, and the final `latitude` / `longitude` travel with the normal location create or update. Show the attribution wherever the suggestions or the map are shown.
- **Source:** OpenStreetMap Nominatim `/search`, called **from our server only** (`GeocodingClient`, implementation `NominatimGeocodingClient` with Spring's `RestClient`). The query is `<addressLine>, <mahalle> Mahallesi, <ilçe>, <il>` with `countrycodes=tr`, `format=jsonv2`, `addressdetails=1`, `limit=5`, `accept-language=tr`. **Only this typed address text and the place names leave our server**, never account data (doc 07).
- `precision` is read from the OSM result type: `HOUSE` (a house number, a building or a named place), `STREET` (a road), `NEIGHBORHOOD` (mahalle, suburb, village), `DISTRICT` (anything bigger).
- **Inside the chosen city only (the check).** A candidate is kept when (1) the province code OSM reports for it (`ISO3166-2-lvl4`, for example `TR-34`) equals the chosen city's plate code, **and** (2) its point is within **60 km** of the district's centre point (doc 12 `district.centroid`). A candidate without a province code is judged by the distance alone; a district without a centre is judged by the province code alone; a candidate that can be checked by neither is dropped. Points outside Turkey's bounding box are dropped. Duplicate points are merged. At most 5 are returned, the best match first; an empty list is a normal answer (the UI then centres the map on the district and the provider places the pin by hand). Why 60 km: see "Pin rules" below.
- **Nominatim usage policy.** (a) One request a second for the whole app: a global throttle (`kursbul.osm.nominatim-min-interval`, 1 s) gives callers consecutive slots; a caller that would wait longer than about 2 s (`kursbul.osm.max-wait`) is answered **503 `GEOCODER_BUSY`** (with `Retry-After`). (b) Identifying `User-Agent: Kursbul/1.0 (+https://kursbul.app)`, no personal email. (c) Results are cached in memory for 24 h (`kursbul.osm.geocode-cache-ttl`), bounded to 2000 entries (`kursbul.osm.cache-max-entries`, least recently used goes first), keyed by the normalised query (case, accents and spacing folded); a cache hit needs no slot. (d) Timeouts: connect 3 s, read 5 s. (e) Any failure (network, timeout, bad status, unreadable answer, the switch off) is **502 `GEOCODER_UNAVAILABLE`** with our own message, never upstream text; the UI falls back to placing the pin by hand.
- **Per-account limit:** `kursbul.rate-limit.geocode-per-account-per-hour` (default 30), 429 `TOO_MANY_REQUESTS`. Counted before the cache, so cache hits count too.
- **Switch:** `kursbul.osm.enabled` (default true) and `kursbul.osm.nominatim-url` (default `https://nominatim.openstreetmap.org`). With `enabled=false` the real client refuses to call out (502). The test profile switches it off and the tests use a stub (`FakeGeocodingClient`): **no test ever calls the network.**
- Logs hold the provider id and the numbers of results found and kept, never the address text or the coordinates.

### Pin rules (V22)

- **A venue that shows its exact address must have a real pin.** `showExactAddress = true` without `latitude` and `longitude` is **400 `COORDINATES_REQUIRED`** (create and update). One coordinate alone stays 400 `COORDINATES_INCOMPLETE`.
- Given coordinates must be inside Turkey's bounding box (400 `LOCATION_OUTSIDE_TURKEY`, 35.5 to 42.5 N, 25.5 to 45.0 E) **and within 60 km of the chosen district's centre point** (400 `COORDINATES_OUTSIDE_DISTRICT`; skipped for the few districts without a centre). The numbers: district centres are one representative point (usually the district seat, GeoNames). The widest rural districts reach roughly 50 km from their seat, Istanbul districts about 40 km, while the centres of neighbouring provinces are further apart than 60 km. So 60 km lets every real venue through and catches the mistake the check is for, a pin in another city (or a district picked wrongly). It is a sanity check, not a border check.
- **`has_coordinates`** (`LocationResponse.hasCoordinates`) is set on **every save**: true only when the request carried latitude and longitude, false when the district centre was stored. An update is a full replace, so leaving the coordinates out clears it. V22 backfilled it (true where `geo` is not within 1 m of the district centre).
- **Existing rows** that show the exact address but have no coordinates (created before V22) **keep working** (the course page still shows label and address) but are **not on the public map** (doc 18); their next update (any change, `PUT` is a full replace) must send coordinates or switch the address off.

### Transit stop suggestions

`GET /api/v1/providers/{providerId}/locations/{locationId}/transit-stops/suggestions`, every member or an admin (the **same guard as the add-transit-stop route**, open to STAFF since 2026-12-06, like reading the saved stops). The location is looked up together with the provider id (another provider's location is 404). **Only for a location with `has_coordinates`**, otherwise **409 `COORDINATES_REQUIRED`** (the district centre is not a place to look around). Answer 200:

```json
{ "radiusM": 800,
  "suggestions": [ { "name": "Kozyatağı", "mode": "METRO", "distanceM": 350, "lineRefs": ["M4"], "wheelchair": "YES", "osmRef": "node/123", "alreadyAdded": false } ],
  "attribution": "© OpenStreetMap contributors" }
```

- **Source:** OpenStreetMap Overpass API (`kursbul.osm.overpass-url`, default `https://overpass-api.de/api/interpreter`; `TransitLookupClient`, implementation `OverpassTransitLookupClient`). **One `around:` query** (radius `kursbul.osm.transit-radius-m`, 800 m) for named `railway=station|halt|tram_stop`, `station=subway`, `public_transport=station|platform`, `highway=bus_stop` and `amenity=ferry_terminal` (nodes, ways and relations). Only the venue's coordinates go out.
- **Mode** from the tags: tram stop = `TRAM`; subway or light rail = `METRO`; bus stop (or `bus=yes`) = `BUS`; ferry terminal (or `ferry=yes`) = `FERRY`; railway station or halt = `TRAIN`; a platform with none of these = `OTHER`. `wheelchair=yes` is `YES`, `no` is `NO`, anything else (also `limited`) `UNKNOWN`.
- **Line numbers** come from the route relations (bus, trolleybus, tram, subway, light rail, train, ferry) that have the stop as a **node member**, read in the same query (`rel(bn)`), so it costs no extra request. A stop that is only an area, or that no route relation lists, has an empty `lineRefs`: the lines are best effort, the provider can type them when keeping the stop.
- **Grouping:** one named stop of one mode appears once (name compared without case, accents and spacing): the nearest part gives `osmRef` and the distance, the line numbers of all parts are merged (at most 10, each at most 20 characters, numbers in number order). Stops beyond the radius are cut. Sorted by `distanceM` (straight line from the pin), at most **20**.
- **`alreadyAdded`** is true when the location already has a saved stop with the same name and mode (the table keeps no OSM id, so the match is by name and mode).
- **Same client rules as geocoding:** app-wide throttle of one request every 2 s (`kursbul.osm.overpass-min-interval`; a caller that would wait longer than about 2 s gets **503 `TRANSIT_LOOKUP_BUSY`**), the same `User-Agent`, connect 3 s / **read 10 s** (Overpass is slower than Nominatim), in-memory cache **per pin for 7 days** (`kursbul.osm.transit-cache-ttl`, rounded to 5 decimals), failures are **502 `TRANSIT_LOOKUP_UNAVAILABLE`** without upstream text, per-account limit `kursbul.rate-limit.transit-suggestions-per-account-per-hour` (default 60). Tests use a stub (`FakeTransitLookupClient`).
- **No automatic saving.** The provider ticks the stops to keep and sends each through the **existing** add route below with the suggestion's data and `source = OSM`.

### Transit stops

`POST .../locations/{locationId}/transit-stops` body `{stopName (required, 150), mode (METRO, BUS, TRAM, FERRY, TRAIN, OTHER), lineRefs (at most 10, each 20), distanceM (0 to 100000), wheelchair (YES, NO, UNKNOWN, default UNKNOWN), source (optional: MANUAL, the default, or OSM)}`. `source = OSM` means the provider took the stop over from a suggestion; **GTFS is refused (400 `INVALID_TRANSIT_SOURCE`)**. The server always stores **`confirmedByProvider = true`** (the provider sending it is the confirmation, a client cannot send it) and sets `refreshed_at` to now for `OSM`. At most 30 per location (409 `TRANSIT_STOP_LIMIT_REACHED`). **The public course page shows saved (confirmed) stops only.** Today no public answer carries transit stops at all (doc 18); when one does, it reads the saved rows, and every saved row is confirmed because suggestions are never stored. City transit feeds (`GTFS`) are a later step ([research/public-transport-data.md](research/public-transport-data.md)).

## Service areas
`PUT` replaces the whole list: `{ "districtIds": [..] }`, at most 50, duplicates ignored, every id must exist (400 `UNKNOWN_DISTRICT`, nothing changes), empty list clears. Allowed for every provider type; only an `INDIVIDUAL` uses it for completeness.

## Managers and invitations

- **Roles:** `OWNER`, `STAFF` (doc 02). At least one owner always exists: removing, demoting or leaving as the last owner is **409 `LAST_OWNER`**. Changes lock the provider row, so two owners cannot demote each other at the same time.
- **Removing a manager** only removes the membership; the account stays (and can open or join another provider). Their sessions are not touched; they lose access at once because roles are read from the database.
- **Invite:** an owner posts `{email, role}`. The server stores a **hash** of a random 256-bit token (HMAC with the pepper, like refresh tokens), valid **7 days**, and emails the raw token (Turkish and English text, no link yet: the client takes the token). The response never contains it. Inviting the same address again **replaces** the open invitation (old token dies), which is also how to resend. At most 50 open invitations per provider (409 `TOO_MANY_INVITATIONS`). Rate limits: per provider (the "resend per IP" numbers) and per recipient address (the "resend per account" numbers), see doc 13.
- **No existence leak:** the invite call does not say whether the address already has an account or already manages a provider. That is only checked on accept.
- **Accept:** the invitee, logged in with a verified `PROVIDER_MANAGER` account, posts `{token}`. The account's email must equal the invited one (403 `INVITATION_EMAIL_MISMATCH`, the invitation stays usable for the right account). Unknown, expired, revoked or used token: the same **400 `INVALID_INVITATION`**. The account already manages a provider: 409 `ALREADY_PROVIDER_MEMBER`. Accept attempts are rate limited per IP and account (the code-attempt numbers).
- Local and test profiles do not send mail: the logging sender writes `invitation for provider <uuid>: <token>` (the token on purpose, never the address).
- Plan limits (`MAX_MANAGERS`) are not checked yet: the `DEFAULT` plan is unlimited, and `EntitlementService` comes with the first limited plan.

## Logo and cover photo (doc 25)

`PUT /providers/{providerId}/logo`, `PUT .../cover` (multipart field `file`, owner or admin) upload or replace; `DELETE` removes. `ProviderResponse` has `logo` and `cover` (`ImageResponse` or null; the old `logoImageId` is gone), the public provider page has them too. Rules, sizes, limits and errors: [doc 25](25-api-images.md). Venue photos are on the location answers (`LocationResponse.photos`, always for the provider's own reads), see doc 25.

## Deleting a provider
Owner only, and only after re-authentication, like account deletion: the **current password**, or for accounts **without a password** a 6-digit code sent by `POST .../deletion-code` (purpose `DELETE_PROVIDER`, valid 15 minutes, 5 wrong tries kill it; with a password that call is 409 `PASSWORD_REAUTH_REQUIRED`). Missing: 400 `REAUTHENTICATION_REQUIRED`; wrong password: 403 `REAUTHENTICATION_FAILED`; wrong code: 400 `INVALID_OR_EXPIRED_CODE`. Google / Apple tokens are not accepted here: a social-only owner uses the email code.

The database cascades to members (**the manager accounts stay**), key people, disability types, service areas, invitations, locations (answers, stops), images, courses and everything under them, conversations and export jobs (doc 12 section 15). The provider's activity log is deleted too. The `PROVIDER_DELETED` entry is written **without a provider scope** (only actor, provider id, no values), so it survives for support and security until the 2-year cleanup. The existing rule "the sole OWNER cannot delete their account" (409 `SOLE_PROVIDER_OWNER`) is unchanged: delete the provider (or hand over ownership) first.

## Activity log (doc 11)
Written in the **same transaction** as the change, by `ActivityLogService.record(actor, role, providerId, subjectAccountId, action, targetType, targetId, details)` (reusable by later steps; it must run inside a transaction). Actions: `PROVIDER_CREATED`, `PROVIDER_UPDATED`, `PROVIDER_DELETED`, `LOCATION_CREATED`, `LOCATION_UPDATED`, `LOCATION_DELETED`, `MEMBER_INVITED`, `INVITATION_REVOKED`, `MEMBER_JOINED`, `MEMBER_ROLE_CHANGED`, `MEMBER_REMOVED`, `MEMBER_LEFT`. Actor role is `OWNER`, `STAFF` or `ADMIN`. **No personal values**: updates list only the **names of the changed fields** (`{"fields": ["name", "phone"]}`), role changes hold the two roles, nothing holds an email, name, phone, address or token. Member entries carry the member as `subject_account_id`, so they go with that account on account deletion. The invitation entries carry no subject (the invitee may have no account) and no address. Service-area changes are logged as `PROVIDER_UPDATED` with `["serviceAreas"]`. Transit stop changes are not logged.

## Error codes

| Status | Codes |
|---|---|
| 400 | `VALIDATION_FAILED`, `INVALID_REQUEST`, `VERSION_REQUIRED`, `CONTACT_REQUIRED`, `INVALID_PHONE`, `INVALID_URL`, `UNKNOWN_SOCIAL_LINK_KEY`, `INVALID_AGE_RANGE`, `DISABILITY_APPROACH_REQUIRED`, `DISABILITY_TYPES_REQUIRED`, `DISABILITY_OTHER_TEXT_REQUIRED`, `DISABILITY_INFO_INCONSISTENT`, `KEY_PEOPLE_NOT_ALLOWED`, `UNKNOWN_DISTRICT`, `UNKNOWN_NEIGHBORHOOD`, `LOCATION_OUTSIDE_TURKEY`, `COORDINATES_INCOMPLETE`, `COORDINATES_REQUIRED`, `COORDINATES_OUTSIDE_DISTRICT`, `INVALID_TRANSIT_SOURCE`, `ACCESSIBILITY_INCOMPLETE`, `INVALID_INVITATION`, `REAUTHENTICATION_REQUIRED`, `INVALID_OR_EXPIRED_CODE` |
| 403 | `FORBIDDEN`, `OWNER_ONLY`, `INVITATION_EMAIL_MISMATCH`, `REAUTHENTICATION_FAILED`, `EMAIL_NOT_VERIFIED` |
| 404 | `PROVIDER_NOT_FOUND` (admin only), `NO_PROVIDER`, `LOCATION_NOT_FOUND`, `TRANSIT_STOP_NOT_FOUND`, `MEMBER_NOT_FOUND`, `INVITATION_NOT_FOUND` |
| 409 | `COORDINATES_REQUIRED` (transit suggestions for a venue without a pin), `ALREADY_PROVIDER_MEMBER`, `STALE_VERSION`, `LAST_OWNER`, `TOO_MANY_INVITATIONS`, `LOCATION_LIMIT_REACHED`, `TRANSIT_STOP_LIMIT_REACHED`, `PASSWORD_REAUTH_REQUIRED` |
| 429 | `TOO_MANY_REQUESTS`, `CODE_COOLDOWN` |
| 502 | `GEOCODER_UNAVAILABLE`, `TRANSIT_LOOKUP_UNAVAILABLE` (OpenStreetMap could not be reached or answered with an error; the text is ours) |
| 503 | `GEOCODER_BUSY`, `TRANSIT_LOOKUP_BUSY` (the app-wide throttle for the outside service, `Retry-After` is set) |

## Security notes
- **SSRF:** website and social links are validated and stored, never fetched. **XSS:** only `http(s)` URLs are accepted (no `javascript:`, `data:`, `//host`); text fields are plain text and the API returns JSON only.
- **Mass assignment:** explicit request records; `id`, `planId`, `providerId`, `role` of the owner, `source` and the like are unknown fields (400).
- **IDOR:** see Permissions. Tests cover another provider's manager, STAFF, an unrelated user, an unverified account and ids of other providers' locations, stops and invitations.
- The member list (names and emails of colleagues) is owner-only. Key people's phone and email are returned only to the provider's managers.
- Logs: the app never logs emails, phones, names or tokens for these flows (the local logging sender prints the invitation token on purpose).
- **What is sent to OpenStreetMap (doc 07):** only the typed address text and the mahalle / ilçe / il names (Nominatim), and the venue's coordinates (Overpass), plus our fixed User-Agent. Never an account id, name, email, phone, provider name or token. The calls are made from our server only; the web and mobile apps never call OSM directly for this. **Attribution:** every UI that shows OSM data (suggested pins, suggested stops, an OSM based map) must show "© OpenStreetMap contributors"; the answers carry it in `attribution`.

## Deferred
- **Images and logo**: built in the images step (V23, [doc 25](25-api-images.md)): logo, cover and venue photos.
- **Transit stops from city transit feeds** (`source` `GTFS`). OSM suggestions are built (see above). Stops are not refreshed automatically: the provider asks for suggestions again when needed.
- (done in step 3, doc 16) the "location in use" check and the publishing rule.
- **Public provider pages** and their search: step 5.
- **Plan limits** (`MAX_MANAGERS` and friends): with the first limited plan.
- A link in the invitation mail (needs the web domain), and notifications for invitations.
- The activity log has no read endpoint yet (providers viewing their history).

## Tests
`provider/ProviderApiTest`, `provider/ProviderManagersTest`, `provider/GeocodingTest`, `provider/GeocodingThrottleTest`, `provider/LocationPinRulesTest`, `provider/TransitSuggestionsTest`, `provider/TransitSuggestionsBusyTest`, `client/NominatimGeocodingClientTest`, `client/OverpassTransitLookupClientTest`, `util/RequestThrottleTest`, `util/TtlCacheTest`, `provider/LocationAndServiceAreaTest` (Testcontainers PostGIS, MockMvc, emails captured in memory, helpers in `support/ProviderTestBase`).

## Membership (step 10, [doc 27](27-api-membership.md))

While `kursbul.membership.enforce` is on: inviting a manager is 403 `PLAN_LIMIT_REACHED` when members + open invitations reach `MAX_MANAGERS` (STARTER: 1, so no invitations), creating a location is 403 `PLAN_LIMIT_REACHED` at `MAX_LOCATIONS` (STARTER: 2). Existing data above a limit stays. When a manager who paid for the membership leaves, is removed or is no longer an owner, the membership ends (Q58 working rule, doc 27). Course-space events need `COURSE_SPACE_EVENTS` (doc 20).
