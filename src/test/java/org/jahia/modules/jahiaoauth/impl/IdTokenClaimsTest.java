package org.jahia.modules.jahiaoauth.impl;

import org.json.JSONObject;
import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

public class IdTokenClaimsTest {

    private static final String CLIENT_ID = "client-1";
    private static final String HEADER = encode("{\"alg\":\"RS256\"}");
    private static final String SIGNATURE = "c2lnbmF0dXJl";

    @Test
    public void anAudienceThatIsTheClientIdIsRead() {
        JSONObject claims = IdTokenClaims.read(token("{\"aud\":\"client-1\",\"sub\":\"u1\"}"), CLIENT_ID);

        assertEquals("u1", claims.getString("sub"));
    }

    @Test
    public void anAudienceListThatHoldsTheClientIdIsRead() {
        JSONObject claims = IdTokenClaims.read(token("{\"aud\":[\"other-client\",\"client-1\"],\"sub\":\"u1\"}"), CLIENT_ID);

        assertEquals("u1", claims.getString("sub"));
    }

    @Test
    public void anAudienceForAnotherClientIsNotRead() {
        assertNull(IdTokenClaims.read(token("{\"aud\":\"other-client\"}"), CLIENT_ID));
        assertNull(IdTokenClaims.read(token("{\"aud\":[\"other-client\"]}"), CLIENT_ID));
        assertNull(IdTokenClaims.read(token("{\"aud\":\"client-10\"}"), CLIENT_ID));
    }

    @Test
    public void aTokenWithNoAudienceIsNotRead() {
        assertNull(IdTokenClaims.read(token("{\"sub\":\"u1\"}"), CLIENT_ID));
    }

    @Test
    public void aConnectorWithNoClientIdReadsNoToken() {
        assertNull(IdTokenClaims.read(token("{\"aud\":\"client-1\"}"), null));
        assertNull(IdTokenClaims.read(token("{\"aud\":\"\"}"), ""));
    }

    @Test
    public void noTokenGivesNoClaims() {
        assertNull(IdTokenClaims.read(null, CLIENT_ID));
        assertNull(IdTokenClaims.read("", CLIENT_ID));
    }

    @Test
    public void aTokenThatIsNotAJwsIsNotRead() {
        assertNull(IdTokenClaims.read("opaque-token", CLIENT_ID));
        String encrypted = HEADER + "." + encode("{\"aud\":\"client-1\"}") + "." + SIGNATURE + "." + SIGNATURE + "." + SIGNATURE;
        assertNull(IdTokenClaims.read(encrypted, CLIENT_ID));
    }

    @Test
    public void anUnreadablePayloadIsNotRead() {
        assertNull(IdTokenClaims.read(HEADER + ".!!!." + SIGNATURE, CLIENT_ID));
        assertNull(IdTokenClaims.read(token("not json"), CLIENT_ID));
        assertNull(IdTokenClaims.read(token("[\"client-1\"]"), CLIENT_ID));
    }

    private static String token(String claims) {
        return HEADER + "." + encode(claims) + "." + SIGNATURE;
    }

    private static String encode(String json) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(json.getBytes(StandardCharsets.UTF_8));
    }
}
