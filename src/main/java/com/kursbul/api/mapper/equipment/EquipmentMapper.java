package com.kursbul.api.mapper.equipment;

import com.kursbul.api.dto.equipment.EquipmentItemResponse;
import com.kursbul.api.dto.equipment.EquipmentLoanResponse;
import com.kursbul.api.entity.equipment.EquipmentItemEntity;
import com.kursbul.api.entity.equipment.EquipmentLoanEntity;
import com.kursbul.api.util.attendance.AttendanceRules;
import java.time.LocalDate;
import org.springframework.stereotype.Component;

/** Entities to the equipment DTOs (doc 34). */
@Component
public class EquipmentMapper {

    public static final String OPEN = "OPEN";
    public static final String RETURNED = "RETURNED";
    public static final String GIVEN_AWAY = "GIVEN_AWAY";

    public EquipmentItemResponse item(EquipmentItemEntity i, long out) {
        int o = (int) out;
        return new EquipmentItemResponse(i.getId(), i.getName(), i.getNote(), i.getTotalQuantity(), o, i.getTotalQuantity() - o, i.getVersion(),
                i.getCreatedAt(), i.getUpdatedAt());
    }

    public static String statusOf(EquipmentLoanEntity l) {
        if (!l.isReturnable()) {
            return GIVEN_AWAY;
        }
        return l.outstanding() > 0 ? OPEN : RETURNED;
    }

    public EquipmentLoanResponse loan(EquipmentLoanEntity l, LocalDate today) {
        String status = statusOf(l);
        boolean overdue = OPEN.equals(status) && l.getExpectedBackOn() != null && l.getExpectedBackOn().isBefore(today);
        return new EquipmentLoanResponse(l.getId(), l.getItem().getId(), l.getItem().getName(), l.getStudent().getId(), l.getStudent().getFirstName(),
                l.getStudent().getLastName(), l.getQuantity(), l.isReturnable(), status, l.getGivenOn(), l.getExpectedBackOn(), l.getReturnedQuantity(),
                l.outstanding(), l.getLostQuantity(), l.getDamagedQuantity(), l.getReturnedOn(), l.getReturnCondition(), overdue, l.getNote(),
                AttendanceRules.personName(l.getRecordedBy()), AttendanceRules.personName(l.getReturnedBy()), l.getCreatedAt(), l.getUpdatedAt());
    }
}
