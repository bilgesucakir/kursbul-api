package com.kursbul.api.service.search;

import com.kursbul.api.dto.common.PageResponse;
import com.kursbul.api.dto.search.ProviderCardResponse;
import com.kursbul.api.dto.search.PublicProviderResponse;
import com.kursbul.api.entity.provider.enums.ProviderType;
import com.kursbul.api.util.search.PublicVisibility;
import java.util.List;
import java.util.UUID;

/**
 * Public provider browsing (doc 18): search and the public page. Only active providers (see {@link PublicVisibility});
 * anything else answers 404 PROVIDER_NOT_FOUND, like an id that does not exist. Contact data (phone, email), key
 * people and members are never part of the public answers.
 */
public interface PublicProviderService {

    PageResponse<ProviderCardResponse> search(String q, List<ProviderType> types, Integer cityId, Integer districtId, int page, int size);

    PublicProviderResponse get(UUID providerId);
}
