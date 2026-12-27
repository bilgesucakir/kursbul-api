# 34: Equipment, Malzeme takibi and the Excel / CSV upload (club management steps M5 + M2)

> Built 2026-12-08 on `feature/equipment-m5` (V34). Plan and owner decisions: [doc 29](29-club-management-plan.md) (sections 6 and 8, Q-D, Q-G). Data: [doc 12](12-data-model.md) (`equipment_item`, `equipment_loan`, `equipment_adjustment`). Students: [doc 30](30-api-students.md). Excel exports in general: [doc 24](24-api-exports.md). Entitlements: [doc 27](27-api-membership.md). Code: `controller/equipment`, `service/equipment` (+ `impl`, `support`), `dto/equipment`, `entity/equipment`, `repository/equipment`, `mapper/equipment`, `util/equipment` (`EquipmentRules`, `CsvReader`, `XlsxSheetReader`, `EquipmentFileReader`, `EquipmentTemplates`).

A **Malzeme tipi** (item type) is something the kurum owns in numbers ("Forma, 30"). The kurum gives pieces to students and takes them back. Kursbul keeps the numbers and the history; it does not track single pieces.

**Available = total - pieces still out on returnable open loans.** Everything that changes the total goes through one place (`EquipmentStock`) that locks the item row (`PESSIMISTIC_WRITE`), changes the total and writes an adjustment row that says why, so the total can always be explained from the history.

All routes are under `/api/v1/providers/{providerId}`. OWNER and STAFF of the provider (`@access.isProviderMember`); other users and admins get 403 `FORBIDDEN`. Every id is checked to belong to the provider (a foreign or unknown id is 404).

## 1. Name matching (the only rule)

`name_key` = the name trimmed at both ends (white space, no-break space, BOM), composed (NFC) and lower-cased **with the Turkish rules** (`I` to `ı`, `İ` to `i`). Inner spaces and accents are **not** touched. So `Forma`, `forma` and ` FORMA ` are one type; `Antrenman çantası` and `Antrenman çantaları` are two; `Krampon 38` and `Krampon  38` are two; `Kaval çorap` and `Kaval corap` are two; `İp` = `ip`, `ISI` = `ısı` (not `isi`). The key is unique per provider (unique index). The name is stored as typed (trimmed). The same rule is used by hand entry, rename and the upload.

## 2. Endpoints

Writes need the entitlement `EQUIPMENT` (403 `PLAN_FEATURE_NOT_INCLUDED` without it). Reads, the template and the export stay open after a downgrade.

