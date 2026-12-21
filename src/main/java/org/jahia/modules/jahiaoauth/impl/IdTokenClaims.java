package org.jahia.modules.jahiaoauth.impl;

import org.apache.commons.lang.StringUtils;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

/**
 * Reads the claims of an OpenID Connect ID token that was issued for the connector's client.
 * <p>
 * The signature is not checked: the token comes from the token endpoint over TLS, which OpenID Connect Core 3.1.3.7
 * accepts in place of a signature check.
 */
final class IdTokenClaims {
    private static final Logger logger = LoggerFactory.getLogger(IdTokenClaims.class);
    private static final String AUDIENCE = "aud";

    private IdTokenClaims() {
    }

    /**
     * Returns the claims of the ID token, or {@code null} when there is no token, when its payload is unreadable, or
     * when its audience does not hold the client ID.
     */
    static JSONObject read(String idToken, String clientId) {
        if (StringUtils.isBlank(idToken)) {
            return null;
        }
        String[] segments = idToken.split("\\.", -1);
        if (segments.length != 3) {
            logger.warn("The ID token is not a JWS: the mappings read none of its claims");
            return null;
        }
        JSONObject claims;
        try {
            claims = new JSONObject(new String(Base64.getUrlDecoder().decode(segments[1]), StandardCharsets.UTF_8));
        } catch (IllegalArgumentException | JSONException e) {
            logger.warn("The payload of the ID token is unreadable: the mappings read none of its claims");
            return null;
        }
        if (!isIssuedFor(claims, clientId)) {
            logger.warn("The ID token audience {} does not hold the client ID {} of the connector: the mappings read none of its claims",
                    claims.opt(AUDIENCE), clientId);
            return null;
        }
        return claims;
    }

    private static boolean isIssuedFor(JSONObject claims, String clientId) {
        if (StringUtils.isBlank(clientId)) {
            return false;
        }
        Object audience = claims.opt(AUDIENCE);
        if (audience instanceof JSONArray) {
            for (Object entry : (JSONArray) audience) {
                if (clientId.equals(entry)) {
                    return true;
                }
            }
            return false;
        }
        return clientId.equals(audience);
    }
}
