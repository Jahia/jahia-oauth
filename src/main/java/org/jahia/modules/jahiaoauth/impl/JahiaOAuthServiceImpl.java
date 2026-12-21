/*
 * Copyright (C) 2002-2021 Jahia Solutions Group SA. All rights reserved.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *   http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.jahia.modules.jahiaoauth.impl;

import com.github.scribejava.apis.*;
import com.github.scribejava.apis.openid.OpenIdOAuth2AccessToken;
import com.github.scribejava.core.builder.ServiceBuilder;
import com.github.scribejava.core.builder.api.DefaultApi20;
import com.github.scribejava.core.model.OAuth2AccessToken;
import com.github.scribejava.core.model.OAuthRequest;
import com.github.scribejava.core.model.Response;
import com.github.scribejava.core.model.Verb;
import com.github.scribejava.core.oauth.OAuth20Service;
import com.jayway.jsonpath.Configuration;
import com.jayway.jsonpath.JsonPath;
import org.apache.commons.lang.StringUtils;
import org.jahia.modules.jahiaauth.service.*;
import org.jahia.modules.jahiaoauth.config.JahiaOAuthConfiguration;
import org.jahia.modules.jahiaoauth.service.*;
import org.jahia.modules.scribejava.apis.FranceConnectApi;
import org.jahia.osgi.BundleUtils;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;
import org.osgi.service.component.annotations.ReferenceCardinality;
import org.osgi.service.component.annotations.ReferencePolicy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.servlet.http.HttpServletResponse;
import java.nio.charset.StandardCharsets;
import java.util.AbstractMap;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Main OAuth service implementation for Jahia OAuth module.
 * Manages OAuth 2.0 operations including authorization, token exchange, and user mapping.
 *
 * @author dgaillard
 */
@Component(service = JahiaOAuthService.class, immediate = true)
public class JahiaOAuthServiceImpl implements JahiaOAuthService {
    private static final Logger logger = LoggerFactory.getLogger(JahiaOAuthServiceImpl.class);
    private static final Configuration JSONPATH_CONFIG = Configuration.builder().build();
    private static final String HTTPS_PREFIX = "https://";
    private static final String UNSIGNED_ALG = "none";

    private final Map<String, JahiaOAuthAPIBuilder> oAuthDefaultApi20Map;

    @Reference
    private JahiaAuthMapperService jahiaAuthMapperService;

    // Absent until a deployment writes the PID: the config component is ConfigurationPolicy.REQUIRE.
    // S3077 suppressed: Declarative Services swaps the whole reference, so visibility is the guarantee needed.
    @SuppressWarnings("java:S3077")
    @Reference(cardinality = ReferenceCardinality.OPTIONAL, policy = ReferencePolicy.DYNAMIC)
    private volatile JahiaOAuthConfiguration jahiaOAuthConfiguration;

    public JahiaOAuthServiceImpl() {
        this.oAuthDefaultApi20Map = new ConcurrentHashMap<>();
    }