| Route | Answer |
|---|---|
| `GET /equipment?q=&sort=&page=&size=` | 200 `{items[], page, size, totalElements}`. Item: `id, name, note, totalQuantity, outQuantity, availableQuantity, version, createdAt, updatedAt`. `q` is a case-insensitive name search (`%` and `_` are literal). `size` at most 200. `sort` `NAME_ASC` (default, by name key) / `NAME_DESC` / `TOTAL_ASC` / `TOTAL_DESC` (else 400). |
| `POST /equipment` `{name, quantity, note?}` | 201 item. `quantity` 0 to 1 000 000; above 0 writes a `PURCHASED` adjustment. A name that exists: 409 `EQUIPMENT_ALREADY_EXISTS` with `details.existing {id, name, totalQuantity}` |
| `GET /equipment/{itemId}` | 200 item |
| `PUT /equipment/{itemId}` `{version, name, note?}` | 200 item. Name and note only (the total never changes here). Stale `version`: 409 `STALE_VERSION`. A name of another item: 409 `EQUIPMENT_ALREADY_EXISTS` (with details). Changing only the letter case of its own name is fine |
| `DELETE /equipment/{itemId}` | 204, only when **no loan row ever existed** (also closed ones): else 409 `EQUIPMENT_HAS_LOANS`. Its adjustments go with it |
| `POST /equipment/{itemId}/increase` `{quantity, note?}` | 200 `{oldTotal, newTotal, item}` ("Adet artır"). Reason `PURCHASED`. `quantity` 1 to 1 000 000; the total is capped at 10 000 000 (400 `EQUIPMENT_TOTAL_TOO_LARGE`) |
| `POST /equipment/{itemId}/adjustments` `{delta, reason, note?}` | 200 `{oldTotal, newTotal, item}`. Signed `delta`. Reasons by hand: `LOST` and `DAMAGED` (delta below 0), `COUNT_CORRECTION` (either way, not 0). The new total may never be below the pieces on loan (409 `EQUIPMENT_BELOW_OUT`) and never below 0 |
| `GET /equipment/{itemId}/history?page=&size=` | 200 page of `{type: LOAN or ADJUSTMENT, at, ...}` newest first. Common fields: `type, id, at, byName, note`. A `LOAN` entry has the student (`studentId, firstName, lastName`) and the loan fields; an `ADJUSTMENT` entry has `reason, delta, totalAfter, adjustedOn, loanId` |
| `POST /equipment/{itemId}/loans` `{returnable, givenOn?, expectedBackOn?, note?, students: [{studentId, quantity}]}` | 201 `{loans[], item}`. Give-out to 1 to 200 students, **all or nothing**. `givenOn` default today (not in the future); `expectedBackOn` only for returnable loans, not before `givenOn` |
| `POST /equipment/{itemId}/loans/course` `{courseId, quantity, returnable, givenOn?, expectedBackOn?, note?}` | 201 same answer. The same `quantity` to every student with an **open** enrolment in the course (at most 200) |
| `POST /equipment/{itemId}/loans/{loanId}/return` `{quantity, condition, returnedOn?}` | 200 `{loan, item}`. `condition` is `SAGLAM`, `HASARLI` or `KAYIP`. Partial returns are allowed |
| `GET /equipment/{itemId}/loans?status=ALL\|OPEN\|CLOSED&page=&size=` | 200 page of loans of one item |
| `GET /equipment/loans?itemId=&q=&status=&overdueOnly=&sort=&page=&size=` | 200 page of the loans of the whole kurum (who holds what, how many, since when). `status` `OPEN` (default), `CLOSED`, `ALL`; `overdueOnly=true` wins over `status`; `q` is a part of the item or student name; `sort` `GIVEN_DESC` (default), `GIVEN_ASC`, `EXPECTED_ASC`, `EXPECTED_DESC` (no day: last), `ITEM_ASC`, `ITEM_DESC`, `STUDENT_ASC`, `STUDENT_DESC`, `QUANTITY_ASC`, `QUANTITY_DESC`, else 400; a foreign `itemId` is 404. Never gated |
| `GET /equipment/overdue?page=&size=` | 200 page of open returnable loans whose `expectedBackOn` is before today (`overdue: true`) |
| `GET /students/{studentId}/equipment?status=ALL\|OPEN\|CLOSED&page=&size=` | 200 `{heldNowQuantity, loans: {items[], ...}}`: what the student holds now and held before |
| `GET /equipment/export?acknowledgeKvkk=true` | 200 `.xlsx`, see section 6 |
| `GET /equipment/import/template?format=xlsx\|csv&lang=tr\|en` | 200 file, see section 4 |
| `POST /equipment/import/check` (multipart `file`) | 200 check answer, see section 4 |
| `POST /equipment/import/confirm` | 200 counts, see section 4 |

**Loan answer:** `id, itemId, itemName, studentId, firstName, lastName, quantity, returnable, status, givenOn, expectedBackOn, returnedQuantity, outstandingQuantity, lostQuantity, damagedQuantity, returnedOn, returnCondition, overdue, note, recordedByName, returnedByName, createdAt, updatedAt`. `status` is derived: `OPEN` (returnable, pieces still out), `RETURNED` (returnable, everything back or lost) or `GIVEN_AWAY` (not returnable).

## 3. How the numbers move

| Action | total | out | adjustment written |
|---|---|---|---|
| Create with quantity above 0, Adet artır | + | | `PURCHASED` |
| Upload confirm | + | | `EXCEL_IMPORT` (new types with quantity above 0, and every existing type with quantity above 0) |
| Give out, **returnable** (Geri alınacak) | | + | none |
| Give out, **not returnable** (Geri alınmayacak, Q-G) | - | | `GIVEN_AWAY` (linked to the loan) |
| Take back `SAGLAM` | | - | none |
| Take back `HASARLI` | | - | none (the kurum lowers the total by hand with a `DAMAGED` adjustment if the pieces are gone) |
| Take back `KAYIP` | - | - | `LOST_ON_RETURN` |
| Adjust by hand | +/- | | `LOST`, `DAMAGED`, `COUNT_CORRECTION` |

