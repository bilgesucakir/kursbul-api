package com.kursbul.api.service.equipment;

import com.kursbul.api.dto.common.PageResponse;
import com.kursbul.api.dto.equipment.EquipmentGiveCourseRequest;
import com.kursbul.api.dto.equipment.EquipmentGiveRequest;
import com.kursbul.api.dto.equipment.EquipmentGiveResponse;
import com.kursbul.api.dto.equipment.EquipmentLoanResponse;
import com.kursbul.api.dto.equipment.EquipmentLoanSort;
import com.kursbul.api.dto.equipment.EquipmentReturnRequest;
import com.kursbul.api.dto.equipment.EquipmentReturnResponse;
import com.kursbul.api.dto.equipment.EquipmentStudentLoansResponse;
import com.kursbul.api.dto.equipment.LoanStatusFilter;
import java.util.UUID;

/** Giving equipment out and taking it back (doc 34). OWNER and STAFF of the provider; the writes need the entitlement {@code EQUIPMENT}. */
public interface EquipmentLoanService {

    /** "Ver": to one or more students, all or nothing. 409 {@code EQUIPMENT_NOT_AVAILABLE} when the pieces are more than the available count. */
    EquipmentGiveResponse give(UUID providerId, UUID itemId, EquipmentGiveRequest request);

    /** "Ver" to a whole course: every student with an open enrolment gets the same quantity. */
    EquipmentGiveResponse giveToCourse(UUID providerId, UUID itemId, EquipmentGiveCourseRequest request);

    /** "Geri al": a (partial) return of one loan; KAYIP lowers the total by an automatic adjustment. */
    EquipmentReturnResponse takeBack(UUID providerId, UUID itemId, UUID loanId, EquipmentReturnRequest request);

    PageResponse<EquipmentLoanResponse> itemLoans(UUID providerId, UUID itemId, LoanStatusFilter status, int page, int size);

    /**
     * The loans of the whole kurum: who holds what, how many and since when. All filters are optional: one item, a part of the item or student name
     * ({@code q}, Turkish letters folded), {@code status} (default OPEN: held now) and {@code overdueOnly}. 404 {@code EQUIPMENT_NOT_FOUND} for a foreign item.
     */
    PageResponse<EquipmentLoanResponse> allLoans(UUID providerId, UUID itemId, String q, LoanStatusFilter status, boolean overdueOnly, EquipmentLoanSort sort,
                                                 int page, int size);

    /** What a student holds now and held before. */
    EquipmentStudentLoansResponse studentLoans(UUID providerId, UUID studentId, LoanStatusFilter status, int page, int size);

    /** Open returnable loans whose expected return day has passed. */
    PageResponse<EquipmentLoanResponse> overdue(UUID providerId, int page, int size);
}
