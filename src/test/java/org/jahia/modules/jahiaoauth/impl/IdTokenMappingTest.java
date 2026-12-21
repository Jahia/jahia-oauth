package org.jahia.modules.jahiaoauth.impl;

import com.github.scribejava.apis.openid.OpenIdOAuth2AccessToken;
import com.github.scribejava.core.model.OAuth2AccessToken;
import org.jahia.modules.jahiaauth.service.ConnectorConfig;
import org.jahia.modules.jahiaauth.service.ConnectorPropertyInfo;
import org.jahia.modules.jahiaauth.service.ConnectorService;
import org.jahia.modules.jahiaauth.service.MapperConfig;
import org.jahia.modules.jahiaauth.service.Mapping;
import org.jahia.modules.jahiaauth.service.Settings;
import org.json.JSONObject;
import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

/**
 * The testable scenarios of jahia-oauth#232: a mapping reads a claim of the OpenID ID token.
 */
public class IdTokenMappingTest {

    private static final String CLIENT_ID = "client-1";
    private static final String CONNECTOR_NAME = "OidcConnector";
    private static final String SIGNED_HEADER = "{\"alg\":\"RS256\"}";
    private static final String SIGNATURE = "c2lnbmF0dXJl";
    private static final String CLAIMS = "{\"aud\":\"" + CLIENT_ID + "\",\"sub\":\"u1\",\"email\":\"id-token@example.org\","
            + "\"groups\":[\"A\",\"B\"],\"roles\":[\"Editor\"]}";
    private static final String USER_INFO = "{\"sub\":\"u1\",\"email\":\"userinfo@example.org\"}";

    // As the OpenID Connect connector of jahia-oauth-oidc, which declares no property.
    private static final ConnectorService NO_DECLARED_PROPERTIES = new ConnectorService() {
        @Override
        public List<ConnectorPropertyInfo> getAvailableProperties() {
            return Collections.emptyList();
        }

        @Override
        public void validateSettings(ConnectorConfig settings) {
            // nothing to validate
        }
    };

    private final JahiaOAuthServiceImpl service = new JahiaOAuthServiceImpl();

    @Test
    public void aClaimIsReadByName() {
        Map<String, Object> properties = signIn(USER_INFO, idToken(CLAIMS), "groups");

        assertEquals(Arrays.asList("A", "B"), properties.get("groups"));
    }

    @Test
    public void aClaimIsReadByJsonPath() {
        Map<String, Object> properties = signIn(USER_INFO, idToken(CLAIMS), "$.roles[0]");

        assertEquals("Editor", properties.get("$.roles[0]"));
    }

    @Test
    public void aListReadByJsonPathStaysAList() {
        Map<String, Object> properties = signIn(USER_INFO, idToken(CLAIMS), "$.groups");

        assertEquals(Arrays.asList("A", "B"), properties.get("$.groups"));
    }

    @Test
    public void theUserInfoValueWins() {
        Map<String, Object> properties = signIn(USER_INFO, idToken(CLAIMS), "email");

        assertEquals("userinfo@example.org", properties.get("email"));
    }

    @Test
    public void aConnectorWithNoUserInfoUrlReadsTheIdToken() {
        Map<String, Object> properties = signIn(null, idToken(CLAIMS), "groups");

        assertEquals(Arrays.asList("A", "B"), properties.get("groups"));
    }

    @Test
    public void anIdTokenForAnotherClientIsNotRead() {
        String claims = CLAIMS.replace("\"aud\":\"" + CLIENT_ID + "\"", "\"aud\":\"other-client\"");

        Map<String, Object> properties = signIn(USER_INFO, idToken(claims), "groups", "$.roles[0]", "email");

        assertFalse(properties.containsKey("groups"));
        assertFalse(properties.containsKey("$.roles[0]"));
        assertEquals("userinfo@example.org", properties.get("email"));
    }

    @Test
    public void withNoIdTokenTheMappingsBehaveAsToday() {
        Map<String, Object> today = signIn(USER_INFO, new OAuth2AccessToken("bearer-only"), "groups", "email");

        assertEquals(Collections.singletonMap("email", "userinfo@example.org"), today);
        assertEquals(today, signIn(USER_INFO, new OpenIdOAuth2AccessToken("bearer", null, null), "groups", "email"));
    }

    @Test
    public void anUnsignedIdTokenIsStillRefused() {
        OpenIdOAuth2AccessToken accessToken = new OpenIdOAuth2AccessToken("bearer",
                encode("{\"alg\":\"none\"}") + "." + encode(CLAIMS) + ".", null);

        assertThrows(IllegalArgumentException.class, () -> signIn(USER_INFO, accessToken, "groups"));
    }

    @Test
    public void anInactiveMapperReadsNoClaim() {
        ConnectorConfig config = connector("groups");
        config.getMappers().get(0).setActive(false);
        Map<String, Object> properties = new HashMap<>();

        service.addIdTokenProperties(config, idToken(CLAIMS), properties);

        assertTrue(properties.isEmpty());
    }

    /**
     * Fills the properties as a sign-in does: the UserInfo response first, when there is one, then the ID token.
     */
    private Map<String, Object> signIn(String userInfo, OAuth2AccessToken accessToken, String... connectorProperties) {
        ConnectorConfig config = connector(connectorProperties);
        Map<String, Object> properties = new HashMap<>();
        if (userInfo != null) {
            service.addUserInfoProperties(NO_DECLARED_PROPERTIES, config, new JSONObject(userInfo), properties);
        }
        service.addIdTokenProperties(config, accessToken, properties);
        return properties;
    }

    private static ConnectorConfig connector(String... connectorProperties) {
        Settings settings = new Settings();
        settings.setSiteKey("site");
        settings.getProperties().put(CONNECTOR_NAME + ".apiKey", CLIENT_ID);
        ConnectorConfig config = new ConnectorConfig(settings, CONNECTOR_NAME);
        MapperConfig mapper = new MapperConfig("jcrOAuthProvider", null);
        mapper.setActive(true);
        for (String connectorProperty : connectorProperties) {
            mapper.getMappings().add(new Mapping(connectorProperty, "field-" + connectorProperty));
        }
        config.getMappers().add(mapper);
        return config;
    }

    private static OpenIdOAuth2AccessToken idToken(String claims) {
        return new OpenIdOAuth2AccessToken("bearer", encode(SIGNED_HEADER) + "." + encode(claims) + "." + SIGNATURE, null);
    }

    private static String encode(String json) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(json.getBytes(StandardCharsets.UTF_8));
    }
}