- A give-out larger than `available` is **refused**, nothing is saved: 409 `EQUIPMENT_NOT_AVAILABLE` with `details {availableQuantity, requestedQuantity}`. For several students the sum counts.
- A **partial return** accumulates in `returnedQuantity` (and `lostQuantity`, `damagedQuantity`); `returnedOn` and `returnCondition` show the latest return. The loan is `OPEN` while `returnedQuantity < quantity`. Returning more than `outstandingQuantity`: 409 `EQUIPMENT_RETURN_TOO_MANY`; a closed loan: 409 `EQUIPMENT_LOAN_ALREADY_RETURNED`; a not-returnable loan: 409 `EQUIPMENT_LOAN_NOT_RETURNABLE`.
- Concurrency: every stock change locks the item row first, so two give-outs cannot both take the last piece.

## 4. Upload from Excel or CSV (doc 29 section 6)

Three calls: **template**, **check** (saves nothing), **confirm**.

### Template

`GET /equipment/import/template?format=xlsx|csv&lang=tr|en`. Without `lang` the first tag of `Accept-Language` decides (`en` is English, everything else Turkish). Not gated (no plan feature needed).
- `.xlsx`: sheet `Malzeme` (`Items` in English) with the headings `Malzeme tipi`, `Adet`, `Not` (English: `Item type`, `Quantity`, `Note`), one example row, and a second sheet **`Açıklama`** (English `Notes`) that explains the columns. The example row is a normal row: the sheet says to delete it.
- `.csv`: UTF-8 with a byte order mark; Turkish uses `;`, English `,`. File names `kursbul-malzeme-sablonu.xlsx|csv`, `kursbul-equipment-template.xlsx|csv`.

Sample `malzeme.csv`:

```
Malzeme tipi;Adet;Not
Forma;20;Yeni sipariş
Antrenman çantası;50;"Siyah, logolu"
Top;12;
```

### Reading rules

- Turkish or English headings in row 1 (case and accent insensitive); columns in any order; `Not` is optional. Anything else: 400 `EQUIPMENT_HEADINGS_INVALID`.
- Only the **first sheet** of an `.xlsx`. Formulas are **never evaluated**: only the cached stored value of a cell is read (a formula cell without a stored value is an empty cell). External links and other parts of the package are ignored.
- CSV is parsed by hand: quoted fields, `""` as an escaped quote, line breaks inside quotes, `\n`, `\r\n` and `\r`, a UTF-8 byte order mark, an optional first line `sep=;`, and the separator `;` or `,` (taken from the heading line). A file that is not valid UTF-8 is read as windows-1254.
- Quantity cell: a whole number 0 to 1 000 000; `50`, ` 50 `, `50.0` and `50,00` are 50. `2.5` is `QUANTITY_NOT_INTEGER`, text is `QUANTITY_NOT_A_NUMBER`, `-3` is `QUANTITY_NEGATIVE`. `1.000` is **not** read as a thousand (`QUANTITY_NOT_INTEGER`): thousands separators are not guessed.
- Blank rows are skipped.

### Security limits (checked in this order)

1. **Size**: at most **1 MB**, checked from the upload size **before** anything is read or parsed: 413 `EQUIPMENT_FILE_TOO_LARGE`.
2. **Type**: only `.xlsx` and `.csv` (a `.txt` is read as csv). An `.xlsx` must start with the zip magic bytes `PK`; a `.csv` must **not** start with zip or old Office magic and must hold no NUL byte. Else 400 `EQUIPMENT_FILE_TYPE_INVALID` (a text file renamed `.xlsx` is refused).
3. **Rows**: at most **500 data rows**: 400 `EQUIPMENT_TOO_MANY_ROWS`. The reader stops after row 501.
4. **Zip bombs**: `.xlsx` is read with a streaming (SAX) parser over the package, never `XSSFWorkbook`, with the POI `ZipSecureFile` limits (minimum inflate ratio 0.01, entry at most 8 MB, text at most 2 MB, at most 200 entries). An unreadable package: 400 `EQUIPMENT_FILE_UNREADABLE`.
5. The file is **never stored**; it exists only in memory during the request.
6. Rate limit per kurum: `kursbul.rate-limit.equipment-uploads-per-provider-per-hour` (default **30**), counted on the check; 429 `TOO_MANY_REQUESTS`.
7. No file or empty upload: 400 `FILE_REQUIRED`. Only headings and no data rows: 400 `EQUIPMENT_FILE_EMPTY`.

### Check