    @Activate
    public void activate() {
        // Simple APIs
        addOAuthDefaultApi20("LinkedInApi20", LinkedInApi20.instance());
        addOAuthDefaultApi20("VkontakteApi", VkontakteApi.instance());
        addOAuthDefaultApi20("HHApi", HHApi.instance());
        addOAuthDefaultApi20("GitHubApi", GitHubApi.instance());
        addOAuthDefaultApi20("MailruApi", MailruApi.instance());
        addOAuthDefaultApi20("GeniusApi", GeniusApi.instance());
        addOAuthDefaultApi20("Foursquare2Api", Foursquare2Api.instance());
        addOAuthDefaultApi20("RenrenApi", RenrenApi.instance());
        addOAuthDefaultApi20("KaixinApi20", KaixinApi20.instance());
        addOAuthDefaultApi20("ViadeoApi", ViadeoApi.instance());
        addOAuthDefaultApi20("GoogleApi20", GoogleApi20.instance());
        addOAuthDefaultApi20("PinterestApi", PinterestApi.instance());
        addOAuthDefaultApi20("SinaWeiboApi20", SinaWeiboApi20.instance());
        addOAuthDefaultApi20("OdnoklassnikiApi", OdnoklassnikiApi.instance());
        addOAuthDefaultApi20("TutByApi", TutByApi.instance());
        addOAuthDefaultApi20("LiveApi", LiveApi.instance());
        addOAuthDefaultApi20("DoktornaraboteApi", DoktornaraboteApi.instance());
        addOAuthDefaultApi20("NaverApi", NaverApi.instance());
        addOAuthDefaultApi20("MisfitApi", MisfitApi.instance());
        addOAuthDefaultApi20("StackExchangeApi", StackExchangeApi.instance());
        addOAuthDefaultApi20("ImgurApi", ImgurApi.instance());
        addOAuthDefaultApi20("FacebookApi", FacebookApi.customVersion("7.0"));
        // Register FranceConnect APIs with custom configuration
        addOAuthDefaultApi20("FranceConnectApi", new FranceConnectApi() {{
            setAccessTokenEndpoint("https://app.franceconnect.gouv.fr/api/v1/token");
            setAuthorizationBaseUrl("https://app.franceconnect.gouv.fr/api/v1/authorize");
        }});
        addOAuthDefaultApi20("FranceConnectApiDev", new FranceConnectApi() {{
            setAccessTokenEndpoint("https://fcp.integ01.dev-franceconnect.fr/api/v1/token");
            setAuthorizationBaseUrl("https://fcp.integ01.dev-franceconnect.fr/api/v1/authorize");
        }});

        logger.info("JahiaOAuthService activated");
    }

    @Override
    public String getAuthorizationUrl(ConnectorConfig config, String sessionId, Map<String, String> additionalParams) {
        OAuth20Service service = createOAuth20Service(config);

        return service.createAuthorizationUrlBuilder().additionalParams(additionalParams).state(sessionId).build();
    }

    @Override
    public String getResultUrl(String siteUrl, Boolean isAuthenticate) {
        return StringUtils.substringBeforeLast(siteUrl, ".html") + "/oauth-result.html?isAuthenticate=" + isAuthenticate;
    }

    @Override
    public Map<String, Object> refreshAccessToken(ConnectorConfig config, String refreshToken) throws Exception {
        OAuth20Service service = createOAuth20Service(config);
        OAuth2AccessToken accessToken = service.refreshAccessToken(refreshToken);
        return extractAccessTokenData(accessToken);
    }

    @Override
    public String getAuthorizationUrl(ConnectorConfig config, String sessionId) {
        return getAuthorizationUrl(config, sessionId, null);
    }

    @Override
    @SuppressWarnings("java:S3776")
    public void extractAccessTokenAndExecuteMappers(ConnectorConfig config, String token, String state) throws Exception {
        OAuth20Service service = createOAuth20Service(config);
        OAuth2AccessToken accessToken = service.getAccessToken(token);

        OAuthConnectorService connectorService = BundleUtils.getOsgiService(OAuthConnectorService.class,
                "(" + JahiaAuthConstants.CONNECTOR_SERVICE_NAME + "=" + config.getConnectorName() + ")");
        if (connectorService == null) {
            logger.error("Connector service was null for service name: {}", config.getConnectorName());
            throw new JahiaOAuthException("Connector service was null for service name: " + config.getConnectorName());
        }

        Map<String, Object> propertiesResult = new HashMap<>();

        List<String> urlsToProcess = connectorService.getProtectedResourceUrls(config);

        for (String url : urlsToProcess) {
            if (requireSecureEndpoints(jahiaOAuthConfiguration)) {
                requireSecureEndpoint(url);
            }

            // Request all the properties available right now
            OAuthRequest request = new OAuthRequest(Verb.GET, url);
            request.addHeader("x-li-format", "json");
            service.signRequest(accessToken, request);
            Response response = service.execute(request);

            // if we got the properties then execute mapper
            if (response.getCode() == HttpServletResponse.SC_OK) {
                try {
                    JSONObject responseJson = new JSONObject(response.getBody());
                    if (logger.isDebugEnabled()) {
                        logger.debug(responseJson.toString());
                    }

                    addUserInfoProperties(connectorService, config, responseJson, propertiesResult);
                } catch (Exception e) {
                    logger.error("Did not received expected json, response message was: {} and response body was: {}",
                            response.getMessage(), response.getBody());
                    throw e;
                }
            } else if (urlsToProcess.size() > 1 && response.getCode() == HttpServletResponse.SC_FORBIDDEN) {
                // In case of multiple url, it is possible that not all available.
                // Do nothing in that case - we check at the end if all properties are filled
            } else {
                logger.error("Did not received expected response, response code: {}, response message: {} response body was: {}",
                        response.getCode(), response.getMessage(), response.getBody());
                throw new JahiaOAuthException(
                        "Did not received expected response, response code: " + response.getCode() + ", response message: " + response
                                .getMessage() + " response body was: " + response.getBody());
            }
        }

        try {
            // After the UserInfo responses, so that a UserInfo value wins over the ID token's
            addIdTokenProperties(config, accessToken, propertiesResult);
            addTokensData(config.getConnectorName(), accessToken, propertiesResult, config.getSiteKey());

            // Get Mappers
            for (MapperConfig mapperConfig : config.getMappers()) {
                if (mapperConfig.isActive()) {
                    jahiaAuthMapperService.executeMapper(state, mapperConfig, propertiesResult);
                }
            }

            // Get Post Executions
            jahiaAuthMapperService.executeConnectorResultProcessors(config, propertiesResult);
        } catch (Exception e) {
            throw new JahiaOAuthException("Something when wrong in OAuth with config " + config.getConnectorName(), e);
        }
    }

