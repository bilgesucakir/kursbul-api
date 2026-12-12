# Research: Public Transport Near a Course

> **Note 2026-12-12:** the Overpass approach described below was dropped. The public Overpass server took 30 to 45 s or failed, so the API no longer looks up stops. The clients read nearby stops from map data (web: OpenFreeMap tiles in the browser; iOS: Apple MapKit) and save them through the add-stop endpoint with source OSM. The rest of this file is kept as history.

**Goal:** on a course or location page, show how to get there by public transport, e.g. *"Accessible by M4 (Kozyatağı, 350 m) · 500T (bus, 120 m) · Vapur (Kadıköy pier, 800 m)"*. Ideally also show whether the stop or station is **wheelchair accessible** (ties into the disability focus, doc 02).

Researched 2026-11-28. Items marked **(check)** need confirming in the provider's docs or terms before we build.

---

## Options

### 1. Google Maps Platform: Places API (New)
- **Nearby Search** for types such as `transit_station`, `subway_station`, `bus_station`, `train_station` and `light_rail_station` around the location's coordinates.
- Since **May 2026**, place responses include a **`transitStation`** field: station name, transit agencies, and the **transit lines serving the station** (with line icons). The line id isn't guaranteed to be stable between responses.
- Works anywhere Google has transit data. In Turkey that's at least the big cities **(check per city)**.

| Pros | Cons |
|---|---|
| One API for all cities; good coverage | **Paid** per request (Places SKUs; Essentials has a free monthly cap) **(check current prices)** |
| Returns line names directly | **Terms restrict caching / storing** Google content (place ids are an exception) **(check)**, so we likely **can't store** the lines and must look them up live |
| Little integration work | Attribution rules when shown without a Google map **(check)** |
| | No clear wheelchair-accessibility info for stations found |

### 2. OpenStreetMap via the Overpass API (free)
- Query stops around the coordinates with the `around` filter (`highway=bus_stop`, `public_transport=platform/stop_position`, `railway=station`, `amenity=ferry_terminal`), then read **route relations** (`route=bus/subway/tram/ferry` with `ref` = line number) or the stop's `route_ref` tag.
- OSM also has a `wheelchair=yes/no/limited` tag on many stops and stations.

| Pros | Cons |
|---|---|
| **Free**, and the ODbL licence **allows storing** the data (with attribution) | **Quality varies** by city and stop (tagging is inconsistent; some stops lack route info) |
| Works for every city that's mapped; Istanbul is well mapped | Public Overpass servers are rate-limited and not meant for production load. Query once per location save, or self-host / use a paid Overpass provider |
| Wheelchair tags available | Share-alike rules if we redistribute the derived database **(check ODbL obligations)** |

### 3. Official city GTFS feeds (free, per city)
GTFS is the standard timetable format. It includes stops with coordinates, routes with short names ("500T", "M4"), and a `wheelchair_boarding` flag per stop.

| City | What exists (found) |
|---|---|
| **İzmir** | ESHOT buses (394 routes, with wheelchair flags), Metro İzmir, Tram İzmir, İZBAN: all in the Mobility Database / Transitland. Also stop and line CSVs on acikveri.bizizmir.com. Some feeds' service dates look old **(check freshness)**. |
| **Istanbul** | İBB open data has a "public-transport-gtfs-data" dataset **(check contents and freshness)**, an İETT web service (stops with accessibility fields), and per-metro-line datasets (stations, transfers, **lift and escalator counts**). |
| **Konya** | "Toplu taşıma GTFS verileri" on acikveri.konya.bel.tr |
| **Ankara** | **No usable public GTFS found.** EGO data via "Şeffaf Ankara" stopped in Oct 2024. |
| Others | Not found yet. Search the Mobility Database per city. |

| Pros | Cons |
|---|---|
| Official, accurate line numbers | **Separate work per city**, with different formats and update cycles |
| Free; storable under the city open-data licences **(check each licence)** | Big gaps (Ankara) |
| **Best source for wheelchair accessibility** (GTFS `wheelchair_boarding`, İBB lift counts) | Feeds go stale; needs a periodic import job |

