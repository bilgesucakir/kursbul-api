package com.kursbul.api.client;

import org.springframework.security.oauth2.jwt.JwtDecoder;

/**
 * The signature check of the provider tokens (RS256, JWKS cached by Nimbus). One bean on purpose, not two
 * {@link JwtDecoder} beans: the resource server needs exactly one JwtDecoder (our own HS256 one). Tests replace this
 * bean with decoders that use their own RSA key.
 */
public record SocialJwtDecoders(JwtDecoder google, JwtDecoder apple) {
}