`POST /equipment/import/check?lang=` multipart field `file`. Needs `EQUIPMENT` (the check is part of the write flow). Saves nothing. Answer:

```json
{
  "checkToken": "9f2c...(32 hex characters)",
  "rowCount": 5,
  "rows": [
    {"line": 2, "name": "Forma", "quantity": 20, "note": "Yeni", "status": "EXISTS", "itemId": "…",
     "currentTotal": 30, "newTotal": 50, "mergedLines": null, "errorCode": null, "message": null, "skipped": false},
    {"line": 3, "name": "Top", "quantity": 12, "note": null, "status": "NEW", "itemId": null,
     "currentTotal": null, "newTotal": 12, "mergedLines": null, "errorCode": null, "message": null, "skipped": false},
    {"line": 4, "name": "Düdük", "quantity": null, "note": null, "status": "ERROR", "itemId": null,
     "currentTotal": null, "newTotal": null, "mergedLines": null,
     "errorCode": "QUANTITY_NOT_A_NUMBER", "message": "Satır 4: Adet bir sayı değil.", "skipped": false}
  ],
  "summary": {
    "newCount": 1, "newItems": [{"line": 3, "name": "Top", "quantity": 12}],
    "increaseCount": 1, "increases": [{"line": 2, "itemId": "…", "name": "Forma", "quantity": 20, "currentTotal": 30, "newTotal": 50}],
    "skippedCount": 0, "skipped": [],
    "errorCount": 1, "errors": [{"line": 4, "errorCode": "QUANTITY_NOT_A_NUMBER", "message": "Satır 4: Adet bir sayı değil."}],
    "mergedCount": 0, "merged": [],
    "canConfirm": true
  }
}
```

- `line` is the line in the file (the heading line is 1). `rowCount` is the number of data rows read, before merging.
- Row error codes: `NAME_REQUIRED`, `NAME_TOO_LONG`, `NAME_INVALID`, `NOTE_TOO_LONG`, `NOTE_INVALID`, `QUANTITY_REQUIRED`, `QUANTITY_NOT_A_NUMBER`, `QUANTITY_NOT_INTEGER`, `QUANTITY_NEGATIVE`, `QUANTITY_TOO_LARGE`, `TOTAL_TOO_LARGE`. The `message` is Turkish by default, English with `lang=en`.
- **Duplicate names in the file are merged** (decision): rows with the same match key become **one** row with the quantities **summed**, shown at the line of the first one; `mergedLines` lists all lines and `summary.merged` shows `{name, lines, quantity}` so the kurum sees it. A line that is wrong on its own (no name, bad quantity) is its own `ERROR` row and does not take part in the merge.
- `EXISTS` rows are pre-set to add the quantity to the stock (Q-D); the screen lets the kurum switch a row to skip.
- `checkToken`: the first 32 hex characters of SHA-256 over the provider id and the sorted `nameKey=currentTotal` (or `-` for a type that does not exist) of every non-error row of the file. It fingerprints the stock of the types in the file.

### Confirm

`POST /equipment/import/confirm?lang=`

```json
{"checkToken": "9f2c…", "rows": [
  {"line": 2, "name": "Forma", "quantity": 20, "note": "Yeni", "skip": false},
  {"line": 3, "name": "Top", "quantity": 12, "note": null, "skip": true}
]}
```

`rows` are the rows of the check that were not `ERROR` (1 to 500), **including skipped ones** (`skip: true`) so that the fingerprint covers them. The server validates every row again, locks the existing items of the file, recomputes the token and compares.

- **Stock changed** (any type of the file changed its total, or a type of the file appeared or vanished, or the rows were edited): **409 `EQUIPMENT_STOCK_CHANGED`**, nothing saved, with `details.check` holding a **fresh check answer** (new rows, summary and token). The screen shows it and the kurum confirms again.
- Otherwise **one transaction**: new types are created (with a `EXCEL_IMPORT` adjustment when quantity is above 0), existing types get the quantity added (`EXCEL_IMPORT` adjustment). The row note goes into the adjustment note, and into the item note for **new** items only. Answer 200:

```json
{"createdCount": 2, "increasedCount": 1, "skippedCount": 1, "unchangedCount": 0, "addedQuantity": 32}
```

`unchangedCount` counts rows of an existing type with quantity 0 (nothing to add). All rows skipped: 400 `EQUIPMENT_NOTHING_TO_IMPORT`. A row that fails validation: 400 `EQUIPMENT_ROW_INVALID`; a name twice in the confirm rows: 400 `EQUIPMENT_DUPLICATE_ROW`.

