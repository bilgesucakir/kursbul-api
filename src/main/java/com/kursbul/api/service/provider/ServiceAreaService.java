package com.kursbul.api.service.provider;

import com.kursbul.api.dto.provider.ServiceAreaResponse;
import java.util.List;
import java.util.UUID;

/** The districts a provider serves (doc 02; required for an individual without a venue). Replace semantics. */
public interface ServiceAreaService {

    List<ServiceAreaResponse> get(UUID providerId);

    /** Sets the complete list. Duplicates are ignored; an unknown district gives 400 UNKNOWN_DISTRICT and changes nothing. */
    List<ServiceAreaResponse> replace(UUID providerId, List<Integer> districtIds);
}
