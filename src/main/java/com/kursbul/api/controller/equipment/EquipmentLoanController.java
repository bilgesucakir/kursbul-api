package com.kursbul.api.controller.equipment;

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
import com.kursbul.api.service.equipment.EquipmentLoanService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Giving equipment out and taking it back, the lists of loans (doc 34). OWNER and STAFF of the provider only (an admin gets 403 as well). The writes need
 * the entitlement {@code EQUIPMENT}; the lists stay open after a downgrade.
 */
@Tag(name = "Equipment (provider)", description = "Malzeme takibi: types, stock changes, history (doc 34)")
@RestController
@RequestMapping(path = "/api/v1/providers/{providerId}", produces = MediaType.APPLICATION_JSON_VALUE)
public class EquipmentLoanController {

    private static final String MEMBER = "@access.isProviderMember(#providerId)";

    private final EquipmentLoanService loans;

    public EquipmentLoanController(EquipmentLoanService loans) {
        this.loans = loans;
    }

    @Operation(summary = "\"Ver\": give a type to one or more students, a quantity each (all or nothing). returnable true = Geri alınacak (counts as out until it is taken back), false = Geri alınmayacak (lowers the total). 409 EQUIPMENT_NOT_AVAILABLE when the pieces are more than the available count. Needs EQUIPMENT")
    @PostMapping(path = "/equipment/{itemId}/loans", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize(MEMBER)
    public EquipmentGiveResponse give(@PathVariable UUID providerId, @PathVariable UUID itemId, @Valid @RequestBody EquipmentGiveRequest request) {
        return loans.give(providerId, itemId, request);
    }

    @Operation(summary = "\"Ver\" to a whole course: every student with an open enrolment gets the same quantity. Needs EQUIPMENT")
    @PostMapping(path = "/equipment/{itemId}/loans/course", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize(MEMBER)
    public EquipmentGiveResponse giveToCourse(@PathVariable UUID providerId, @PathVariable UUID itemId, @Valid @RequestBody EquipmentGiveCourseRequest request) {
        return loans.giveToCourse(providerId, itemId, request);
    }

    @Operation(summary = "\"Geri al\": take back quantity pieces of a loan with the condition SAGLAM, HASARLI or KAYIP (a partial return is allowed; KAYIP lowers the total). Needs EQUIPMENT")
    @PostMapping(path = "/equipment/{itemId}/loans/{loanId}/return", consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize(MEMBER)
    public EquipmentReturnResponse takeBack(@PathVariable UUID providerId, @PathVariable UUID itemId, @PathVariable UUID loanId,
                                            @Valid @RequestBody EquipmentReturnRequest request) {
        return loans.takeBack(providerId, itemId, loanId, request);
    }

    @Operation(summary = "The loans of a type (status ALL, OPEN, CLOSED), newest first")
    @GetMapping("/equipment/{itemId}/loans")
    @PreAuthorize(MEMBER)
    public PageResponse<EquipmentLoanResponse> itemLoans(@PathVariable UUID providerId, @PathVariable UUID itemId,
                                                         @RequestParam(defaultValue = "ALL") LoanStatusFilter status,
                                                         @RequestParam(defaultValue = "0") @Min(0) int page,
                                                         @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return loans.itemLoans(providerId, itemId, status, page, size);
    }

    @Operation(summary = "The loans of the whole kurum: who holds what, how many and since when. Optional itemId, q (part of the item or student name, up to 100 characters), status OPEN (default) / CLOSED / ALL, overdueOnly; "
            + "sort GIVEN_DESC (default) / GIVEN_ASC / EXPECTED_ASC / EXPECTED_DESC / ITEM_ASC / ITEM_DESC / STUDENT_ASC / STUDENT_DESC / QUANTITY_ASC / QUANTITY_DESC, else 400; page, size up to 100. Never gated")
    @GetMapping("/equipment/loans")
    @PreAuthorize(MEMBER)
    public PageResponse<EquipmentLoanResponse> allLoans(@PathVariable UUID providerId, @RequestParam(required = false) UUID itemId,
                                                        @RequestParam(required = false) @Size(max = 100) String q,
                                                        @RequestParam(defaultValue = "OPEN") LoanStatusFilter status,
                                                        @RequestParam(defaultValue = "false") boolean overdueOnly,
                                                        @RequestParam(required = false) EquipmentLoanSort sort,
                                                        @RequestParam(defaultValue = "0") @Min(0) int page,
                                                        @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return loans.allLoans(providerId, itemId, q, status, overdueOnly, sort, page, size);
    }

    @Operation(summary = "Overdue returns: open returnable loans whose expected return day is before today, the oldest first")
    @GetMapping("/equipment/overdue")
    @PreAuthorize(MEMBER)
    public PageResponse<EquipmentLoanResponse> overdue(@PathVariable UUID providerId, @RequestParam(defaultValue = "0") @Min(0) int page,
                                                       @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return loans.overdue(providerId, page, size);
    }

    @Operation(summary = "The equipment of a student: held now (status OPEN) and before (CLOSED), with the pieces held now. A student of another kurum is 404 STUDENT_NOT_FOUND")
    @GetMapping("/students/{studentId}/equipment")
    @PreAuthorize(MEMBER)
    public EquipmentStudentLoansResponse studentLoans(@PathVariable UUID providerId, @PathVariable UUID studentId,
                                                      @RequestParam(defaultValue = "ALL") LoanStatusFilter status,
                                                      @RequestParam(defaultValue = "0") @Min(0) int page,
                                                      @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return loans.studentLoans(providerId, studentId, status, page, size);
    }
}