    void addUserInfoProperties(ConnectorService connectorService, ConnectorConfig config, JSONObject responseJson,
                               Map<String, Object> propertiesResult) throws JSONException {
        // Store in a simple map the results by properties as mapped in the connector
        propertiesResult.putAll(getPropertiesResult(connectorService, responseJson));

        // Enhance properties with custom mapping that may be configured in mappers
        propertiesResult.putAll(getEnhancedPropertiesForMappers(propertiesResult, config, responseJson));
    }

    /**
     * Adds the claims of the OpenID ID token that the mappings name and that the properties do not hold yet.
     * An array becomes a {@link List} and an object a {@link Map}, as a JSONPath result gives them.
     */
    void addIdTokenProperties(ConnectorConfig config, OAuth2AccessToken accessToken, Map<String, Object> propertiesResult) {
        if (!(accessToken instanceof OpenIdOAuth2AccessToken)) {
            return;
        }
        String idToken = ((OpenIdOAuth2AccessToken) accessToken).getOpenIdToken();
        refuseUnsignedJws(idToken);
        JSONObject claims = IdTokenClaims.read(idToken, config.getProperty(JahiaOAuthConstants.PROPERTY_API_KEY));
        if (claims != null) {
            getEnhancedPropertiesForMappers(propertiesResult, config, claims)
                    .forEach((name, value) -> propertiesResult.put(name, toJavaValue(value)));
        }
    }

    private static Object toJavaValue(Object value) {
        if (value instanceof JSONArray) {
            return ((JSONArray) value).toList();
        }
        if (value instanceof JSONObject) {
            return ((JSONObject) value).toMap();
        }
        return value;
    }

    Map<String, Object> extractAccessTokenData(OAuth2AccessToken accessToken) {
        Map<String, Object> tokenData = new HashMap<>();

        tokenData.put(JahiaOAuthConstants.ACCESS_TOKEN, accessToken.getAccessToken());
        tokenData.put(JahiaOAuthConstants.TOKEN_EXPIRES_IN, accessToken.getExpiresIn());
        tokenData.put(JahiaOAuthConstants.REFRESH_TOKEN, accessToken.getRefreshToken());
        tokenData.put(JahiaOAuthConstants.TOKEN_SCOPE, accessToken.getScope());
        tokenData.put(JahiaOAuthConstants.TOKEN_TYPE, accessToken.getTokenType());
        if (accessToken instanceof OpenIdOAuth2AccessToken) {
            String openIdToken = ((OpenIdOAuth2AccessToken) accessToken).getOpenIdToken();
            refuseUnsignedJws(openIdToken);
            tokenData.put(JahiaOAuthConstants.OPEN_ID_TOKEN, openIdToken);
        }
        return tokenData;
    }

    static boolean requireSecureEndpoints(JahiaOAuthConfiguration config) {
        return config == null || config.isRequireSecureEndpoints();
    }

    static void requireSecureEndpoint(String url) {
        if (!StringUtils.startsWithIgnoreCase(url, HTTPS_PREFIX)) {
            throw new IllegalArgumentException("Connector endpoint must use https: " + url);
        }
    }

