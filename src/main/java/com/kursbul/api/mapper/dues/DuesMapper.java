package com.kursbul.api.mapper.dues;

import com.kursbul.api.dto.dues.DuesRecordResponse;
import com.kursbul.api.dto.dues.DuesReminderResponse;
import com.kursbul.api.entity.course.CourseEntity;
import com.kursbul.api.entity.course.enums.BillingPeriod;
import com.kursbul.api.entity.dues.DuesPaymentEntity;
import com.kursbul.api.util.attendance.AttendanceRules;
import com.kursbul.api.util.dues.DuesRules;
import java.time.LocalDate;
import org.springframework.stereotype.Component;

/** Entities to the dues DTOs (doc 33). */
@Component
public class DuesMapper {

    public DuesRecordResponse record(DuesPaymentEntity d) {
        boolean oneTime = d.getBillingPeriod() == BillingPeriod.ONE_TIME;
        LocalDate start = oneTime ? null : d.getPeriodStart();
        return new DuesRecordResponse(d.getId(), d.getCourse().getId(), d.getCourse().getName(), d.getStudent().getId(), d.getStudent().getFirstName(),
                d.getStudent().getLastName(), d.getVersion(), d.getBillingPeriod(), start,
                oneTime ? null : DuesRules.periodEnd(d.getBillingPeriod(), d.getPeriodStart()), d.getPeriodLabel(), d.getAmount(), d.getPrefillAmount(),
                d.isDifferentAmountEntered(), d.getPaidOn(), DuesRules.paidLate(d), d.getNote(), d.getStatus(), d.getCancelReason(), d.getCancelledAt(),
                AttendanceRules.personName(d.getCancelledBy()), AttendanceRules.personName(d.getRecordedBy()),
                AttendanceRules.personName(d.getUpdatedBy()), d.getCreatedAt(), d.getUpdatedAt());
    }

    /** The reminder setting of a course; off when no days are stored. */
    public DuesReminderResponse reminder(CourseEntity c) {
        return DuesReminderResponse.of(c.getDuesReminderStartDay() == null ? null : c.getDuesReminderStartDay().intValue(),
                c.getDuesReminderEndDay() == null ? null : c.getDuesReminderEndDay().intValue());
    }
}
