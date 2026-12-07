#!/usr/bin/env bash
# Providers, locations, service areas, invitations and members curl examples for the Kursbul API.
# Usage: ./providers.sh <command>   (run without arguments to list the commands)
# Reads everything from the environment; no secrets in this file. Example:
#   export EMAIL=test.user@example.com PASSWORD='...'
#   export TOKEN='<access token>' ACCOUNT_ID='<account uuid>' REFRESH_TOKEN='<refresh token>'
set -euo pipefail

BASE="${BASE:-http://localhost:8080}"
EMAIL="${EMAIL:-test.user@example.com}"
PASSWORD="${PASSWORD:-ChangeMe2026x}"
NEW_PASSWORD="${NEW_PASSWORD:-ChangeMe2026y}"
FIRST_NAME="${FIRST_NAME:-Test}"
LAST_NAME="${LAST_NAME:-User}"
BIRTH_DATE="${BIRTH_DATE:-1990-01-01}"
ACCOUNT_TYPE="${ACCOUNT_TYPE:-USER}"
TERMS_VERSION="${TERMS_VERSION:-2026-12-01}"
PRIVACY_VERSION="${PRIVACY_VERSION:-2026-12-01}"
CODE="${CODE:-000000}"
TOKEN="${TOKEN:-}"
REFRESH_TOKEN="${REFRESH_TOKEN:-}"
ACCOUNT_ID="${ACCOUNT_ID:-}"
IDENTITY_ID="${IDENTITY_ID:-}"
GOOGLE_ID_TOKEN="${GOOGLE_ID_TOKEN:-}"
APPLE_IDENTITY_TOKEN="${APPLE_IDENTITY_TOKEN:-}"
RAW_NONCE="${RAW_NONCE:-}"
SIGNUP_TOKEN="${SIGNUP_TOKEN:-}"
CITY_ID="${CITY_ID:-}"
DISTRICT_ID="${DISTRICT_ID:-}"
NEIGHBORHOOD_ID="${NEIGHBORHOOD_ID:-}"
BRANCH_ID="${BRANCH_ID:-}"
PROVIDER_ID="${PROVIDER_ID:-}"
PROVIDER_VERSION="${PROVIDER_VERSION:-}"
LOCATION_ID="${LOCATION_ID:-}"
LOCATION_VERSION="${LOCATION_VERSION:-}"
STOP_ID="${STOP_ID:-}"
INVITATION_ID="${INVITATION_ID:-}"
INVITATION_TOKEN="${INVITATION_TOKEN:-}"
MEMBER_ACCOUNT_ID="${MEMBER_ACCOUNT_ID:-}"
INVITE_EMAIL="${INVITE_EMAIL:-staff.member@example.com}"

create_provider() {
  curl -sS -i -X POST "$BASE/api/v1/providers" \
    -H "Authorization: Bearer $TOKEN" \
    -H "Content-Type: application/json" \
    --data @- <<JSON
{
  "providerType": "CLUB",
  "name": "Kadıköy Gençlik Spor Kulübü",
  "description": "Kadıköy'de çocuklar ve gençler için voleybol, yüzme ve jimnastik kursları.",
  "phone": "+90 532 123 45 67",
  "email": "info@example.com",
  "website": "https://www.example.com/kadikoy-genclik",
  "socialLinks": {
    "instagram": "https://www.instagram.com/example",
    "other": "https://www.example.com/blog"
  },
  "workingHours": {
    "days": [
      { "day": "MONDAY", "open": true, "opensAt": "09:00", "closesAt": "21:00" },
      { "day": "TUESDAY", "open": true, "opensAt": "09:00", "closesAt": "21:00" },
      { "day": "WEDNESDAY", "open": true, "opensAt": "09:00", "closesAt": "21:00" },
      { "day": "THURSDAY", "open": true, "opensAt": "09:00", "closesAt": "21:00" },
      { "day": "FRIDAY", "open": true, "opensAt": "09:00", "closesAt": "21:00" },
      { "day": "SATURDAY", "open": true, "opensAt": "10:00", "closesAt": "17:00" },
      { "day": "SUNDAY", "open": false }
    ],
    "publicHolidaysClosed": true
  },
  "workingHoursText": "Arife günleri 13:00'e kadar",
  "ageMin": 6,
  "ageMax": 18,
  "activitiesText": "Voleybol, yüzme, jimnastik",
  "activeAthleteCount": 120,
  "worksWithDisabilities": true,
  "disabilityApproach": "INCLUSIVE",
  "disabilityTypes": ["PHYSICAL", "VISUAL"],
  "staffExperienceText": "Antrenörlerimiz engelli sporcularla çalışma eğitimi almıştır.",
  "keyPeople": [
    {
      "name": "Ayşe Yılmaz",
      "title": "Kulüp Başkanı",
      "phone": "+90 532 765 43 21",
      "email": "ayse.yilmaz@example.com"
    }
  ]
}
JSON
}

get_provider() {
  curl -sS -i -X GET "$BASE/api/v1/providers/$PROVIDER_ID" \
    -H "Authorization: Bearer $TOKEN"
}

