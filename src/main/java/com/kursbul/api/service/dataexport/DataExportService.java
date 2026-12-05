package com.kursbul.api.service.dataexport;

import com.kursbul.api.dto.dataexport.DataExportResponse;
import java.util.UUID;

/**
 * Builds the "download my data" file of one account (doc 17). Ownership is checked by the controller (@access); every query
 * is scoped by that account id, so nothing of another account can end up in the file. Reads in one transaction, so the file is
 * one consistent snapshot. Limited to {@code kursbul.rate-limit.data-exports-per-account-per-day} (default 5) a day; the activity
 * log entry holds the counts of each section and no value.
 */
public interface DataExportService {

    DataExportResponse export(UUID accountId);
}