## 5. Plan gate and logging

- Entitlement **`EQUIPMENT`** (doc 27): on for `PRO`, `FREE_PERIOD` and `DEFAULT` (the switch off), off for `STARTER`. **Writes** (create, edit, delete, increase, adjust, give out, give to course, take back, upload check, upload confirm) call `EntitlementService.require(providerId, EQUIPMENT)`. **Reads** (list, get, history, loans, overdue, a student's equipment), the **template** and the **export** stay open after a downgrade. The export is gated by `EXPORT_EXCEL` (as for attendance and dues), not by `EQUIPMENT`.
- Activity log (doc 11): `EQUIPMENT_CREATED`, `EQUIPMENT_UPDATED` (changed field names), `EQUIPMENT_DELETED`, `EQUIPMENT_QUANTITY_INCREASED` (`quantity, oldTotal, newTotal`), `EQUIPMENT_ADJUSTED` (`delta, reason, oldTotal, newTotal`), `EQUIPMENT_GIVEN` (`returnable, loanCount, totalQuantity, via` STUDENTS or COURSE, `courseId`), `EQUIPMENT_RETURNED` (`loanId, quantity, condition`), `EQUIPMENT_IMPORTED` (`created, increased, skipped, addedQuantity`), `EXPORT_EQUIPMENT` (`openLoans, items`); target type `EQUIPMENT_ITEM`. The log holds ids, counts, numbers and enum values only: **never an item name, a student name or a note.**

## 6. Excel export

`GET /equipment/export?acknowledgeKvkk=true` (the flag is required: 400 `KVKK_ACKNOWLEDGEMENT_REQUIRED`). Needs `EXPORT_EXCEL` and passes the `ExportLimiter`, like the other exports. File `malzeme-<day>.xlsx`; the sheets and the look are in [doc 24](24-api-exports.md) section 4a, `Cache-Control: no-store`. Sheets, after `Özet` and `Geciken iadeler`:

- **`Öğrencilerde`** (who holds what): `Malzeme tipi, Öğrenci, Adet (pieces still out), Veriliş tarihi, Beklenen iade tarihi, Gecikti (Evet/Hayır), Not`; one row per open returnable loan. At most 50 000 rows (400 `EXPORT_TOO_LARGE`).
- **`Stok`**: `Malzeme tipi, Toplam, Öğrencilerde, Depoda, Kullanım oranı, Not`; one row per item.
- **`Bilgi`**: the KVKK warning.

Text cells that start with `=`, `+`, `-`, `@` or a tab get an apostrophe in front (formula guard); no text from a person is in a formula. Quantities are numeric cells. The file holds student names (personal data): the KVKK flag and the log entry (`EXPORT_EQUIPMENT`, no names) apply.

## 7. Cascades and "download my data"

- **Student deleted** (doc 30): refused with 409 **`STUDENT_HAS_EQUIPMENT_OUT`** while the student has an open returnable loan (the kurum takes the pieces back first). Otherwise the student's closed and given-away loans go with the student (FK cascade); the `GIVEN_AWAY` adjustment stays and loses its `loan_id` (set null), so the numbers stay explained. The `STUDENT_DELETED` log entry gets `equipmentLoans` (count).
- **Provider deleted**: items, loans and adjustments cascade.
- **Item deleted**: its adjustments cascade (only possible with no loans).
- **Download my data** ([doc 17](17-api-users.md)): `linkedStudents[].equipment[]` has the loans of the student that belong to this account: `id, itemName, quantity, returnable, givenOn, expectedBackOn, returnedQuantity, lostQuantity, damagedQuantity, returnedOn, returnCondition`. **The kurum's note is not included.**

## 8. Error codes

| Status | Codes |
|---|---|
| 400 | `EQUIPMENT_NAME_INVALID`, `EQUIPMENT_NOTE_INVALID`, `EQUIPMENT_TOTAL_TOO_LARGE`, `EQUIPMENT_DATE_INVALID`, `EQUIPMENT_DUPLICATE_STUDENT`, `EQUIPMENT_COURSE_HAS_NO_STUDENTS`, `EQUIPMENT_TOO_MANY_STUDENTS`, `EQUIPMENT_REASON_INVALID`, `EQUIPMENT_DELTA_INVALID`, `EQUIPMENT_FILE_TYPE_INVALID`, `EQUIPMENT_FILE_UNREADABLE`, `EQUIPMENT_FILE_EMPTY`, `EQUIPMENT_HEADINGS_INVALID`, `EQUIPMENT_TOO_MANY_ROWS`, `EQUIPMENT_ROW_INVALID`, `EQUIPMENT_DUPLICATE_ROW`, `EQUIPMENT_NOTHING_TO_IMPORT`, `FILE_REQUIRED`, `KVKK_ACKNOWLEDGEMENT_REQUIRED`, `EXPORT_TOO_LARGE`, `INVALID_PAGE`, `VALIDATION_FAILED`, `INVALID_REQUEST` |
| 401 | `UNAUTHENTICATED` |
| 403 | `FORBIDDEN`, `PLAN_FEATURE_NOT_INCLUDED` |
| 404 | `EQUIPMENT_NOT_FOUND`, `EQUIPMENT_LOAN_NOT_FOUND`, `STUDENT_NOT_FOUND`, `COURSE_NOT_FOUND`, `PROVIDER_NOT_FOUND` |
| 409 | `EQUIPMENT_ALREADY_EXISTS` (`details.existing`), `EQUIPMENT_NOT_AVAILABLE` (`details.availableQuantity`, `details.requestedQuantity`), `EQUIPMENT_BELOW_OUT`, `EQUIPMENT_HAS_LOANS`, `EQUIPMENT_LOAN_NOT_RETURNABLE`, `EQUIPMENT_LOAN_ALREADY_RETURNED`, `EQUIPMENT_RETURN_TOO_MANY`, `EQUIPMENT_STOCK_CHANGED` (`details.check`), `STALE_VERSION`, `STUDENT_HAS_EQUIPMENT_OUT` |
| 413 | `EQUIPMENT_FILE_TOO_LARGE` |
| 415 | `UNSUPPORTED_MEDIA_TYPE` (the check without a multipart body) |
| 429 | `TOO_MANY_REQUESTS` |

The error body is `{code, message}`; since this step it may also hold **`details`** (an object, omitted when empty) for the codes marked above. Clients that ignore unknown fields are not affected.

## 9. Migration V34

`V34__equipment.sql`: tables `equipment_item` (unique `provider_id, name_key`; `total_quantity` check 0 to 10 000 000), `equipment_loan` (checks on the returned, lost and damaged quantities, on not-returnable loans, on the condition values; partial indexes for open and overdue loans) and `equipment_adjustment` (`delta <> 0`, `total_after`, reason check, `loan_id` FK set null); replaces the `plan_entitlement.feature_key` check to add `EQUIPMENT` and seeds it (on for every plan except STARTER).

## 10. Decisions where the docs were silent

- **Duplicate names in a file are merged** (summed), shown in the check, not refused.
- **Partial returns** accumulate on one loan; the lost and damaged counts are kept per loan; `returnedOn` and `returnCondition` describe the latest return.
- **A damaged return does not lower the total** automatically; the kurum decides with a `DAMAGED` adjustment. A lost return does (`LOST_ON_RETURN`).
- **The initial quantity** at creation is a `PURCHASED` adjustment, so the history explains every piece.
- **The check needs `EQUIPMENT`** (it is part of the write flow and uses the rate limit); the template does not.
- **An item with any loan row cannot be deleted**, even when all is back (the history of who had it matters); the kurum can set the total to 0 by adjustments.
- **Student delete is refused** while equipment is out, instead of silently losing the loan.
- **Empty (0 byte) upload** is `FILE_REQUIRED` (the multipart layer treats it as no file); a file with headings only is `EQUIPMENT_FILE_EMPTY`.
- **EXISTS rows with quantity 0** are accepted and counted as `unchangedCount`, not as increases.
- **The note of an upload row** goes to the adjustment, and to the item only when the item is new.
- **Language**: `lang=en` is English, any other `lang` is Turkish; without `lang`, `Accept-Language` decides; the default is Turkish.

## 11. Tests

`EquipmentRulesTest`, `EquipmentFileReaderTest` (no Spring), `EquipmentApiTest`, `EquipmentImportApiTest`, `EquipmentPlanGateTest`, the equipment sections of `IdorMatrixTest`, and `MigrationsTest` (34). Test spreadsheets are built with POI inside the tests; no binary file is committed.

Not built: the veli side and push (M7), the web and app screens, per-piece tracking, photos, stock alerts.