    static void refuseUnsignedJws(String openIdToken) {
        if (StringUtils.isBlank(openIdToken)) {
            return;
        }
        String[] segments = openIdToken.split("\\.", -1);
        // A token that is not a three-part JWS is out of scope: an encrypted or opaque token says
        // nothing about its own signature, and refusing it would break a working deployment.
        if (segments.length != 3) {
            return;
        }
        if (StringUtils.isBlank(segments[2])) {
            throw new IllegalArgumentException("OpenID token carries no signature");
        }
        String alg = readAlg(segments[0]);
        if (StringUtils.isBlank(alg) || UNSIGNED_ALG.equalsIgnoreCase(alg)) {
            throw new IllegalArgumentException("OpenID token declares no signature algorithm");
        }
    }

    private static String readAlg(String encodedHeader) {
        try {
            String header = new String(Base64.getUrlDecoder().decode(encodedHeader), StandardCharsets.UTF_8);
            return new JSONObject(header).optString("alg");
        } catch (IllegalArgumentException | JSONException e) {
            throw new IllegalArgumentException("OpenID token header is unreadable", e);
        }
    }

    /**
     * Iterates over mappers to find and extract properties that are available in the JSON response but weren't explicitly requested by the connector.
     */
    private Map<String, Object> getEnhancedPropertiesForMappers(Map<String, Object> propertiesResult, ConnectorConfig config,
            JSONObject responseJson) {

        Map<String, Object> enhancedProperties = new HashMap<>();
        for (MapperConfig mapperConfig : config.getMappers()) {
            if (mapperConfig.isActive()) {
                mapperConfig.getMappings().forEach(mapping -> {
                    Map.Entry<String, Object> entry = extractEnhancedPropertyEntryForMapping(propertiesResult, responseJson, mapping);
                    if (entry != null) {
                        Object previousValue = enhancedProperties.put(entry.getKey(), entry.getValue());
                        if (previousValue != null) {
                            logger.debug("Property '{}' got overwritten - old value: '{}', new value: '{}'", entry.getKey(), previousValue,
                                    entry.getValue());
                        }
                    }
                });
            }
        }
        return enhancedProperties;
    }

    /**
     * Extracts a single property for a mapping if it is present in the JSON response and has not
     * already been extracted via the connector's {@code availableProperties}.
     * <p>
     * Connector property values starting with {@code $} are evaluated as JSONPath expressions via
     * the Jayway JsonPath library. Plain property names (no {@code $} prefix) fall back to a
     * top-level {@code has}/{@code opt} lookup.
     * <p>
     * All value types are returned as-is. Note that complex types (e.g. {@code JSONObject}) will
     * be converted to their string representation by {@code JahiaAuthMapperServiceImpl.executeMapper}
     * when stored in the cache; they are only usable as-is in a custom {@link ConnectorResultProcessor}.
     * <p>
     * Jayway note: filter expressions always return a list, even when only one node matches
     * (e.g. {@code $.groups[?(@.name == 'admin')]} returns {@code ["admin"]}, not {@code "admin"}).
     * Additionally, chaining an index selector after a filter — e.g. {@code [?(@.x == 'y')][1]} —
     * does <em>not</em> index into the filtered nodelist; {@code [1]} is applied to each matched
     * node individually and produces nothing since matched nodes are objects, not arrays.
     */
    private static Map.Entry<String, Object> extractEnhancedPropertyEntryForMapping(Map<String, Object> propertiesResult, JSONObject responseJson, Mapping mapping) {
        String connectorProperty = mapping.getConnectorProperty();
        logger.debug("Enhancing property '{}' requested by mapper", connectorProperty);

        // Skip if already extracted via connector's availableProperties
        if (propertiesResult.containsKey(connectorProperty)) {
            logger.debug("Property '{}' already extracted via connector's availableProperties", connectorProperty);
            return null;
        }

        Object matchingProperty;

        if (connectorProperty.startsWith("$")) {
            // RFC 9535 JSONPath expression
            logger.debug("Evaluating the connector property {} as a JSONPath expression", connectorProperty);
            matchingProperty = evaluateJsonPath(responseJson, connectorProperty);
            if (matchingProperty == null) {
                logger.debug("JSONPath expression '{}' returned no result in JSON response", connectorProperty);
                return null;
            }
        } else {
            logger.debug("Evaluating the connector property {} as a plain property name lookup", connectorProperty);
            if (!responseJson.has(connectorProperty)) {
                logger.debug("Property '{}' not found in JSON response", connectorProperty);
                return null;
            }
            matchingProperty = responseJson.opt(connectorProperty);
            if (JSONObject.NULL.equals(matchingProperty)) {
                matchingProperty = null;
            }
        }

        logger.debug("Property '{}' found in JSON response with value '{}'", connectorProperty, matchingProperty);
        // NB: the complex types (JSONObject, or any other unexpected types) can only be used in a custom ConnectorResultProcessor
        // in JahiaAuthMapperServiceImpl.executeMapper(...), the property result is stored in the cache as a string: String.valueOf(...)
        return new AbstractMap.SimpleEntry<>(connectorProperty, matchingProperty);
    }