### 4. Moovit Transit APIs (paid, enterprise)
- APIs for Nearby, Stops, Lines, Trip Plan and Real-Time. Covers 7,500+ operators worldwide. Turkey is a market for them, but per-city coverage isn't published.
- No self-service sign-up. Pricing is negotiated (via their sales / helpdesk).

| Pros | Cons |
|---|---|
| Likely the best single source for Turkish cities, including crowd-sourced gaps | Enterprise contract and unknown price. **Overkill at our stage.** |

### 5. HERE Public Transit API v8
- Station search and lines API with real-time, timetable and estimated coverage levels. **Turkey coverage not confirmed** (their coverage page needs checking).

---

## Recommendation

✅ **Approach approved (2026-11-28), part of the first release.** A hybrid, built in steps:

1. **Store the result, not the live lookup.** When a provider saves a location, compute a "nearby transit" list once and save it: stop name, mode (metro / bus / tram / ferry / train), line numbers, walking distance, wheelchair flag if known. Refresh it periodically (e.g. monthly).
2. **Source order:**
   - **OSM Overpass** first: free, storable, covers every city.
   - **City GTFS** where available (Istanbul, İzmir, Konya…) for official line numbers and wheelchair data.
3. **The provider confirms or edits** the suggested list, e.g. removing a wrong line or adding "Vapur from Kadıköy pier". This always works, even where data is missing (Ankara), and keeps us a middleman: providers own their listing info.
4. **Google Places `transitStation`** is a later option if OSM quality turns out poor. Because of its caching rules it would be a live lookup when the page opens, with a cost per view. Evaluate the cost and terms then.
5. Moovit / HERE only if the product grows enough to justify a contract.

Before building: check the ODbL obligations, the city licences and feed freshness (the items marked **(check)**).

## Sources
- Google Places API (New) release notes (`transitStation` field, May 2026): https://developers.google.com/maps/documentation/places/web-service/release-notes
- Google `TransitStation` / `TransitLine` reference: https://googleapis.dev/dotnet/Google.Maps.Places.V1/latest/api/Google.Maps.Places.V1.TransitStation.html
- Google Maps Platform pricing: https://developers.google.com/maps/billing-and-pricing/pricing
- Overpass public transport examples: https://wiki.openstreetmap.org/wiki/Overpass_API/Public_transport_examples
- İBB open data, GTFS dataset: https://data.ibb.gov.tr/en/dataset/public-transport-gtfs-data/resource/36b554c7-cae0-4b7e-978f-fc6a43664e88
- İBB İETT web service document: https://data.ibb.gov.tr/dataset/367a12a3-958c-4ecf-b7e8-41b5bf3b5580/resource/5c3e950f-61e5-4713-bd6d-46d1494c745e/download/en_iett-web-service-usage-document-v.1.4.pdf
- İBB metro line dataset (lifts, transfers): https://data.ibb.gov.tr/tr/dataset/rayli-sistemler-dudullu-bostanci-metro-hatti-bilgileri/resource/419b1d03-a448-49f9-adf6-f52feaf9a286
- ESHOT GTFS (Mobility Database): https://mobilitydatabase.org/feeds/gtfs/mdb-1823
- Metro İzmir GTFS: https://mobilitydatabase.org/feeds/gtfs/mdb-1824
- İZBAN GTFS: https://mobilitydatabase.org/feeds/gtfs/mdb-1828
- İzmir open data portal: https://acikveri.bizizmir.com/en/
- Konya GTFS: https://acikveri.konya.bel.tr/en/dataset/toplu-tasima-gtfs-verileri/resource/7a36832d-8f0a-40eb-9714-059d7ba361e8
- Ankara EGO data note (Şeffaf Ankara discontinued): https://arxiv.org/pdf/2602.15470
- Moovit Transit APIs: https://moovit.com/maas-solutions/transit-apis/ and https://moovit.com/about
- HERE Public Transit API v8: https://docs.here.com/transit/docs/readme-public-transit-api-v8 and coverage: https://docs.here.com/transit/docs/coverage-transit

## Built (2026-12-05)

The Overpass part is built as suggestions the provider ticks (doc 15 "Transit stop suggestions"): one `around:` query per pin, cached 7 days, one request in 2 s for the whole app, nothing saved without the provider. GTFS feeds are still open.