account_provider() {
  curl -sS -i -X GET "$BASE/api/v1/accounts/$ACCOUNT_ID/provider" \
    -H "Authorization: Bearer $TOKEN"
}

update_provider() {
  curl -sS -i -X PUT "$BASE/api/v1/providers/$PROVIDER_ID" \
    -H "Authorization: Bearer $TOKEN" \
    -H "Content-Type: application/json" \
    --data @- <<JSON
{
  "version": $PROVIDER_VERSION,
  "providerType": "CLUB",
  "name": "Kadıköy Gençlik Spor Kulübü (güncel)",
  "description": "Kadıköy'de çocuklar ve gençler için voleybol, yüzme ve jimnastik kursları.",
  "phone": "+90 532 123 45 67",
  "email": "info@example.com",
  "website": "https://www.example.com/kadikoy-genclik",
  "socialLinks": {
    "instagram": "https://www.instagram.com/example",
    "other": "https://www.example.com/blog"
  },
  "workingHours": {
    "days": [
      { "day": "MONDAY", "open": true, "opensAt": "09:00", "closesAt": "21:00" },
      { "day": "TUESDAY", "open": true, "opensAt": "09:00", "closesAt": "21:00" },
      { "day": "WEDNESDAY", "open": true, "opensAt": "09:00", "closesAt": "21:00" },
      { "day": "THURSDAY", "open": true, "opensAt": "09:00", "closesAt": "21:00" },
      { "day": "FRIDAY", "open": true, "opensAt": "09:00", "closesAt": "21:00" },
      { "day": "SATURDAY", "open": true, "opensAt": "10:00", "closesAt": "17:00" },
      { "day": "SUNDAY", "open": false }
    ],
    "publicHolidaysClosed": true
  },
  "workingHoursText": "Arife günleri 13:00'e kadar",
  "ageMin": 6,
  "ageMax": 18,
  "activitiesText": "Voleybol, yüzme, jimnastik",
  "activeAthleteCount": 120,
  "worksWithDisabilities": true,
  "disabilityApproach": "INCLUSIVE",
  "disabilityTypes": ["PHYSICAL", "VISUAL"],
  "staffExperienceText": "Antrenörlerimiz engelli sporcularla çalışma eğitimi almıştır.",
  "keyPeople": [
    {
      "name": "Ayşe Yılmaz",
      "title": "Kulüp Başkanı",
      "phone": "+90 532 765 43 21",
      "email": "ayse.yilmaz@example.com"
    }
  ]
}
JSON
}

create_location() {
  curl -sS -i -X POST "$BASE/api/v1/providers/$PROVIDER_ID/locations" \
    -H "Authorization: Bearer $TOKEN" \
    -H "Content-Type: application/json" \
    --data @- <<JSON
{
  "label": "Moda şubesi",
  "addressLine": "Moda Caddesi No: 1, Kadıköy",
  "districtId": $DISTRICT_ID,
  "neighborhoodId": $NEIGHBORHOOD_ID,
  "latitude": 40.9903,
  "longitude": 29.0290,
  "primary": true,
  "accessibility": {
    "STEP_FREE_ACCESS": true,
    "LIFT_OR_SINGLE_FLOOR": true,
    "ACCESSIBLE_TOILET": true,
    "ACCESSIBLE_CHANGING_ROOM": false,
    "ACCESSIBLE_PARKING": false
  },
  "otherAccessibilityText": "Girişte rampa var."
}
JSON
}

list_locations() {
  curl -sS -i -X GET "$BASE/api/v1/providers/$PROVIDER_ID/locations" \
    -H "Authorization: Bearer $TOKEN"
}

get_location() {
  curl -sS -i -X GET "$BASE/api/v1/providers/$PROVIDER_ID/locations/$LOCATION_ID" \
    -H "Authorization: Bearer $TOKEN"
}

update_location() {
  curl -sS -i -X PUT "$BASE/api/v1/providers/$PROVIDER_ID/locations/$LOCATION_ID" \
    -H "Authorization: Bearer $TOKEN" \
    -H "Content-Type: application/json" \
    --data @- <<JSON
{
  "version": $LOCATION_VERSION,
  "label": "Moda şubesi (güncel)",
  "addressLine": "Moda Caddesi No: 1, Kadıköy",
  "districtId": $DISTRICT_ID,
  "neighborhoodId": $NEIGHBORHOOD_ID,
  "latitude": 40.9903,
  "longitude": 29.0290,
  "primary": true,
  "accessibility": {
    "STEP_FREE_ACCESS": true,
    "LIFT_OR_SINGLE_FLOOR": true,
    "ACCESSIBLE_TOILET": true,
    "ACCESSIBLE_CHANGING_ROOM": false,
    "ACCESSIBLE_PARKING": false
  },
  "otherAccessibilityText": "Girişte rampa var."
}
JSON
}

delete_location() {
  curl -sS -i -X DELETE "$BASE/api/v1/providers/$PROVIDER_ID/locations/$LOCATION_ID" \
    -H "Authorization: Bearer $TOKEN"
}