    /**
     * Evaluates a JSONPath expression (RFC 9535) against the given JSON object.
     * Returns {@code null} if the path does not exist or evaluation fails.
     */
    private static Object evaluateJsonPath(JSONObject responseJson, String jsonPathExpression) {
        try {
            return JsonPath.using(JSONPATH_CONFIG).parse(responseJson.toString()).read(jsonPathExpression);
        } catch (Exception e) {
            logger.warn("Failed to evaluate JSONPath expression '{}': {}", jsonPathExpression, e.getMessage());
            logger.debug("Stacktrace", e);
            return null;
        }
    }

    private Map<String, Object> getPropertiesResult(ConnectorService connectorService, JSONObject responseJson) throws JSONException {
        Map<String, Object> propertiesResult = new HashMap<>();
        List<ConnectorPropertyInfo> properties = connectorService.getAvailableProperties();
        for (ConnectorPropertyInfo entry : properties) {
            getPropertyResult(responseJson, propertiesResult, entry);
        }
        return propertiesResult;
    }

    private void getPropertyResult(JSONObject responseJson, Map<String, Object> propertiesResult, ConnectorPropertyInfo entry)
            throws JSONException {
        if (entry.getPropertyToRequest() == null && responseJson.has(entry.getName())) {
            propertiesResult.put(entry.getName(), responseJson.get(entry.getName()));
        } else if (entry.getPropertyToRequest() != null && responseJson.has(entry.getPropertyToRequest())) {
            if (entry.getValuePath() != null) {
                if (StringUtils.startsWith(entry.getValuePath(), "/")) {
                    extractPropertyFromJSONObject(propertiesResult, responseJson.getJSONObject(entry.getPropertyToRequest()),
                            entry.getValuePath(), entry.getName());
                } else {
                    extractPropertyFromJSONArray(propertiesResult, responseJson.getJSONArray(entry.getPropertyToRequest()),
                            entry.getValuePath(), entry.getName());
                }
            } else {
                propertiesResult.put(entry.getName(), responseJson.get(entry.getPropertyToRequest()));
            }
        } else {
            final String keyFromPath = StringUtils.substringBetween(entry.getValuePath(), "/");
            if (keyFromPath != null && responseJson.has(keyFromPath)) {
                @SuppressWarnings("java:S1075") String propertyPath = StringUtils.substringAfter(entry.getValuePath(), "/" + keyFromPath);
                extractPropertyFromJSONObject(propertiesResult, responseJson.getJSONObject(keyFromPath), propertyPath, entry.getName());
            }
        }
    }

    private void extractPropertyFromJSONObject(Map<String, Object> propertiesResult, JSONObject jsonObject, String pathToProperty,
                                               String propertyName) throws JSONException {
        if (StringUtils.startsWith(pathToProperty, "/")) {

            String key = StringUtils.substringAfter(pathToProperty, "/");
            String potentialKey1 = StringUtils.substringBefore(key, "[");
            String potentialKey2 = StringUtils.substringBefore(key, "/");

            if (potentialKey1.length() <= potentialKey2.length()) {
                key = potentialKey1;
            } else {
                key = potentialKey2;
            }

            pathToProperty = StringUtils.substringAfter(pathToProperty, "/" + key);

            if (StringUtils.isBlank(pathToProperty) && jsonObject.has(key)) {
                propertiesResult.put(propertyName, jsonObject.get(key));
            } else {
                if (StringUtils.startsWith(pathToProperty, "/") && jsonObject.has(key)) {
                    extractPropertyFromJSONObject(propertiesResult, jsonObject.getJSONObject(key), pathToProperty, propertyName);
                } else if (jsonObject.has(key)) {
                    extractPropertyFromJSONArray(propertiesResult, jsonObject.getJSONArray(key), pathToProperty, propertyName);
                }
            }
        }
    }

