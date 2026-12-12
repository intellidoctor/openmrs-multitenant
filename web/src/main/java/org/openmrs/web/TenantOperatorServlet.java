/**
 * This Source Code Form is subject to the terms of the Mozilla Public License,
 * v. 2.0. If a copy of the MPL was not distributed with this file, You can
 * obtain one at http://mozilla.org/MPL/2.0/. OpenMRS is also distributed under
 * the terms of the Healthcare Disclaimer located at http://openmrs.org/license.
 *
 * Copyright (C) OpenMRS Inc. OpenMRS is a registered trademark and the OpenMRS
 * graphic logo is a trademark of OpenMRS Inc.
 */
package org.openmrs.web;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.openmrs.api.APIException;
import org.openmrs.tenancy.Tenant;
import org.openmrs.tenancy.TenantContext;
import org.openmrs.tenancy.TenantProvisioning;
import org.openmrs.tenancy.TenantProvisioning.NewUser;
import org.springframework.web.context.support.WebApplicationContextUtils;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * PoC: the operator's API for onboarding tenants, mapped to {@code /tenancy/*}:
 * <ul>
 * <li>{@code GET /tenancy/tenants}: lists the tenants</li>
 * <li>{@code POST /tenancy/tenants} {@code {"id", "name"}}: creates a tenant</li>
 * <li>{@code POST /tenancy/tenants/{id}/users}
 * {@code {"username", "password", "givenName", "familyName", "gender", "roles"}}: creates one user
 * in the tenant</li>
 * </ul>
 * It answers only on hosts without a tenant, where {@link org.openmrs.web.filter.TenantFilter} runs
 * the request as the root tenant, and only to {@code Authorization: Bearer <token>} with the token
 * in the {@value #TOKEN_VARIABLE} environment variable. Without a token of at least
 * {@value #MIN_TOKEN_LENGTH} characters the API is off and every request gets 404.
 */
public class TenantOperatorServlet extends HttpServlet {

	static final String TOKEN_VARIABLE = "OMRS_TENANCY_OPERATOR_TOKEN";

	static final int MIN_TOKEN_LENGTH = 32;

	private static final Pattern USERS_PATH = Pattern.compile("/tenants/([^/]+)/users");

	private static final ObjectMapper JSON = new ObjectMapper();

	private final transient Supplier<String> token;

	private transient TenantProvisioning provisioning;

	public TenantOperatorServlet() {
		this(() -> System.getenv(TOKEN_VARIABLE), null);
	}

	TenantOperatorServlet(Supplier<String> token, TenantProvisioning provisioning) {
		this.token = token;
		this.provisioning = provisioning;
	}

	@Override
	protected void service(HttpServletRequest request, HttpServletResponse response) throws IOException {
		String expected = token.get();
		if (expected == null || expected.length() < MIN_TOKEN_LENGTH || !TenantContext.SYSTEM.equals(TenantContext.get())) {
			response.setStatus(HttpServletResponse.SC_NOT_FOUND);
			return;
		}
		if (!matches(expected, request.getHeader("Authorization"))) {
			response.setHeader("WWW-Authenticate", "Bearer");
			response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
			return;
		}
		String path = request.getPathInfo() == null ? "" : request.getPathInfo();
		Matcher users = USERS_PATH.matcher(path);
		try {
			if ("/tenants".equals(path) && "GET".equals(request.getMethod())) {
				List<Map<String, Object>> tenants = provisioning().getTenants().stream().map(TenantOperatorServlet::view)
				        .toList();
				write(response, HttpServletResponse.SC_OK, tenants);
			} else if ("/tenants".equals(path) && "POST".equals(request.getMethod())) {
				Map<?, ?> body = JSON.readValue(request.getInputStream(), Map.class);
				Tenant tenant = provisioning().createTenant(text(body, "id"), text(body, "name"));
				write(response, HttpServletResponse.SC_CREATED, view(tenant));
			} else if (users.matches() && "POST".equals(request.getMethod())) {
				NewUser newUser = JSON.readValue(request.getInputStream(), NewUser.class);
				String uuid = provisioning().createUser(users.group(1), newUser);
				write(response, HttpServletResponse.SC_CREATED, Map.of("uuid", uuid));
			} else {
				response.setStatus(HttpServletResponse.SC_NOT_FOUND);
			}
		} catch (JsonProcessingException e) {
			// the parser's message can quote the body, password included
			write(response, HttpServletResponse.SC_BAD_REQUEST, Map.of("error", "Invalid JSON body"));
		} catch (IllegalArgumentException | APIException e) {
			write(response, HttpServletResponse.SC_BAD_REQUEST, Map.of("error", String.valueOf(e.getMessage())));
		} catch (IllegalStateException e) {
			write(response, HttpServletResponse.SC_CONFLICT, Map.of("error", String.valueOf(e.getMessage())));
		}
	}

	private static boolean matches(String expected, String authorization) {
		if (authorization == null || !authorization.startsWith("Bearer ")) {
			return false;
		}
		byte[] given = authorization.substring("Bearer ".length()).getBytes(StandardCharsets.UTF_8);
		return MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8), given);
	}

	private static String text(Map<?, ?> body, String field) {
		Object value = body == null ? null : body.get(field);
		return value instanceof String s ? s : null;
	}

	private static Map<String, Object> view(Tenant tenant) {
		return Map.of("id", tenant.getId(), "name", tenant.getName(), "enabled", tenant.isEnabled());
	}

	private static void write(HttpServletResponse response, int status, Object body) throws IOException {
		response.setStatus(status);
		response.setContentType("application/json");
		response.setCharacterEncoding(StandardCharsets.UTF_8.name());
		JSON.writeValue(response.getOutputStream(), body);
	}

	private TenantProvisioning provisioning() {
		if (provisioning == null) {
			provisioning = WebApplicationContextUtils.getRequiredWebApplicationContext(getServletContext())
			        .getBean(TenantProvisioning.class);
		}
		return provisioning;
	}
}