add_transit_stop() {
  curl -sS -i -X POST "$BASE/api/v1/providers/$PROVIDER_ID/locations/$LOCATION_ID/transit-stops" \
    -H "Authorization: Bearer $TOKEN" \
    -H "Content-Type: application/json" \
    --data @- <<JSON
{
  "stopName": "Kadıköy İskelesi",
  "mode": "FERRY",
  "lineRefs": ["M4"],
  "distanceM": 450,
  "wheelchair": "YES"
}
JSON
}

list_transit_stops() {
  curl -sS -i -X GET "$BASE/api/v1/providers/$PROVIDER_ID/locations/$LOCATION_ID/transit-stops" \
    -H "Authorization: Bearer $TOKEN"
}

delete_transit_stop() {
  curl -sS -i -X DELETE "$BASE/api/v1/providers/$PROVIDER_ID/locations/$LOCATION_ID/transit-stops/$STOP_ID" \
    -H "Authorization: Bearer $TOKEN"
}

get_service_areas() {
  curl -sS -i -X GET "$BASE/api/v1/providers/$PROVIDER_ID/service-areas" \
    -H "Authorization: Bearer $TOKEN"
}

put_service_areas() {
  curl -sS -i -X PUT "$BASE/api/v1/providers/$PROVIDER_ID/service-areas" \
    -H "Authorization: Bearer $TOKEN" \
    -H "Content-Type: application/json" \
    --data @- <<JSON
{
  "districtIds": [$DISTRICT_ID]
}
JSON
}

create_invitation() {
  curl -sS -i -X POST "$BASE/api/v1/providers/$PROVIDER_ID/invitations" \
    -H "Authorization: Bearer $TOKEN" \
    -H "Content-Type: application/json" \
    --data @- <<JSON
{
  "email": "$INVITE_EMAIL",
  "role": "STAFF"
}
JSON
}

list_invitations() {
  curl -sS -i -X GET "$BASE/api/v1/providers/$PROVIDER_ID/invitations" \
    -H "Authorization: Bearer $TOKEN"
}

revoke_invitation() {
  curl -sS -i -X DELETE "$BASE/api/v1/providers/$PROVIDER_ID/invitations/$INVITATION_ID" \
    -H "Authorization: Bearer $TOKEN"
}

accept_invitation() {
  curl -sS -i -X POST "$BASE/api/v1/provider-invitations/accept" \
    -H "Authorization: Bearer $TOKEN" \
    -H "Content-Type: application/json" \
    --data @- <<JSON
{
  "token": "$INVITATION_TOKEN"
}
JSON
}

list_members() {
  curl -sS -i -X GET "$BASE/api/v1/providers/$PROVIDER_ID/members" \
    -H "Authorization: Bearer $TOKEN"
}

change_member_role() {
  curl -sS -i -X PUT "$BASE/api/v1/providers/$PROVIDER_ID/members/$MEMBER_ACCOUNT_ID" \
    -H "Authorization: Bearer $TOKEN" \
    -H "Content-Type: application/json" \
    --data @- <<JSON
{
  "role": "OWNER"
}
JSON
}

remove_member() {
  curl -sS -i -X DELETE "$BASE/api/v1/providers/$PROVIDER_ID/members/$MEMBER_ACCOUNT_ID" \
    -H "Authorization: Bearer $TOKEN"
}

provider_deletion_code() {
  curl -sS -i -X POST "$BASE/api/v1/providers/$PROVIDER_ID/deletion-code" \
    -H "Authorization: Bearer $TOKEN"
}

delete_provider() {
  curl -sS -i -X DELETE "$BASE/api/v1/providers/$PROVIDER_ID" \
    -H "Authorization: Bearer $TOKEN" \
    -H "Content-Type: application/json" \
    --data @- <<JSON
{
  "password": "$PASSWORD"
}
JSON
}

case "${1:-}" in
  create_provider) create_provider ;;
  get_provider) get_provider ;;
  account_provider) account_provider ;;
  update_provider) update_provider ;;
  create_location) create_location ;;
  list_locations) list_locations ;;
  get_location) get_location ;;
  update_location) update_location ;;
  delete_location) delete_location ;;
  add_transit_stop) add_transit_stop ;;
  list_transit_stops) list_transit_stops ;;
  delete_transit_stop) delete_transit_stop ;;
  get_service_areas) get_service_areas ;;
  put_service_areas) put_service_areas ;;
  create_invitation) create_invitation ;;
  list_invitations) list_invitations ;;
  revoke_invitation) revoke_invitation ;;
  accept_invitation) accept_invitation ;;
  list_members) list_members ;;
  change_member_role) change_member_role ;;
  remove_member) remove_member ;;
  provider_deletion_code) provider_deletion_code ;;
  delete_provider) delete_provider ;;
  *)
    echo "Commands: create_provider get_provider account_provider update_provider create_location list_locations get_location update_location delete_location add_transit_stop list_transit_stops delete_transit_stop get_service_areas put_service_areas create_invitation list_invitations revoke_invitation accept_invitation list_members change_member_role remove_member provider_deletion_code delete_provider" >&2
    exit 1
    ;;
esac