    private void addTokensData(String connectorServiceName, OAuth2AccessToken accessToken, Map<String, Object> propertiesResult,
                               String siteKey) {
        // add token to result
        propertiesResult.put(JahiaOAuthConstants.TOKEN_DATA, extractAccessTokenData(accessToken));
        propertiesResult.put(JahiaAuthConstants.CONNECTOR_SERVICE_NAME, connectorServiceName);
        propertiesResult.put(JahiaAuthConstants.CONNECTOR_NAME_AND_ID, connectorServiceName + "_" + propertiesResult.get("id"));
        propertiesResult.put(JahiaAuthConstants.PROPERTY_SITE_KEY, siteKey);
    }

    private void extractPropertyFromJSONArray(Map<String, Object> propertiesResult, JSONArray jsonArray, String pathToProperty,
                                              String propertyName) throws JSONException {
        int arrayIndex = Integer.parseInt(StringUtils.substringBetween(pathToProperty, "[", "]"));
        pathToProperty = StringUtils.substringAfter(pathToProperty, "]");
        if (StringUtils.isBlank(pathToProperty) && jsonArray.length() >= arrayIndex) {
            propertiesResult.put(propertyName, jsonArray.get(arrayIndex));
        } else {
            if (StringUtils.startsWith(pathToProperty, "/") && jsonArray.length() >= arrayIndex) {
                extractPropertyFromJSONObject(propertiesResult, jsonArray.getJSONObject(arrayIndex), pathToProperty, propertyName);
            } else if (jsonArray.length() >= arrayIndex) {
                extractPropertyFromJSONArray(propertiesResult, jsonArray.getJSONArray(arrayIndex), pathToProperty, propertyName);
            }
        }
    }

    private OAuth20Service createOAuth20Service(ConnectorConfig config) {
        String callbackUrl = config.getProperty(JahiaOAuthConstants.PROPERTY_CALLBACK_URL);

        ServiceBuilder serviceBuilder = new ServiceBuilder(config.getProperty(JahiaOAuthConstants.PROPERTY_API_KEY))
                .apiSecret(config.getProperty(JahiaOAuthConstants.PROPERTY_API_SECRET)).callback(callbackUrl);

        if (StringUtils.isNotBlank(config.getProperty(JahiaOAuthConstants.PROPERTY_SCOPE))) {
            serviceBuilder.withScope(config.getProperty(JahiaOAuthConstants.PROPERTY_SCOPE));
        }

        return serviceBuilder.build(oAuthDefaultApi20Map
                .get(config.getProperty("oauthApiName") != null ? config.getProperty("oauthApiName") : config.getConnectorName())
                .build(config));
    }

    @Override
    public void addOAuthDefaultApi20(String key, DefaultApi20 oAuthDefaultApi20) {
        oAuthDefaultApi20Map.put(key, new JahiaOAuthDefaultAPIBuilder(oAuthDefaultApi20));
    }

    @Override
    public void addOAuthDefaultApi20(String key, JahiaOAuthAPIBuilder apiBuilder) {
        oAuthDefaultApi20Map.put(key, apiBuilder);
    }

    @Override
    public void removeOAuthDefaultApi20(String key) {
        if (oAuthDefaultApi20Map.containsKey(key)) {
            oAuthDefaultApi20Map.remove(key);
        } else {
            logger.warn("OAuthDefaultApi20 {} not found", key);
        }
    }

    @Override
    public void removeOAuthDefaultApi20(DefaultApi20 oAuthDefaultApi20) {
        oAuthDefaultApi20Map.entrySet().stream().filter(entry -> entry.getValue().equals(oAuthDefaultApi20)).findFirst()
                .ifPresent(oAuthDefaultApi20Entry -> oAuthDefaultApi20Map.remove(oAuthDefaultApi20Entry.getKey()));
    }
}
