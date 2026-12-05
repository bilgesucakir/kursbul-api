package com.kursbul.api.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.kursbul.api.support.ApplicationTestBase;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.result.MockMvcResultMatchers;

/** GET /accounts/{id}/blocks lists what the account blocked; blocking and unblocking stay on the existing chat routes. */
class BlockedProvidersTest extends ApplicationTestBase {

    @Test
    void listsOnlyProvidersBlockedByThisAccountByNameAndDisappearsOnUnblock() throws Exception {
        Org org = org();
        Login u = plainUser();
        Login other = plainUser();
        String base = "/api/v1/accounts/" + u.accountId() + "/conversations";
        String thread = read(mvc.perform(authed(postJson(base, toJson(Map.of("providerId", org.providerId(), "body", "hello"))), u.token()))
                .andExpect(MockMvcResultMatchers.status().isCreated()).andReturn().getResponse().getContentAsString(), "$.id");
        String blocks = "/api/v1/accounts/" + u.accountId() + "/blocks";

        assertThat(mvc.perform(authed(get(blocks), u.token())).andExpect(MockMvcResultMatchers.status().isOk()).andReturn().getResponse().getContentAsString()).isEqualTo("[]");

        mvc.perform(authed(post(base + "/" + thread + "/block"), u.token())).andExpect(MockMvcResultMatchers.status().isOk());
        String json = mvc.perform(authed(get(blocks), u.token())).andExpect(MockMvcResultMatchers.status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(read(json, "$.length()")).isEqualTo("1");
        assertThat(read(json, "$[0].providerId")).isEqualTo(org.providerId());
        assertThat(read(json, "$[0].conversationId")).isEqualTo(thread);
        assertThat(read(json, "$[0].providerName")).isNotBlank();
        assertThat(json).doesNotContain(org.owner().email());
        // Someone else sees nothing of it, and cannot ask for this account's list.
        assertThat(mvc.perform(authed(get("/api/v1/accounts/" + other.accountId() + "/blocks"), other.token())).andReturn().getResponse().getContentAsString()).isEqualTo("[]");
        mvc.perform(authed(get(blocks), other.token())).andExpect(MockMvcResultMatchers.status().isForbidden());

        mvc.perform(authed(post(base + "/" + thread + "/unblock"), u.token())).andExpect(MockMvcResultMatchers.status().isOk());
        assertThat(mvc.perform(authed(get(blocks), u.token())).andReturn().getResponse().getContentAsString()).isEqualTo("[]");
    }
}
