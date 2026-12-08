package com.kursbul.api.dto.equipment;

import com.kursbul.api.dto.common.PageResponse;

/** The equipment of a student: a page of loans ({@code status} filter ALL, OPEN = held now, CLOSED = before) and the number of pieces held now. */
public record EquipmentStudentLoansResponse(long heldNowQuantity, PageResponse<EquipmentLoanResponse> loans) {
}
