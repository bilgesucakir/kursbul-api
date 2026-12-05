package com.kursbul.api.controller.provider;

import com.kursbul.api.dto.provider.ServiceAreaRequest;
import com.kursbul.api.dto.provider.ServiceAreaResponse;
import com.kursbul.api.service.provider.ServiceAreaService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Provider service areas", description = "Districts a provider serves (individuals without a venue)")
@RestController
@RequestMapping(path = "/api/v1/providers/{providerId}/service-areas", produces = MediaType.APPLICATION_JSON_VALUE)
public class ServiceAreaController {

    private final ServiceAreaService areas;

    public ServiceAreaController(ServiceAreaService areas) {
        this.areas = areas;
    }

    @Operation(summary = "List the service area districts")
    @GetMapping
    @PreAuthorize("@access.isProviderMember(#providerId) or @access.isAdmin()")
    public List<ServiceAreaResponse> get(@PathVariable UUID providerId) {
        return areas.get(providerId);
    }

    @Operation(summary = "Replace the service area with this list of districts (owner, at most 50)")
    @PutMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("@access.isProviderMember(#providerId) or @access.isAdmin()")
    public List<ServiceAreaResponse> replace(@PathVariable UUID providerId, @Valid @RequestBody ServiceAreaRequest request) {
        return areas.replace(providerId, request.districtIds());
    }
}
