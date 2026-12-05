package com.kursbul.api.service.provider;

import com.kursbul.api.dto.provider.MemberResponse;
import com.kursbul.api.entity.provider.enums.ProviderMemberRole;
import java.util.List;
import java.util.UUID;

/**
 * The managers of a provider (doc 02, "Managers and permissions"): list, change role, remove or leave.
 * Changes lock the provider row first, so two owners cannot demote or remove each other at the same time and
 * leave the provider without an owner.
 */
public interface ProviderMemberService {

    List<MemberResponse> list(UUID providerId);

    MemberResponse changeRole(UUID providerId, UUID accountId, ProviderMemberRole newRole);

    /** An owner removes a manager, or a manager leaves ({@code accountId} is the caller). The account itself stays. */
    void remove(UUID providerId, UUID accountId);
}
