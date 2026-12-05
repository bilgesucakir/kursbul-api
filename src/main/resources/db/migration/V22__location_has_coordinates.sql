-- V22: location.has_coordinates (docs/12-data-model.md section 4, docs/15-api-providers.md "Locations").
--
-- geo is NOT NULL: when the provider sent no coordinates it holds the district centre. has_coordinates says whether geo is a
-- real point the provider placed (typed, or suggested from the address and dragged on the map). It is set on every save
-- (true only when the request carried latitude and longitude). The public course map uses
-- "show_exact_address and has_coordinates" instead of guessing from the distance to the district centre.

alter table location add column has_coordinates boolean not null default false;

-- Backfill: a point that is not within 1 metre of its district's centre was placed by a provider.
update location l
   set has_coordinates = true
  from district d
 where d.id = l.district_id
   and d.centroid is not null
   and not public.st_dwithin(l.geo, d.centroid, 1);
