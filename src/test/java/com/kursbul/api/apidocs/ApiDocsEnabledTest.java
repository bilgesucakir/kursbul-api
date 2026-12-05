package com.kursbul.api.apidocs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.kursbul.api.support.AuthTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

/** The OpenAPI document is served without a token only when springdoc is switched on (profile "local"). */
@TestPropertySource(properties = {"springdoc.api-docs.enabled=true", "springdoc.swagger-ui.enabled=true"})
class ApiDocsEnabledTest extends AuthTestBase {

    @Test
    void apiDocs_servedWithoutToken_withPathsBearerSchemeAndErrorSchema() throws Exception {
        String body = mvc.perform(getReq("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.info.title").value("Kursbul API"))
                .andExpect(jsonPath("$.paths['/api/v1/reference/cities']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/auth/login']").exists())
                .andExpect(jsonPath("$.components.securitySchemes.bearerAuth.scheme").value("bearer"))
                .andExpect(jsonPath("$.components.schemas.ApiError").exists())
                // public endpoint: empty security requirement; protected endpoint: bearerAuth + common errors
                .andExpect(jsonPath("$.paths['/api/v1/auth/login'].post.security.length()").value(0))
                .andExpect(jsonPath("$.paths['/api/v1/accounts/{accountId}'].get.responses['401']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/accounts/{accountId}'].get.responses['429']").exists())
                // reference data and public search are public too (doc 14, doc 18)
                .andExpect(jsonPath("$.paths['/api/v1/reference/cities'].get.security.length()").value(0))
                .andExpect(jsonPath("$.paths['/api/v1/courses/search'].get.security.length()").value(0))
                .andReturn().getResponse().getContentAsString();
        assertThat(body).contains("/api/v1/reference/cities", "/api/v1/auth/login", "bearerAuth");
    }

    @Test
    void swaggerUi_reachableWithoutToken() throws Exception {
        // springdoc redirects /swagger-ui.html to the UI; the point is that security does not answer 401 / 403.
        int status = mvc.perform(getReq("/swagger-ui/index.html")).andReturn().getResponse().getStatus();
        assertThat(status).isEqualTo(200);
    }
}
